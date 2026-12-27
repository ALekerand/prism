package com.dcspa.prism.service;

import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Page;
import com.dcspa.prism.dto.PortefeuilleTransfertRequest;
import com.dcspa.prism.dto.WorkflowRecordScope;
import com.dcspa.prism.entity.AppUser;
import com.dcspa.prism.entity.Iep;
import com.dcspa.prism.entity.PortefeuilleTransfert;
import com.dcspa.prism.entity.SaisieWorkflow;
import com.dcspa.prism.entity.SaisieWorkflowStatus;
import com.dcspa.prism.repository.AppUserRepository;
import com.dcspa.prism.repository.IeppRepository;
import com.dcspa.prism.repository.PortefeuilleTransfertRepository;
import com.dcspa.prism.repository.SaisieWorkflowRepository;
import com.dcspa.prism.security.AuthUser;
import com.dcspa.prism.service.circonscription.CirconscriptionAttachement;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Portefeuilles conseillers : un conseiller gère les centres de son IEP dont il est l'auteur
 * ({@code centre.enregistre_par}) ; un coordonnateur / administrateur (permission {@code ADMIN_PORTEFEUILLES})
 * attribue les centres non attribués ou transfère le portefeuille d'un conseiller à un autre (remplacement).
 * <p>
 * Un transfert déplace l'auteur des centres choisis et le propriétaire des saisies en cours (brouillon, soumise,
 * renvoyée) de ces centres ; l'historique des saisies validées est conservé tel quel. Chaque opération est tracée
 * dans {@code portefeuille_transfert}.
 */
@Service
@RequiredArgsConstructor
public class PortefeuilleConseillerService {

	public static final String FEATURE = "ADMIN_PORTEFEUILLES";

	private static final List<SaisieWorkflowStatus> EN_COURS = List.of(
			SaisieWorkflowStatus.BROUILLON, SaisieWorkflowStatus.SOUMIS, SaisieWorkflowStatus.RETOURNE);

	private static final String CENTRE_SELECT = """
			SELECT c.id_centre, c.code_centre,
			       COALESCE(a.libelle_alpha, ce.libelle_cec, cp.libellle_cp, s.libelle_sie) AS libelle,
			       CASE WHEN a.id_centre IS NOT NULL THEN 'Alpha'
			            WHEN ce.id_centre IS NOT NULL THEN 'CEC'
			            WHEN cp.id_centre IS NOT NULL THEN 'CP'
			            WHEN s.id_centre IS NOT NULL THEN 'SIE'
			            ELSE 'Sans type' END AS type_centre,
			       l.nom_localite
			FROM centre c
			LEFT JOIN alpha a ON a.id_centre = c.id_centre
			LEFT JOIN cec ce ON ce.id_centre = c.id_centre
			LEFT JOIN cp cp ON cp.id_centre = c.id_centre
			LEFT JOIN sie s ON s.id_centre = c.id_centre
			LEFT JOIN localite_d_implantation l ON l.id_localite = c.id_localite
			""";

	private final CirconscriptionResolver circonscriptionResolver;
	private final IeppRepository iepRepository;
	private final AppUserRepository appUserRepository;
	private final SaisieWorkflowRepository workflowRepository;
	private final SaisieWorkflowRecordScopeService recordScopeService;
	private final SaisieWorkflowService workflowService;
	private final PortefeuilleTransfertRepository transfertRepository;

	@PersistenceContext
	private EntityManager entityManager;

	// ------------------------------------------------------------------ périmètre

	/** IEP gérables par l'utilisateur ; {@code null} = toutes (vue nationale). */
	Set<Integer> managedIeps(AuthUser user) {
		CirconscriptionAttachement att = circonscriptionResolver.resolve(user);
		return switch (att.level()) {
			case NONE -> null;
			case IEP -> Set.of(att.scopeId());
			case DRENA -> iepRepository.findAll().stream()
					.filter(i -> i.getIdDrena() != null && Objects.equals(i.getIdDrena().getId(), att.scopeId()))
					.map(Iep::getId)
					.collect(Collectors.toSet());
			case REGION -> Set.of();
		};
	}

	private Iep requireIep(Integer idIep, AuthUser user) {
		if (idIep == null) {
			throw new IllegalArgumentException("L'IEP est obligatoire.");
		}
		Set<Integer> managed = managedIeps(user);
		if (managed != null && !managed.contains(idIep)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette IEP n'est pas dans votre périmètre.");
		}
		return iepRepository.findById(idIep)
				.orElseThrow(() -> new IllegalArgumentException("IEP introuvable : " + idIep));
	}

	// ------------------------------------------------------------------ lecture

	@Transactional(readOnly = true)
	public List<Map<String, Object>> ieps(String q, AuthUser user) {
		Set<Integer> managed = managedIeps(user);
		String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
		return iepRepository.findAll().stream()
				.filter(i -> managed == null || managed.contains(i.getId()))
				.filter(i -> needle.isEmpty() || (i.getNomIep() != null
						&& i.getNomIep().toLowerCase(Locale.ROOT).contains(needle)))
				.sorted((x, y) -> String.valueOf(x.getNomIep()).compareToIgnoreCase(String.valueOf(y.getNomIep())))
				.limit(50)
				.map(i -> {
					Map<String, Object> m = new LinkedHashMap<>();
					m.put("id", i.getId());
					m.put("nomIep", i.getNomIep());
					m.put("nomDrena", i.getIdDrena() == null ? null : i.getIdDrena().getNomDrena());
					return m;
				})
				.toList();
	}

	/** Répartition des centres de l'IEP par auteur + conseillers pouvant recevoir un portefeuille. */
	@Transactional(readOnly = true)
	public Map<String, Object> overview(Integer idIep, AuthUser user) {
		Iep iep = requireIep(idIep, user);
		@SuppressWarnings("unchecked")
		List<Object[]> counts = entityManager.createNativeQuery("""
				SELECT LOWER(NULLIF(TRIM(c.enregistre_par), '')) AS auteur, COUNT(*)
				FROM centre c WHERE c.id_iep = :iep
				GROUP BY LOWER(NULLIF(TRIM(c.enregistre_par), ''))
				""").setParameter("iep", idIep).getResultList();
		long nonAttribues = 0;
		Map<String, Long> byAuthor = new LinkedHashMap<>();
		for (Object[] row : counts) {
			long n = ((Number) row[1]).longValue();
			if (row[0] == null) {
				nonAttribues += n;
			} else {
				byAuthor.put(row[0].toString(), n);
			}
		}
		List<AppUser> conseillers = conseillersOf(idIep);
		Map<String, AppUser> usersByLogin = new LinkedHashMap<>();
		for (AppUser u : appUserRepository.findByUsernameIn(byAuthor.keySet())) {
			usersByLogin.put(u.getUsername().toLowerCase(Locale.ROOT), u);
		}
		for (AppUser u : conseillers) {
			usersByLogin.putIfAbsent(u.getUsername().toLowerCase(Locale.ROOT), u);
		}

		List<Map<String, Object>> auteurs = new ArrayList<>();
		for (Map.Entry<String, Long> e : byAuthor.entrySet()) {
			AppUser u = usersByLogin.get(e.getKey());
			Map<String, Object> m = personne(u, e.getKey());
			m.put("nbCentres", e.getValue());
			m.put("conseillerDeLIep", u != null && isConseillerOf(u, idIep));
			auteurs.add(m);
		}
		auteurs.sort((x, y) -> String.valueOf(x.get("libelle")).compareToIgnoreCase(String.valueOf(y.get("libelle"))));

		List<Map<String, Object>> cibles = conseillers.stream()
				.filter(u -> Boolean.TRUE.equals(u.getActif()))
				.map(u -> {
					Map<String, Object> m = personne(u, u.getUsername());
					m.put("nbCentres", byAuthor.getOrDefault(u.getUsername().toLowerCase(Locale.ROOT), 0L));
					return m;
				})
				.sorted((x, y) -> String.valueOf(x.get("libelle")).compareToIgnoreCase(String.valueOf(y.get("libelle"))))
				.toList();

		Map<String, Object> out = new LinkedHashMap<>();
		out.put("idIep", iep.getId());
		out.put("nomIep", iep.getNomIep());
		out.put("nonAttribues", nonAttribues);
		out.put("auteurs", auteurs);
		out.put("conseillers", cibles);
		return out;
	}

	/** Centres d'un portefeuille source (auteur ou non attribués) de l'IEP, avec recherche. */
	@Transactional(readOnly = true)
	public Map<String, Object> centres(Integer idIep, String source, String q, int page, int size, AuthUser user) {
		requireIep(idIep, user);
		int safeSize = Math.max(1, Math.min(size, 200));
		int safePage = Math.max(0, page);
		String src = normalizeLogin(source);
		String needle = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
		String where = " WHERE c.id_iep = :iep AND " + sourceCondition(src)
				+ (needle == null ? "" : " AND (LOWER(COALESCE(a.libelle_alpha, ce.libelle_cec, cp.libellle_cp, s.libelle_sie, ''))"
						+ " LIKE :q OR LOWER(COALESCE(c.code_centre, '')) LIKE :q OR LOWER(COALESCE(l.nom_localite, '')) LIKE :q)");
		var listQuery = entityManager.createNativeQuery(CENTRE_SELECT + where + " ORDER BY libelle, c.id_centre")
				.setParameter("iep", idIep)
				.setFirstResult(safePage * safeSize)
				.setMaxResults(safeSize);
		var countQuery = entityManager.createNativeQuery("SELECT COUNT(*) FROM (" + CENTRE_SELECT + where + ") t")
				.setParameter("iep", idIep);
		if (src != null) {
			listQuery.setParameter("src", src);
			countQuery.setParameter("src", src);
		}
		if (needle != null) {
			listQuery.setParameter("q", needle);
			countQuery.setParameter("q", needle);
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = listQuery.getResultList();
		List<Map<String, Object>> content = rows.stream().map(r -> {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("idCentre", ((Number) r[0]).intValue());
			m.put("codeCentre", r[1]);
			m.put("libelle", r[2]);
			m.put("type", r[3]);
			m.put("localite", r[4]);
			return m;
		}).toList();
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("content", content);
		out.put("totalElements", ((Number) countQuery.getSingleResult()).longValue());
		out.put("page", safePage);
		out.put("size", safeSize);
		return out;
	}

	@Transactional(readOnly = true)
	public Map<String, Object> journal(Integer idIep, int page, int size, AuthUser user) {
		int safeSize = Math.max(1, Math.min(size, 100));
		Pageable pageable = PageRequest.of(Math.max(0, page), safeSize,
				Sort.by(Sort.Order.desc("dateTransfert"), Sort.Order.desc("id")));
		Page<PortefeuilleTransfert> result;
		if (idIep != null) {
			requireIep(idIep, user);
			result = transfertRepository.findByIdIepIn(List.of(idIep), pageable);
		} else {
			Set<Integer> managed = managedIeps(user);
			result = managed == null
					? transfertRepository.findAll(pageable)
					: managed.isEmpty() ? Page.empty(pageable) : transfertRepository.findByIdIepIn(managed, pageable);
		}
		List<PortefeuilleTransfert> rows = result.getContent();
		Set<String> logins = new HashSet<>();
		for (PortefeuilleTransfert t : rows) {
			logins.add(t.getCible());
			logins.add(t.getEffectuePar());
			if (t.getSource() != null) {
				logins.add(t.getSource());
			}
		}
		Map<String, AppUser> users = appUserRepository.findByUsernameIn(logins).stream()
				.collect(Collectors.toMap(u -> u.getUsername().toLowerCase(Locale.ROOT), u -> u, (a, b) -> a));
		Map<Integer, String> iepNames = iepRepository.findAllById(
						rows.stream().map(PortefeuilleTransfert::getIdIep).collect(Collectors.toSet()))
				.stream().collect(Collectors.toMap(Iep::getId, i -> String.valueOf(i.getNomIep())));
		List<Map<String, Object>> content = rows.stream().map(t -> {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", t.getId());
			m.put("dateTransfert", t.getDateTransfert());
			m.put("nomIep", iepNames.get(t.getIdIep()));
			m.put("source", t.getSource());
			m.put("sourceLibelle", t.getSource() == null ? "Centres non attribués" : label(users, t.getSource()));
			m.put("cible", t.getCible());
			m.put("cibleLibelle", label(users, t.getCible()));
			m.put("effectueParLibelle", label(users, t.getEffectuePar()));
			m.put("nbCentres", t.getNbCentres());
			m.put("nbSaisies", t.getNbSaisies());
			m.put("sourceDesactivee", t.getSourceDesactivee());
			m.put("commentaire", t.getCommentaire());
			return m;
		}).toList();
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("content", content);
		body.put("totalElements", result.getTotalElements());
		body.put("totalPages", result.getTotalPages());
		body.put("page", result.getNumber());
		body.put("size", result.getSize());
		return body;
	}

	// ------------------------------------------------------------------ transfert

	@Transactional(readOnly = true)
	public Map<String, Object> preview(PortefeuilleTransfertRequest request, AuthUser user) {
		Plan plan = plan(request, user);
		return plan.summary();
	}

	@Transactional
	public Map<String, Object> transfer(PortefeuilleTransfertRequest request, AuthUser user) {
		Plan plan = plan(request, user);
		boolean desactiver = Boolean.TRUE.equals(request.getDesactiverSource());
		AppUser sourceUser = null;
		if (desactiver) {
			if (plan.source == null) {
				throw new IllegalArgumentException("Aucun compte à désactiver pour des centres non attribués.");
			}
			if (!user.hasPermission("ADMIN_UTILISATEURS", "MODIFIER")) {
				throw new ResponseStatusException(HttpStatus.FORBIDDEN,
						"La désactivation du compte demande la permission ADMIN_UTILISATEURS:MODIFIER.");
			}
			if (plan.restants > 0) {
				throw new IllegalArgumentException("Le compte ne peut pas être désactivé : il lui resterait "
						+ plan.restants + " centre(s). Transférez tout son portefeuille.");
			}
			sourceUser = appUserRepository.findByUsername(plan.source).orElse(null);
		}

		entityManager.createNativeQuery("UPDATE centre SET enregistre_par = :cible WHERE id_centre IN :ids")
				.setParameter("cible", plan.cible.getUsername())
				.setParameter("ids", plan.centreIds)
				.executeUpdate();
		String acteur = user.getUsername();
		for (SaisieWorkflow w : plan.saisies) {
			workflowService.transferOwnership(w, plan.cible.getUsername(), acteur);
		}
		if (sourceUser != null) {
			sourceUser.setActif(false);
			appUserRepository.save(sourceUser);
		}

		PortefeuilleTransfert log = new PortefeuilleTransfert();
		log.setDateTransfert(Instant.now());
		log.setEffectuePar(acteur);
		log.setIdIep(plan.iep.getId());
		log.setSource(plan.source);
		log.setCible(plan.cible.getUsername());
		log.setNbCentres(plan.centreIds.size());
		log.setNbSaisies(plan.saisies.size());
		log.setSourceDesactivee(sourceUser != null);
		String commentaire = request.getCommentaire() == null ? null : request.getCommentaire().trim();
		log.setCommentaire(commentaire == null || commentaire.isEmpty() ? null
				: commentaire.substring(0, Math.min(500, commentaire.length())));
		transfertRepository.save(log);

		Map<String, Object> out = plan.summary();
		out.put("id", log.getId());
		out.put("sourceDesactivee", sourceUser != null);
		return out;
	}

	private Plan plan(PortefeuilleTransfertRequest request, AuthUser user) {
		if (request == null) {
			throw new IllegalArgumentException("Requête obligatoire.");
		}
		Iep iep = requireIep(request.getIdIep(), user);
		String cibleLogin = normalizeLogin(request.getCible());
		if (cibleLogin == null) {
			throw new IllegalArgumentException("Choisissez le conseiller qui reçoit les centres.");
		}
		AppUser cible = appUserRepository.findByUsername(cibleLogin)
				.or(() -> appUserRepository.findByUsernameIn(List.of(cibleLogin)).stream().findFirst())
				.orElseThrow(() -> new IllegalArgumentException("Conseiller introuvable : " + cibleLogin));
		if (!Boolean.TRUE.equals(cible.getActif()) || !isConseillerOf(cible, iep.getId())) {
			throw new IllegalArgumentException("Le nouveau titulaire doit être un conseiller actif de l'IEP "
					+ iep.getNomIep() + ".");
		}
		String source = normalizeLogin(request.getSource());
		if (source != null && source.equalsIgnoreCase(cible.getUsername())) {
			throw new IllegalArgumentException("L'ancien et le nouveau conseiller doivent être différents.");
		}

		List<Integer> portefeuille = centreIdsOf(iep.getId(), source);
		List<Integer> requested = request.getCentreIds() == null ? List.of()
				: request.getCentreIds().stream().filter(Objects::nonNull).distinct().toList();
		List<Integer> ids;
		if (requested.isEmpty()) {
			ids = portefeuille;
		} else {
			Set<Integer> allowed = new HashSet<>(portefeuille);
			List<Integer> outside = requested.stream().filter(id -> !allowed.contains(id)).toList();
			if (!outside.isEmpty()) {
				throw new IllegalArgumentException(outside.size() + " centre(s) sélectionné(s) ne font pas partie du "
						+ "portefeuille source dans cette IEP (déjà transférés ?). Actualisez la liste.");
			}
			ids = requested;
		}
		if (ids.isEmpty()) {
			throw new IllegalArgumentException("Aucun centre à transférer.");
		}
		Set<Integer> idSet = new HashSet<>(ids);
		List<SaisieWorkflow> saisies = saisiesEnCours(idSet, source, cible.getUsername());

		Plan plan = new Plan();
		plan.iep = iep;
		plan.source = source;
		plan.cible = cible;
		plan.centreIds = ids;
		plan.saisies = saisies;
		plan.restants = portefeuille.size() - ids.size();
		plan.parType = typesOf(ids);
		return plan;
	}

	/** Saisies non validées des centres transférés (de l'ancien titulaire, ou de quiconque pour des non attribués). */
	private List<SaisieWorkflow> saisiesEnCours(Set<Integer> centreIds, String source, String cible) {
		List<SaisieWorkflow> candidates = workflowRepository.findByStatutIn(EN_COURS).stream()
				.filter(w -> w.getProprietaire() != null && !w.getProprietaire().equalsIgnoreCase(cible))
				.filter(w -> source == null || w.getProprietaire().equalsIgnoreCase(source))
				.toList();
		Map<String, List<SaisieWorkflow>> byResource = candidates.stream()
				.collect(Collectors.groupingBy(SaisieWorkflow::getResourcePath));
		List<SaisieWorkflow> out = new ArrayList<>();
		for (Map.Entry<String, List<SaisieWorkflow>> e : byResource.entrySet()) {
			Map<Integer, WorkflowRecordScope> scopes = recordScopeService.resolveScopes(
					e.getKey(), e.getValue().stream().map(SaisieWorkflow::getRecordId).toList());
			for (SaisieWorkflow w : e.getValue()) {
				WorkflowRecordScope scope = scopes.get(w.getRecordId());
				if (scope != null && scope.idCentre() != null && centreIds.contains(scope.idCentre())) {
					out.add(w);
				}
			}
		}
		return out;
	}

	@SuppressWarnings("unchecked")
	private List<Integer> centreIdsOf(Integer idIep, String source) {
		var query = entityManager.createNativeQuery(
				"SELECT c.id_centre FROM centre c WHERE c.id_iep = :iep AND " + sourceCondition(source))
				.setParameter("iep", idIep);
		if (source != null) {
			query.setParameter("src", source);
		}
		return ((List<Object>) query.getResultList()).stream().map(o -> ((Number) o).intValue()).toList();
	}

	@SuppressWarnings("unchecked")
	private Map<String, Long> typesOf(Collection<Integer> ids) {
		List<Object[]> rows = entityManager.createNativeQuery("SELECT t.type_centre, COUNT(*) FROM ("
						+ CENTRE_SELECT + " WHERE c.id_centre IN :ids) t GROUP BY t.type_centre ORDER BY t.type_centre")
				.setParameter("ids", ids)
				.getResultList();
		Map<String, Long> out = new LinkedHashMap<>();
		for (Object[] r : rows) {
			out.put(String.valueOf(r[0]), ((Number) r[1]).longValue());
		}
		return out;
	}

	private static String sourceCondition(String source) {
		return source == null
				? "(c.enregistre_par IS NULL OR TRIM(c.enregistre_par) = '')"
				: "LOWER(TRIM(c.enregistre_par)) = :src";
	}

	@SuppressWarnings("unchecked")
	private List<AppUser> conseillersOf(Integer idIep) {
		return entityManager.createQuery("""
				SELECT DISTINCT u FROM AppUser u JOIN u.roles r
				WHERE r.codeRole = 'CONSEILLER' AND u.idIep.id = :iep
				""").setParameter("iep", idIep).getResultList();
	}

	private static boolean isConseillerOf(AppUser u, Integer idIep) {
		return u.getIdIep() != null && Objects.equals(u.getIdIep().getId(), idIep)
				&& u.getRoles().stream().anyMatch(r -> "CONSEILLER".equals(r.getCodeRole()));
	}

	private static String normalizeLogin(String login) {
		if (login == null || login.isBlank()) {
			return null;
		}
		return login.trim().toLowerCase(Locale.ROOT);
	}

	private static Map<String, Object> personne(AppUser u, String login) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("login", u == null ? login : u.getUsername());
		m.put("libelle", display(u, login));
		m.put("actif", u == null ? null : u.getActif());
		m.put("role", u == null ? null : u.getRoles().stream().map(r -> r.getCodeRole()).findFirst().orElse(null));
		return m;
	}

	private static String label(Map<String, AppUser> users, String login) {
		return display(users.get(login == null ? null : login.toLowerCase(Locale.ROOT)), login);
	}

	private static String display(AppUser u, String login) {
		if (u == null) {
			return login;
		}
		String nom = String.join(" ",
				u.getPrenoms() == null ? "" : u.getPrenoms().trim(),
				u.getNom() == null ? "" : u.getNom().trim().toUpperCase(Locale.ROOT)).trim();
		return nom.isEmpty() ? u.getUsername() : nom + " (" + u.getUsername() + ")";
	}

	private static final class Plan {
		Iep iep;
		String source;
		AppUser cible;
		List<Integer> centreIds;
		List<SaisieWorkflow> saisies;
		int restants;
		Map<String, Long> parType;

		Map<String, Object> summary() {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("idIep", iep.getId());
			m.put("nomIep", iep.getNomIep());
			m.put("source", source);
			m.put("cible", cible.getUsername());
			m.put("nbCentres", centreIds.size());
			m.put("centresParType", parType);
			m.put("nbSaisies", saisies.size());
			m.put("centresRestantsSource", restants);
			return m;
		}
	}
}
