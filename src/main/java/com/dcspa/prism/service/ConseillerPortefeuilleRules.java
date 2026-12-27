package com.dcspa.prism.service;

import com.dcspa.prism.security.AuthUser;

/**
 * Portefeuille d'un conseiller (décision métier 2026-12-28) : il voit et gère les centres <b>de son IEP</b> dont il
 * est l'auteur ({@code centre.enregistrePar}), ainsi que les centres <b>non attribués</b> de son IEP tant qu'un
 * coordonnateur / administrateur ne les a pas attribués. Un remplaçant reçoit le portefeuille de son prédécesseur
 * par transfert ({@link PortefeuilleConseillerService}).
 */
public final class ConseillerPortefeuilleRules {

	private ConseillerPortefeuilleRules() {
	}

	/** Conseiller « pur » (sans rôle validateur ni administrateur) : seul concerné par le portefeuille. */
	public static boolean appliesTo(AuthUser user) {
		return user != null
				&& user.hasRole("CONSEILLER")
				&& !user.hasAnyRole("COORDONNATEUR", "IEPP", "SUPERVISEUR", "SUPERVISEUR_AENF", "DIRECTEUR",
						"ADMIN", "SUPER_ADMIN", "SUPER_ROOT");
	}

	/** Centre de l'IEP du conseiller, dont il est l'auteur ou non attribué. */
	public static boolean inPortefeuille(AuthUser user, Integer centreIep, String centreAuteur) {
		if (user == null || user.getIdIep() == null || centreIep == null || !user.getIdIep().equals(centreIep)) {
			return false;
		}
		return isUnassigned(centreAuteur) || sameLogin(user.getUsername(), centreAuteur);
	}

	public static boolean isUnassigned(String centreAuteur) {
		return centreAuteur == null || centreAuteur.isBlank();
	}

	public static boolean sameLogin(String a, String b) {
		return a != null && b != null && !a.isBlank() && a.trim().equalsIgnoreCase(b.trim());
	}
}
