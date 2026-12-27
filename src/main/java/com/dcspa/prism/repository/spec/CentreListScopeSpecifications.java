package com.dcspa.prism.repository.spec;

import com.dcspa.prism.entity.Centre;
import com.dcspa.prism.entity.Document;
import com.dcspa.prism.security.AuthUser;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

/**
 * Périmètre du conseiller = son <b>portefeuille</b> (décision métier 2026-12-28) : les centres de son IEP qu'il a
 * enregistrés ({@code centre.enregistrePar}) et les centres non attribués de son IEP. Un remplaçant reçoit le
 * portefeuille de son prédécesseur par transfert (écran « Portefeuilles conseillers »).
 * <p>
 * Le filtre IEP est explicite : un conseiller sans IEP ne voit rien.
 * <p>
 * Coordonnateur / IEPP / superviseur : non concernés (périmètre géographique IEP / DRENA seul).
 * Les noms historiques ({@code Own...}) sont conservés pour ne pas modifier les appelants.
 */
public final class CentreListScopeSpecifications {

	private CentreListScopeSpecifications() {
	}

	public static <T> Specification<T> combine(Specification<T> geographicScope, AuthUser user) {
		Specification<T> own = forConseillerOwnCentres(user);
		if (geographicScope == null && own == null) {
			return null;
		}
		if (geographicScope == null) {
			return own;
		}
		if (own == null) {
			return geographicScope;
		}
		return Specification.where(geographicScope).and(own);
	}

	/** Alpha / CEC / CP / SIE : {@code centre.idIep}. */
	public static <T> Specification<T> forConseillerOwnCentres(AuthUser user) {
		return conseillerIep(user, (root) -> root.join("centre", JoinType.INNER));
	}

	/** Entité {@link Centre} elle-même. */
	public static Specification<Centre> forCentreOwnedBy(AuthUser user) {
		return conseillerIep(user, (root) -> root);
	}

	/** Documents rattachés à un centre de l'IEP du conseiller. */
	public static Specification<Document> forConseillerOwnDocuments(AuthUser user) {
		return conseillerIep(user, (root) -> root.join("idCentre", JoinType.INNER));
	}

	public static Specification<Document> forDocumentListScope(
			Specification<Document> geographicScope, AuthUser user) {
		return CentreCirconscriptionSpecifications.andNullable(
				geographicScope, forConseillerOwnDocuments(user));
	}

	/** Stats dashboard : filtre géo + IEP du conseiller sur l’entité {@link Centre}. */
	public static Specification<Centre> andOwnCentre(
			Specification<Centre> geographicStats, AuthUser user) {
		return CentreCirconscriptionSpecifications.andNullable(geographicStats, forCentreOwnedBy(user));
	}

	/** Stats Alpha/CEC/CP/SIE (et autres entités jointes via {@code centre}). */
	public static <T> Specification<T> andOwnTypedCentres(Specification<T> geographicStats, AuthUser user) {
		return CentreCirconscriptionSpecifications.andNullable(geographicStats, forConseillerOwnCentres(user));
	}

	/** Personnel / documents / partenariats : {@code idCentre} est un {@link Centre}. */
	public static <T> Specification<T> forConseillerOwnViaIdCentre(AuthUser user) {
		return conseillerIep(user, (root) -> root.join("idCentre", JoinType.INNER));
	}

	/** Visites / contrôles / évaluations / performances : {@code idAlpha.centre}. */
	public static <T> Specification<T> forConseillerOwnViaAlpha(AuthUser user) {
		return conseillerIep(user, (root) -> root.join("idAlpha", JoinType.INNER).join("centre", JoinType.INNER));
	}

	/** Effectifs : {@code idCentre} est Alpha/CEC/CP/SIE, puis {@code centre}. */
	public static <T> Specification<T> forConseillerOwnViaTypedCentre(AuthUser user) {
		return conseillerIep(user, (root) -> root.join("idCentre", JoinType.INNER).join("centre", JoinType.INNER));
	}

	public static <T> Specification<T> andOwnViaIdCentre(Specification<T> geographicStats, AuthUser user) {
		return CentreCirconscriptionSpecifications.andNullable(geographicStats, forConseillerOwnViaIdCentre(user));
	}

	public static <T> Specification<T> andOwnViaAlpha(Specification<T> geographicStats, AuthUser user) {
		return CentreCirconscriptionSpecifications.andNullable(geographicStats, forConseillerOwnViaAlpha(user));
	}

	public static <T> Specification<T> andOwnViaTypedCentre(Specification<T> geographicStats, AuthUser user) {
		return CentreCirconscriptionSpecifications.andNullable(geographicStats, forConseillerOwnViaTypedCentre(user));
	}

	@FunctionalInterface
	private interface CentrePath {
		From<?, ?> centre(From<?, ?> root);
	}

	/**
	 * {@code null} hors conseiller ; sinon portefeuille : centre de son IEP dont il est l'auteur, ou non attribué
	 * ({@link com.dcspa.prism.service.ConseillerPortefeuilleRules}). Sans IEP ou sans login : aucun résultat.
	 */
	private static <T> Specification<T> conseillerIep(AuthUser user, CentrePath path) {
		if (user == null || !user.hasRole("CONSEILLER")) {
			return null;
		}
		Integer iep = user.getIdIep();
		String me = user.getUsername() == null ? null : user.getUsername().trim().toLowerCase();
		if (iep == null || me == null || me.isEmpty()) {
			return (root, query, cb) -> cb.disjunction();
		}
		return (root, query, cb) -> portefeuille(cb, path.centre(root), iep, me);
	}

	private static Predicate portefeuille(CriteriaBuilder cb, From<?, ?> centre, Integer iep, String me) {
		var auteur = centre.<String>get("enregistrePar");
		return cb.and(
				cb.equal(centre.get("idIep").get("id"), iep),
				cb.or(cb.isNull(auteur), cb.equal(cb.trim(auteur), ""), cb.equal(cb.lower(cb.trim(auteur)), me)));
	}
}
