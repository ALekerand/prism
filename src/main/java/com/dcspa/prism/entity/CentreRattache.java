package com.dcspa.prism.entity;

/**
 * Donnée rattachée à un centre par son champ {@code idCentre} : {@link Centre} ou centre typé
 * ({@link Alpha}, {@link Cec}, {@link Cp}, {@link Sie}). Le getter Lombok {@code getIdCentre()} de l'entité
 * satisfait ce contrat (type de retour covariant) ; sert au contrôle de périmètre ({@code CentreAccessGuard}).
 */
public interface CentreRattache {

	Object getIdCentre();

	/** Centre physique de rattachement (null si absent). */
	static Centre centreOf(CentreRattache row) {
		Object c = row == null ? null : row.getIdCentre();
		if (c instanceof Centre centre) {
			return centre;
		}
		if (c instanceof Alpha a) {
			return a.getCentre();
		}
		if (c instanceof Cec a) {
			return a.getCentre();
		}
		if (c instanceof Cp a) {
			return a.getCentre();
		}
		if (c instanceof Sie a) {
			return a.getCentre();
		}
		return null;
	}
}
