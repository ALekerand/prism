package com.dcspa.prism.repository.spec;

import com.dcspa.prism.dto.PromoteurListFilter;
import com.dcspa.prism.entity.Personnemorale;
import com.dcspa.prism.entity.Personnephysique;
import com.dcspa.prism.entity.Promoteur;
import com.dcspa.prism.security.AuthUser;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class PromoteurSpecifications {

	private PromoteurSpecifications() {
	}

	public static Specification<Promoteur> byFilter(PromoteurListFilter f) {
		return (root, query, cb) -> {
			List<Predicate> predicates = new ArrayList<>();
			if (f == null) {
				return cb.conjunction();
			}
			if (f.getTypePromoteur() != null && !f.getTypePromoteur().isBlank()) {
				predicates.add(cb.equal(cb.upper(root.get("typePromoteur")), f.getTypePromoteur().trim().toUpperCase()));
			}
			if (f.getCodePromoteur() != null && !f.getCodePromoteur().isBlank()) {
				predicates.add(cb.like(cb.lower(root.get("codePromoteur")), "%" + f.getCodePromoteur().trim().toLowerCase() + "%"));
			}
			if (f.getLibellePromoteur() != null && !f.getLibellePromoteur().isBlank()) {
				predicates.add(allWordsMatch(root, query, cb, f.getLibellePromoteur(), false));
			}
			if (f.getQ() != null && !f.getQ().isBlank()) {
				String q = f.getQ().trim();
				predicates.add(cb.or(
						SpecificationSupport.globalTextOrId(cb, root, q, "codePromoteur", "libellePromoteur"),
						allWordsMatch(root, query, cb, q, true)));
			}
			return cb.and(predicates.toArray(Predicate[]::new));
		};
	}

	/** Chaque mot saisi doit apparaître dans un des champs (l'ordre « nom prénom » / « prénom nom » est indifférent). */
	private static Predicate allWordsMatch(
			Root<Promoteur> root, CriteriaQuery<?> query, CriteriaBuilder cb, String text, boolean withContact) {
		List<Predicate> perWord = new ArrayList<>();
		for (String word : text.trim().split("\\s+")) {
			if (!word.isEmpty()) {
				perWord.add(nameMatches(root, query, cb, word, withContact));
			}
		}
		return perWord.isEmpty() ? cb.conjunction() : cb.and(perWord.toArray(Predicate[]::new));
	}

	/**
	 * Recherche par nom : libellé du promoteur, nom / prénom (dans les deux ordres) de la personne physique,
	 * dénomination / programme / représentant de la personne morale. {@code withContact} : ajoute contact et
	 * e-mail (texte libre).
	 */
	private static Predicate nameMatches(
			Root<Promoteur> root, CriteriaQuery<?> query, CriteriaBuilder cb, String text, boolean withContact) {
		String pattern = "%" + text.toLowerCase() + "%";

		Subquery<Integer> pp = query.subquery(Integer.class);
		Root<Personnephysique> p = pp.from(Personnephysique.class);
		List<Predicate> ppOr = new ArrayList<>();
		for (String attr : withContact
				? new String[] { "nom", "prenom", "libellePersonnePhysique", "contact", "mail" }
				: new String[] { "nom", "prenom", "libellePersonnePhysique" }) {
			ppOr.add(cb.like(cb.lower(p.<String>get(attr)), pattern));
		}
		ppOr.add(cb.like(cb.lower(cb.concat(cb.concat(p.<String>get("nom"), " "), p.<String>get("prenom"))), pattern));
		ppOr.add(cb.like(cb.lower(cb.concat(cb.concat(p.<String>get("prenom"), " "), p.<String>get("nom"))), pattern));
		pp.select(p.get("promoteur").get("id"))
				.where(cb.equal(p.get("promoteur").get("id"), root.get("id")), cb.or(ppOr.toArray(Predicate[]::new)));

		Subquery<Integer> pm = query.subquery(Integer.class);
		Root<Personnemorale> m = pm.from(Personnemorale.class);
		List<Predicate> pmOr = new ArrayList<>();
		for (String attr : withContact
				? new String[] { "denomination", "nomProgramme", "nomRepresentantLegalStructure", "contact", "mail" }
				: new String[] { "denomination", "nomProgramme", "nomRepresentantLegalStructure" }) {
			pmOr.add(cb.like(cb.lower(m.<String>get(attr)), pattern));
		}
		pm.select(m.get("promoteur").get("id"))
				.where(cb.equal(m.get("promoteur").get("id"), root.get("id")), cb.or(pmOr.toArray(Predicate[]::new)));

		return cb.or(
				cb.like(cb.lower(root.<String>get("libellePromoteur")), pattern),
				cb.exists(pp),
				cb.exists(pm));
	}

	public static Specification<Promoteur> idIn(Collection<Integer> ids) {
		return (root, query, cb) -> {
			if (ids == null || ids.isEmpty()) {
				return cb.disjunction();
			}
			return root.get("id").in(ids);
		};
	}

	public static Specification<Promoteur> noMatch() {
		return (root, query, cb) -> cb.disjunction();
	}
}
