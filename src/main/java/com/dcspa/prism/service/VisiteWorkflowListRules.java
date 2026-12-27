package com.dcspa.prism.service;

import com.dcspa.prism.entity.Visite;
import com.dcspa.prism.security.AuthUser;
import java.util.Map;

/**
 * Visibilité des lignes « visite » en liste / détail pour le périmètre commission
 * (aligné sur {@link SaisieWorkflowVisibilityRules} + IEP / DRENA du centre Alpha).
 */
public final class VisiteWorkflowListRules {

	private VisiteWorkflowListRules() {
	}

	public static boolean isRowVisible(Visite visite, Map<String, Object> workflowRow, AuthUser user) {
		return isRowVisible(visite, workflowRow, user, null, null);
	}

	public static boolean isRowVisible(
			Visite visite,
			Map<String, Object> workflowRow,
			AuthUser user,
			Integer rowIep,
			Integer rowDrena) {
		if (user == null) {
			return false;
		}
		String statut = stringField(workflowRow, "workflowStatut");
		String proprietaire = stringField(workflowRow, "workflowProprietaire");
		String soumisPar = stringField(workflowRow, "workflowSoumisPar");
		Integer iep = rowIep != null ? rowIep : resolveDenormalizedIep(visite);
		// Conseiller : visites des centres de son portefeuille (les siens + non attribués de son IEP).
		return SaisieWorkflowVisibilityRules.rowVisibleInCommissionList(
				user, statut, proprietaire, soumisPar, iep, rowDrena, centreAuteur(visite));
	}

	private static String centreAuteur(Visite visite) {
		if (visite == null || visite.getIdAlpha() == null) {
			return null;
		}
		try {
			var centre = visite.getIdAlpha().getCentre();
			return centre == null ? null : centre.getEnregistrePar();
		} catch (RuntimeException ignored) {
			return null;
		}
	}

	private static Integer resolveDenormalizedIep(Visite visite) {
		if (visite == null || visite.getIdAlpha() == null) {
			return null;
		}
		try {
			return visite.getIdAlpha().getIdIep();
		} catch (RuntimeException ignored) {
			return null;
		}
	}

	private static String stringField(Map<String, Object> row, String key) {
		if (row == null) {
			return null;
		}
		Object v = row.get(key);
		return v == null ? null : String.valueOf(v);
	}
}
