package com.dcspa.prism.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Suppression complète d'un centre (fiche de type Alpha / CEC / CP / SIE, ses niveaux et la ligne {@code centre}).
 * <p>
 * Auparavant seule la fiche de type était supprimée : la ligne {@code centre} restait orpheline (invisible dans les
 * listes mais conservée avec son personnel). Désormais la suppression est refusée (409) tant que des données métier
 * sont rattachées au centre — personnel, effectifs, visites, documents… — l'utilisateur est invité à désactiver le
 * centre. Les tables dépendantes sont lues dans le schéma (clés étrangères vers {@code centre} et la table de type) :
 * une nouvelle table liée est donc prise en compte sans modifier ce code.
 */
@Service
public class CentreDeletionService {

	/** Types de centre : table de la fiche et table de ses niveaux (supprimée avec la fiche). */
	public enum Kind {
		ALPHA("alpha", "alpha_niveau"),
		CEC("cec", "cec_niveau"),
		CP("cp", "cp_niveau"),
		SIE("sie", "sie_niveau");

		final String table;
		final String niveauTable;

		Kind(String table, String niveauTable) {
			this.table = table;
			this.niveauTable = niveauTable;
		}
	}

	record Reference(String table, String column) {}

	@PersistenceContext
	private EntityManager em;

	private volatile Map<Kind, List<Reference>> blockingReferences;

	/**
	 * Supprime le centre {@code idCentre} de type {@code kind}. Le contrôle de périmètre est fait par l'appelant.
	 *
	 * @throws ResponseStatusException 409 si des données métier sont encore rattachées au centre
	 */
	@Transactional
	public boolean deleteCentre(Kind kind, Integer idCentre) {
		if (idCentre == null || count("SELECT COUNT(*) FROM " + kind.table + " WHERE id_centre = :id", idCentre) == 0) {
			return false;
		}
		Map<String, Long> blockers = countBlockingData(kind, idCentre);
		if (!blockers.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, blockingMessage(blockers));
		}
		em.flush();
		exec("DELETE FROM " + kind.niveauTable + " WHERE id_centre = :id", idCentre);
		exec("DELETE FROM " + kind.table + " WHERE id_centre = :id", idCentre);
		if (!centreStillTyped(idCentre)) {
			exec("DELETE FROM centre WHERE id_centre = :id", idCentre);
		}
		em.clear();
		return true;
	}

	private long count(String sql, Integer id) {
		Number n = (Number) em.createNativeQuery(sql).setParameter("id", id).getSingleResult();
		return n == null ? 0 : n.longValue();
	}

	/** Données métier rattachées (libellé lisible → nombre de lignes). */
	Map<String, Long> countBlockingData(Kind kind, Integer idCentre) {
		Map<String, Long> out = new LinkedHashMap<>();
		for (Reference ref : references().get(kind)) {
			Number n = (Number) em.createNativeQuery(
							"SELECT COUNT(*) FROM `" + ref.table() + "` WHERE `" + ref.column() + "` = :id")
					.setParameter("id", idCentre)
					.getSingleResult();
			if (n != null && n.longValue() > 0) {
				out.merge(humanLabel(ref.table()), n.longValue(), Long::sum);
			}
		}
		return out;
	}

	private boolean centreStillTyped(Integer idCentre) {
		for (Kind k : Kind.values()) {
			Number n = (Number) em.createNativeQuery("SELECT COUNT(*) FROM " + k.table + " WHERE id_centre = :id")
					.setParameter("id", idCentre)
					.getSingleResult();
			if (n != null && n.longValue() > 0) {
				return true;
			}
		}
		return false;
	}

	private void exec(String sql, Integer id) {
		em.createNativeQuery(sql).setParameter("id", id).executeUpdate();
	}

	private Map<Kind, List<Reference>> references() {
		Map<Kind, List<Reference>> cached = blockingReferences;
		if (cached != null) {
			return cached;
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("""
				SELECT TABLE_NAME, COLUMN_NAME, REFERENCED_TABLE_NAME
				FROM information_schema.KEY_COLUMN_USAGE
				WHERE TABLE_SCHEMA = DATABASE()
				  AND REFERENCED_TABLE_NAME IN ('centre', 'alpha', 'cec', 'cp', 'sie')
				""").getResultList();
		Map<Kind, List<Reference>> map = new LinkedHashMap<>();
		for (Kind kind : Kind.values()) {
			List<Reference> refs = new ArrayList<>();
			for (Object[] r : rows) {
				String table = String.valueOf(r[0]).toLowerCase(Locale.ROOT);
				String column = String.valueOf(r[1]);
				String referenced = String.valueOf(r[2]).toLowerCase(Locale.ROOT);
				boolean concerns = referenced.equals("centre") || referenced.equals(kind.table);
				boolean owned = table.equals(kind.niveauTable) || isTypeTable(table);
				if (concerns && !owned && refs.stream().noneMatch(x -> x.table().equals(table) && x.column().equals(column))) {
					refs.add(new Reference(table, column));
				}
			}
			map.put(kind, List.copyOf(refs));
		}
		blockingReferences = map;
		return map;
	}

	private static boolean isTypeTable(String table) {
		for (Kind k : Kind.values()) {
			if (k.table.equals(table)) {
				return true;
			}
		}
		return false;
	}

	static String humanLabel(String table) {
		if (table.equals("personnel")) return "personnel";
		if (table.startsWith("effectif")) return "effectifs";
		if (table.equals("visite") || table.startsWith("suivi_")) return "visites et suivis";
		if (table.equals("document")) return "documents";
		if (table.equals("appui_partenaire")) return "appuis partenaires";
		if (table.equals("evaluation") || table.equals("performance")) return "évaluations et performances";
		return "données d'activité";
	}

	static String blockingMessage(Map<String, Long> blockers) {
		StringBuilder sb = new StringBuilder("Suppression impossible : des données sont encore rattachées à ce centre (");
		boolean first = true;
		for (Map.Entry<String, Long> e : blockers.entrySet()) {
			if (!first) sb.append(", ");
			sb.append(e.getKey()).append(" : ").append(e.getValue());
			first = false;
		}
		return sb.append("). Supprimez-les d'abord ou désactivez le centre.").toString();
	}
}
