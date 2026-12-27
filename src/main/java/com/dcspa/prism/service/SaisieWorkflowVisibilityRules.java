package com.dcspa.prism.service;

import com.dcspa.prism.security.AuthUser;
import java.util.Objects;

/**
 * Règles de visibilité des lignes de saisie (liste) pour le scénario commission :
 * conseiller : ses saisies + les fiches des centres de son portefeuille ; coordonnateur / IEPP : lignes de son IEP (tous statuts) ;
 * superviseur DRENA : lignes des IEP de sa DRENA (hors brouillon) ; niveau national : pas de filtre géographique.
 */
public final class SaisieWorkflowVisibilityRules {

	private SaisieWorkflowVisibilityRules() {
	}

	/** Sans auteur de centre connu : le centre est traité comme non attribué (filtre portefeuille appliqué en amont). */
	public static boolean rowVisibleInCommissionList(
			AuthUser user,
			String workflowStatut,
			String proprietaire,
			String soumisPar,
			Integer rowIepId,
			Integer rowDrenaId) {
		return rowVisibleInCommissionList(user, workflowStatut, proprietaire, soumisPar, rowIepId, rowDrenaId, null);
	}

	/**
	 * @param centreAuteur conseiller auteur du centre de la fiche ({@code centre.enregistrePar}), {@code null} si non
	 *                     attribué.
	 */
	public static boolean rowVisibleInCommissionList(
			AuthUser user,
			String workflowStatut,
			String proprietaire,
			String soumisPar,
			Integer rowIepId,
			Integer rowDrenaId,
			String centreAuteur) {
		if (user == null) {
			return false;
		}
		if (user.hasAnyRole("ADMIN", "SUPER_ADMIN", "SUPER_ROOT", "SUPERVISEUR_AENF", "DIRECTEUR")) {
			return true;
		}
		String st = workflowStatut == null || workflowStatut.isBlank() ? "BROUILLON" : workflowStatut;
		if (user.hasRole("CONSEILLER")) {
			String me = user.getUsername();
			if (Objects.equals(me, proprietaire) || Objects.equals(me, soumisPar)) {
				return true;
			}
			// Toute fiche d'un centre de son portefeuille (y compris l'historique d'un prédécesseur).
			return ConseillerPortefeuilleRules.inPortefeuille(user, rowIepId, centreAuteur);
		}
		if (user.hasRole("COORDONNATEUR") || user.hasRole("IEPP")) {
			if (user.getIdIep() != null && rowIepId != null && !user.getIdIep().equals(rowIepId)) {
				return false;
			}
			return true;
		}
		if (user.hasRole("SUPERVISEUR")) {
			if (user.getIdDrena() != null && rowDrenaId != null) {
				if (!user.getIdDrena().equals(rowDrenaId)) {
					return false;
				}
			} else if (user.getIdIep() != null && rowIepId != null && !user.getIdIep().equals(rowIepId)) {
				return false;
			}
			if ("BROUILLON".equals(st)) {
				return false;
			}
			return true;
		}
		if (user.getIdIep() != null && rowIepId != null && !user.getIdIep().equals(rowIepId)) {
			return false;
		}
		if ("BROUILLON".equals(st)) {
			return false;
		}
		return true;
	}
}
