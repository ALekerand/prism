package com.dcspa.prism.service;

import com.dcspa.prism.controller.support.PermissionGuard;
import com.dcspa.prism.entity.SaisieWorkflow;
import com.dcspa.prism.entity.SaisieWorkflowEvent;
import com.dcspa.prism.entity.SaisieWorkflowStatus;
import com.dcspa.prism.repository.SaisieWorkflowEventRepository;
import com.dcspa.prism.repository.SaisieWorkflowRepository;
import com.dcspa.prism.security.AuthUser;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;
import java.util.function.Function;
import com.dcspa.prism.dto.WorkflowRecordScope;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SaisieWorkflowService {
	private static final String[] ADMIN_ROLES = { "ADMIN", "SUPER_ADMIN", "SUPER_ROOT" };

	private final SaisieWorkflowRepository repository;
	private final SaisieWorkflowEventRepository eventRepository;
	private final CentreConseillerLabelService auteurLabelService;
	private final SaisieWorkflowRecordScopeService recordScopeService;

	@Transactional(readOnly = true)
	public Map<Integer, Map<String, Object>> statuses(String resourcePath, Collection<Integer> recordIds, AuthUser user) {
		Map<Integer, Map<String, Object>> out = new LinkedHashMap<>();
		for (Integer id : recordIds) {
			if (id != null) {
				out.put(id, draftRow(resourcePath, id, user));
			}
		}
		List<SaisieWorkflow> workflows = repository.findByResourcePathAndRecordIdIn(normalizeResource(resourcePath), out.keySet());
		Map<Integer, WorkflowRecordScope> scopeByRecord = new HashMap<>();
		if (user != null && user.hasRole("CONSEILLER") && !workflows.isEmpty()) {
			scopeByRecord.putAll(recordScopeService.resolveScopes(
					resourcePath, workflows.stream().map(SaisieWorkflow::getRecordId).toList()));
		}
		for (SaisieWorkflow workflow : workflows) {
			out.put(workflow.getRecordId(), toRow(workflow, user, w -> scopeByRecord.get(w.getRecordId())));
		}
		return out;
	}

	@Transactional(readOnly = true)
	public boolean isEditable(String resourcePath, Integer recordId) {
		return isEditable(resourcePath, recordId, null);
	}

	/**
	 * Avec {@code user} : un conseiller modifie ses brouillons / retours et ceux des centres de son portefeuille.
	 */
	@Transactional(readOnly = true)
	public boolean isEditable(String resourcePath, Integer recordId, AuthUser user) {
		return repository.findByResourcePathAndRecordId(normalizeResource(resourcePath), recordId)
				.map(w -> isEditable(w, user))
				.orElse(true);
	}

	@Transactional
	public ResponseEntity<?> claim(String resourcePath, Integer recordId, String feature, AuthUser user) {
		ResponseEntity<?> denied = requirePermission(user, feature, "MODIFIER");
		if (denied != null) {
			return denied;
		}
		if (user == null || !user.hasRole("CONSEILLER")) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN)
					.body(Map.of("message", "Seul un conseiller peut revendiquer une saisie."));
		}
		String me = username(user);
		SaisieWorkflow workflow = getOrCreate(resourcePath, recordId);
		if (workflow.getId() != null) {
			if (workflow.getProprietaire() != null && !workflow.getProprietaire().equals(me)
					&& !inPortefeuille(user, recordScope(workflow))) {
				return badRequest("Cette saisie est déjà attribuée à un autre utilisateur.");
			}
			if (workflow.getStatut() != SaisieWorkflowStatus.BROUILLON
					&& workflow.getStatut() != SaisieWorkflowStatus.RETOURNE) {
				return badRequest("Impossible de revendiquer une donnée déjà soumise ou validée.");
			}
		}
		boolean firstClaim = workflow.getProprietaire() == null;
		if (firstClaim) {
			// Fiche d'un centre de son portefeuille saisie par un autre : reprise sans effacer l'auteur d'origine.
			workflow.setProprietaire(me);
		}
		SaisieWorkflow saved = repository.save(workflow);
		if (firstClaim) {
			appendEvent(saved, "PRISE_EN_CHARGE", "Prise en charge", me, Instant.now(), null);
		}
		return ResponseEntity.ok(toRow(saved, user));
	}

	@Transactional
	public ResponseEntity<?> submit(String resourcePath, Integer recordId, String feature, AuthUser user) {
		ResponseEntity<?> denied = requirePermission(user, feature, "MODIFIER");
		if (denied != null) return denied;
		SaisieWorkflow workflow = getOrCreate(resourcePath, recordId);
		if (!isEditable(workflow, user)) {
			return badRequest("Soumission impossible : la donnée est déjà engagée dans le circuit de validation.");
		}
		boolean firstOwner = workflow.getProprietaire() == null && username(user) != null;
		boolean wasReturned = workflow.getStatut() == SaisieWorkflowStatus.RETOURNE;
		String returnComment = workflow.getCommentaireRetour();
		String returnActeur = workflow.getDecidePar();
		Instant returnDate = workflow.getDateDecision();
		if (firstOwner) {
			workflow.setProprietaire(username(user));
		}
		workflow.setStatut(SaisieWorkflowStatus.SOUMIS);
		workflow.setMotifRejet(null);
		// Snapshot : conserver le commentaire pour le badge du validateur suivant.
		// L’historique durable est le journal d’événements (le commentaire de retour n’y disparaît pas).
		workflow.setSoumisPar(username(user));
		workflow.setDateSoumission(Instant.now());
		workflow.setDecidePar(null);
		workflow.setDateDecision(null);
		// Nouveau cycle : réinitialiser les validateurs du snapshot (badges / paliers).
		workflow.setValideCoordPar(null);
		workflow.setValideSupPar(null);
		workflow.setValideCentralPar(null);
		SaisieWorkflow saved = repository.save(workflow);
		if (wasReturned) {
			appendLegacyReturnIfNeeded(saved, returnComment, returnActeur, returnDate);
		}
		if (firstOwner) {
			appendEvent(saved, "PRISE_EN_CHARGE", "Prise en charge", username(user), Instant.now(), null);
		}
		appendEvent(saved, "SOUMISSION", "Soumis pour validation", username(user), saved.getDateSoumission(), null);
		return ResponseEntity.ok(toRow(saved, user));
	}

	@Transactional
	public ResponseEntity<?> validate(String resourcePath, Integer recordId, String feature, AuthUser user) {
		SaisieWorkflow workflow = getExisting(resourcePath, recordId);
		RoleDecision decision = nextDecision(workflow);
		if (decision == null || decision.nextStatus == null) {
			return badRequest("Validation impossible pour le statut courant.");
		}
		ResponseEntity<?> denied = requireValidator(user, feature, decision.roles);
		if (denied != null) return denied;
		String me = username(user);
		String returnComment = workflow.getCommentaireRetour();
		workflow.setStatut(decision.nextStatus);
		workflow.setMotifRejet(null);
		workflow.setCommentaireRetour(null);
		workflow.setDecidePar(me);
		workflow.setDateDecision(Instant.now());
		recordValidatorStep(workflow, decision.nextStatus, me);
		SaisieWorkflow saved = repository.save(workflow);
		appendLegacyReturnIfNeeded(saved, returnComment, null, null);
		EventSpec spec = validationEvent(decision.nextStatus);
		appendEvent(saved, spec.action(), spec.libelle(), me, saved.getDateDecision(), null);
		return ResponseEntity.ok(toRow(saved, user));
	}

	@Transactional
	public ResponseEntity<?> reject(String resourcePath, Integer recordId, String feature, AuthUser user, String motif) {
		String cleanMotif = clean(motif);
		if (cleanMotif == null) {
			return badRequest("Le motif de rejet est obligatoire.");
		}
		SaisieWorkflow workflow = getExisting(resourcePath, recordId);
		ResponseEntity<?> denied = requireCurrentValidator(workflow, feature, user);
		if (denied != null) return denied;
		workflow.setStatut(SaisieWorkflowStatus.REJETE);
		workflow.setMotifRejet(cleanMotif);
		workflow.setCommentaireRetour(null);
		workflow.setDecidePar(username(user));
		workflow.setDateDecision(Instant.now());
		SaisieWorkflow saved = repository.save(workflow);
		appendEvent(saved, "REJET", "Rejeté", username(user), saved.getDateDecision(), saved.getMotifRejet());
		return ResponseEntity.ok(toRow(saved, user));
	}

	@Transactional
	public ResponseEntity<?> returnForCorrection(String resourcePath, Integer recordId, String feature, AuthUser user, String commentaire) {
		SaisieWorkflow workflow = getExisting(resourcePath, recordId);
		ResponseEntity<?> denied = requireCurrentValidator(workflow, feature, user);
		if (denied != null) return denied;
		workflow.setStatut(SaisieWorkflowStatus.RETOURNE);
		workflow.setMotifRejet(null);
		workflow.setCommentaireRetour(clean(commentaire));
		workflow.setDecidePar(username(user));
		workflow.setDateDecision(Instant.now());
		SaisieWorkflow saved = repository.save(workflow);
		appendEvent(
				saved,
				"RETOUR",
				"Retourné pour correction",
				username(user),
				saved.getDateDecision(),
				saved.getCommentaireRetour());
		return ResponseEntity.ok(toRow(saved, user));
	}

	public Map<String, Object> toRow(SaisieWorkflow workflow) {
		return toRow(workflow, null);
	}

	public Map<String, Object> toRow(SaisieWorkflow workflow, AuthUser user) {
		return toRow(workflow, user, this::recordScope);
	}

	private Map<String, Object> toRow(
			SaisieWorkflow workflow, AuthUser user, Function<SaisieWorkflow, WorkflowRecordScope> scopeOf) {
		Map<String, Object> row = draftRow(workflow.getResourcePath(), workflow.getRecordId(), user);
		row.put("workflowStatut", workflow.getStatut().name());
		row.put("workflowStatutLibelle", label(workflow.getStatut()));
		row.put("workflowEditable", isEditable(workflow, user, scopeOf));
		row.put("workflowMotifRejet", workflow.getMotifRejet());
		row.put("workflowCommentaireRetour", workflow.getCommentaireRetour());
		row.put("workflowSoumisPar", workflow.getSoumisPar());
		row.put("workflowProprietaire", workflow.getProprietaire());
		row.put("workflowDecidePar", workflow.getDecidePar());
		row.put("workflowValideCoordPar", workflow.getValideCoordPar());
		row.put("workflowValideSupPar", workflow.getValideSupPar());
		row.put("workflowValideCentralPar", workflow.getValideCentralPar());
		row.put("workflowDateSoumission", workflow.getDateSoumission());
		row.put("workflowDateDecision", workflow.getDateDecision());
		if (user != null) {
			SaisieWorkflowListTab tab = SaisieWorkflowQueueTabResolver.resolve(workflow, user);
			row.put("workflowOnglet", tab.name());
			row.put("workflowOngletLibelle", SaisieWorkflowQueueTabResolver.tabLabel(tab, user));
		}
		auteurLabelService.enrichWorkflowValidatorLabels(row);
		return row;
	}

	/**
	 * Timeline : journal d’événements s’il existe, sinon snapshot {@link SaisieWorkflow}
	 * (fiches antérieures à {@code saisie_workflow_event}).
	 */
	@Transactional(readOnly = true)
	public Map<String, Object> historique(String resourcePath, Integer recordId, AuthUser user) {
		String resource = normalizeResource(resourcePath);
		SaisieWorkflow workflow = repository.findByResourcePathAndRecordId(resource, recordId).orElse(null);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("resourcePath", resource);
		out.put("recordId", recordId);
		if (workflow == null) {
			out.put("workflowStatut", SaisieWorkflowStatus.BROUILLON.name());
			out.put("workflowStatutLibelle", label(SaisieWorkflowStatus.BROUILLON));
			out.put("etapes", List.of());
			return out;
		}
		out.put("workflowStatut", workflow.getStatut().name());
		out.put("workflowStatutLibelle", label(workflow.getStatut()));
		out.put("etapes", buildHistoriqueEtapes(workflow));
		return out;
	}

	private List<Map<String, Object>> buildHistoriqueEtapes(SaisieWorkflow workflow) {
		if (workflow.getId() != null) {
			List<SaisieWorkflowEvent> events = eventRepository.findByIdSaisieWorkflowOrderByIdAsc(workflow.getId());
			if (!events.isEmpty()) {
				return events.stream().map(this::toEtape).toList();
			}
		}
		return buildHistoriqueEtapesFromSnapshot(workflow);
	}

	private Map<String, Object> toEtape(SaisieWorkflowEvent event) {
		return etape(event.getAction(), event.getLibelle(), event.getActeur(), event.getDateEtape(), event.getDetail());
	}

	private List<Map<String, Object>> buildHistoriqueEtapesFromSnapshot(SaisieWorkflow workflow) {
		List<Map<String, Object>> etapes = new java.util.ArrayList<>();
		SaisieWorkflowStatus statut = workflow.getStatut();

		if (workflow.getProprietaire() != null) {
			etapes.add(etape("PRISE_EN_CHARGE", "Prise en charge", workflow.getProprietaire(), null, null));
		}
		if (workflow.getSoumisPar() != null || workflow.getDateSoumission() != null) {
			etapes.add(etape(
					"SOUMISSION",
					"Soumis pour validation",
					workflow.getSoumisPar(),
					workflow.getDateSoumission(),
					null));
		}
		if (workflow.getValideCoordPar() != null) {
			etapes.add(etape(
					"VALIDATION_COORDONNATEUR",
					"Validé par le coordonnateur",
					workflow.getValideCoordPar(),
					dateForStep(statut, SaisieWorkflowStatus.VALIDEE_COORDONNATEUR, workflow),
					null));
		}
		if (workflow.getValideSupPar() != null) {
			etapes.add(etape(
					"VALIDATION_SUPERVISEUR",
					"Validé par le superviseur",
					workflow.getValideSupPar(),
					dateForStep(statut, SaisieWorkflowStatus.VALIDEE_SUPERVISEUR, workflow),
					null));
		}
		if (workflow.getValideCentralPar() != null) {
			etapes.add(etape(
					"VALIDATION_CENTRALE",
					"Validé au niveau central",
					workflow.getValideCentralPar(),
					dateForStep(statut, SaisieWorkflowStatus.VALIDEE_CENTRALE, workflow),
					null));
		}
		if (statut == SaisieWorkflowStatus.REJETE) {
			etapes.add(etape(
					"REJET",
					"Rejeté",
					workflow.getDecidePar(),
					workflow.getDateDecision(),
					workflow.getMotifRejet()));
		} else if (statut == SaisieWorkflowStatus.RETOURNE || workflow.getCommentaireRetour() != null) {
			etapes.add(etape(
					"RETOUR",
					"Retourné pour correction",
					workflow.getDecidePar(),
					workflow.getDateDecision(),
					workflow.getCommentaireRetour()));
		}
		return etapes;
	}

	private Instant dateForStep(SaisieWorkflowStatus current, SaisieWorkflowStatus stepStatus, SaisieWorkflow workflow) {
		// Une seule DATE_DECISION en base : on l’associe à l’étape courante si elle correspond.
		if (current == stepStatus) {
			return workflow.getDateDecision();
		}
		return null;
	}

	private static Map<String, Object> etape(
			String action, String libelle, String acteur, Instant date, String detail) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("action", action);
		m.put("libelle", libelle);
		m.put("acteur", acteur);
		m.put("date", date);
		m.put("detail", detail);
		return m;
	}

	private void recordValidatorStep(SaisieWorkflow workflow, SaisieWorkflowStatus nextStatus, String username) {
		if (username == null) {
			return;
		}
		switch (nextStatus) {
			case VALIDEE_COORDONNATEUR -> workflow.setValideCoordPar(username);
			case VALIDEE_SUPERVISEUR -> workflow.setValideSupPar(username);
			case VALIDEE_CENTRALE -> workflow.setValideCentralPar(username);
			default -> { /* rien */ }
		}
	}

	private EventSpec validationEvent(SaisieWorkflowStatus nextStatus) {
		return switch (nextStatus) {
			case VALIDEE_COORDONNATEUR -> new EventSpec("VALIDATION_COORDONNATEUR", "Validé par le coordonnateur");
			case VALIDEE_SUPERVISEUR -> new EventSpec("VALIDATION_SUPERVISEUR", "Validé par le superviseur");
			case VALIDEE_CENTRALE -> new EventSpec("VALIDATION_CENTRALE", "Validé au niveau central");
			default -> new EventSpec(nextStatus.name(), label(nextStatus));
		};
	}

	private void appendLegacyReturnIfNeeded(SaisieWorkflow workflow, String comment, String acteur, Instant date) {
		if (comment == null || hasEvent(workflow.getId(), "RETOUR")) {
			return;
		}
		appendEvent(workflow, "RETOUR", "Retourné pour correction", acteur, date, comment);
	}

	private boolean hasEvent(Integer workflowId, String action) {
		if (workflowId == null || action == null) {
			return false;
		}
		return eventRepository.findByIdSaisieWorkflowOrderByIdAsc(workflowId).stream()
				.anyMatch(event -> action.equals(event.getAction()));
	}

	/**
	 * Transfert de portefeuille : la saisie en cours passe au nouveau conseiller ; l'étape est tracée dans
	 * l'historique (ancien → nouveau propriétaire).
	 */
	@Transactional
	public void transferOwnership(SaisieWorkflow workflow, String cible, String acteur) {
		String ancien = workflow.getProprietaire();
		workflow.setProprietaire(cible);
		SaisieWorkflow saved = repository.save(workflow);
		appendEvent(saved, "TRANSFERT_PORTEFEUILLE", "Transfert de portefeuille", acteur, Instant.now(),
				(ancien == null ? "non attribuée" : ancien) + " → " + cible);
	}

	private void appendEvent(
			SaisieWorkflow workflow, String action, String libelle, String acteur, Instant date, String detail) {
		if (workflow == null || workflow.getId() == null) {
			return;
		}
		SaisieWorkflowEvent event = new SaisieWorkflowEvent();
		event.setIdSaisieWorkflow(workflow.getId());
		event.setAction(action);
		event.setLibelle(libelle);
		event.setActeur(acteur);
		event.setDateEtape(date);
		event.setDetail(detail);
		eventRepository.save(event);
	}

	private SaisieWorkflow getOrCreate(String resourcePath, Integer recordId) {
		String resource = normalizeResource(resourcePath);
		return repository.findByResourcePathAndRecordId(resource, recordId).orElseGet(() -> {
			SaisieWorkflow workflow = new SaisieWorkflow();
			workflow.setResourcePath(resource);
			workflow.setRecordId(recordId);
			workflow.setStatut(SaisieWorkflowStatus.BROUILLON);
			return workflow;
		});
	}

	private SaisieWorkflow getExisting(String resourcePath, Integer recordId) {
		return repository.findByResourcePathAndRecordId(normalizeResource(resourcePath), recordId)
				.orElseThrow(() -> new IllegalArgumentException("Cette donnée n'a pas encore été soumise."));
	}

	private Map<String, Object> draftRow(String resourcePath, Integer recordId, AuthUser user) {
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("resourcePath", normalizeResource(resourcePath));
		row.put("recordId", recordId);
		row.put("workflowStatut", SaisieWorkflowStatus.BROUILLON.name());
		row.put("workflowStatutLibelle", label(SaisieWorkflowStatus.BROUILLON));
		row.put("workflowEditable", true);
		row.put("workflowMotifRejet", null);
		row.put("workflowCommentaireRetour", null);
		row.put("workflowProprietaire", null);
		row.put("workflowSoumisPar", null);
		if (user != null) {
			SaisieWorkflow draft = new SaisieWorkflow();
			draft.setResourcePath(normalizeResource(resourcePath));
			draft.setRecordId(recordId);
			draft.setStatut(SaisieWorkflowStatus.BROUILLON);
			SaisieWorkflowListTab tab = SaisieWorkflowQueueTabResolver.resolve(draft, user);
			row.put("workflowOnglet", tab.name());
			row.put("workflowOngletLibelle", SaisieWorkflowQueueTabResolver.tabLabel(tab, user));
		}
		return row;
	}

	/**
	 * Édition / suppression autorisées seulement en {@link SaisieWorkflowStatus#BROUILLON} ou
	 * {@link SaisieWorkflowStatus#RETOURNE} (retour validateur « retourner pour correction »).
	 * Après soumission ({@link SaisieWorkflowStatus#SOUMIS} et suivants jusqu’à validation centrale ou rejet),
	 * le saisisseur ne peut plus modifier ni supprimer l’enregistrement via l’API (filtre HTTP + UI).
	 */
	private boolean isEditable(SaisieWorkflow workflow, AuthUser user) {
		return isEditable(workflow, user, this::recordScope);
	}

	/**
	 * Conseiller : il modifie ses fiches et celles des centres de son portefeuille (les siens + non attribués de
	 * son IEP) ; un remplaçant reprend ainsi, après transfert, les fiches de son prédécesseur. Validateurs : une
	 * fiche renvoyée par un autre n'est pas corrigée par eux (consultation seulement). Le centre de la fiche n'est
	 * résolu que si nécessaire (fiche d'un autre auteur).
	 */
	private boolean isEditable(
			SaisieWorkflow workflow, AuthUser user, Function<SaisieWorkflow, WorkflowRecordScope> scopeOf) {
		if (!(workflow.getStatut() == SaisieWorkflowStatus.BROUILLON
				|| workflow.getStatut() == SaisieWorkflowStatus.RETOURNE)) {
			return false;
		}
		if (user == null || user.hasAnyRole(ADMIN_ROLES)) {
			return true;
		}
		String me = username(user);
		boolean mine = workflow.getProprietaire() == null || Objects.equals(me, workflow.getProprietaire());
		if (!user.hasRole("CONSEILLER")) {
			return workflow.getStatut() != SaisieWorkflowStatus.RETOURNE || mine;
		}
		return mine || inPortefeuille(user, scopeOf.apply(workflow));
	}

	private static boolean inPortefeuille(AuthUser user, WorkflowRecordScope scope) {
		return scope != null && ConseillerPortefeuilleRules.inPortefeuille(user, scope.idIep(), scope.enregistrePar());
	}

	private WorkflowRecordScope recordScope(SaisieWorkflow workflow) {
		if (workflow == null || workflow.getRecordId() == null) {
			return null;
		}
		return recordScopeService.resolveScopes(workflow.getResourcePath(), List.of(workflow.getRecordId()))
				.get(workflow.getRecordId());
	}

	private RoleDecision nextDecision(SaisieWorkflow workflow) {
		return switch (workflow.getStatut()) {
			case SOUMIS -> new RoleDecision(SaisieWorkflowStatus.VALIDEE_COORDONNATEUR, new String[] { "COORDONNATEUR" });
			case VALIDEE_COORDONNATEUR -> new RoleDecision(SaisieWorkflowStatus.VALIDEE_SUPERVISEUR, new String[] { "SUPERVISEUR" });
			case VALIDEE_SUPERVISEUR -> new RoleDecision(SaisieWorkflowStatus.VALIDEE_CENTRALE, new String[] { "SUPERVISEUR_AENF", "DIRECTEUR" });
			case BROUILLON, VALIDEE_CENTRALE, REJETE, RETOURNE -> null;
		};
	}

	private ResponseEntity<?> requireCurrentValidator(SaisieWorkflow workflow, String feature, AuthUser user) {
		RoleDecision decision = nextDecision(workflow);
		if (decision == null) {
			return badRequest("Décision impossible pour le statut courant.");
		}
		return requireValidator(user, feature, decision.roles);
	}

	private ResponseEntity<?> requireValidator(AuthUser user, String feature, String... roles) {
		ResponseEntity<?> denied = requirePermission(user, feature, "VALIDER");
		if (denied != null) return denied;
		if (user != null && (user.hasAnyRole(roles) || user.hasAnyRole(ADMIN_ROLES))) {
			return null;
		}
		return ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(Map.of("message", "Accès refusé: rôle " + Arrays.toString(roles) + " requis"));
	}

	private ResponseEntity<?> requirePermission(AuthUser user, String feature, String permission) {
		String cleanFeature = clean(feature);
		if (cleanFeature == null) {
			return null;
		}
		return PermissionGuard.require(user, cleanFeature, permission);
	}

	private String label(SaisieWorkflowStatus status) {
		return switch (status) {
			case BROUILLON -> "Brouillon";
			case SOUMIS -> "Soumis pour validation";
			case VALIDEE_COORDONNATEUR -> "Validé coordonnateur";
			case VALIDEE_SUPERVISEUR -> "Validé superviseur";
			case VALIDEE_CENTRALE -> "Validé central";
			case REJETE -> "Rejeté";
			case RETOURNE -> "Retourné pour correction";
		};
	}

	private static String normalizeResource(String resourcePath) {
		String clean = clean(resourcePath);
		if (clean == null) {
			throw new IllegalArgumentException("Ressource obligatoire");
		}
		return clean.startsWith("/") ? clean : "/" + clean;
	}

	private static String clean(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	private static String username(AuthUser user) {
		return user == null ? null : user.getUsername();
	}

	private record RoleDecision(SaisieWorkflowStatus nextStatus, String[] roles) {
	}

	private record EventSpec(String action, String libelle) {
	}

	private ResponseEntity<?> badRequest(String message) {
		return ResponseEntity.badRequest().body(Map.of("message", message));
	}
}
