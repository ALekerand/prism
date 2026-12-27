package com.dcspa.prism.service;

import com.dcspa.prism.entity.Centre;
import com.dcspa.prism.entity.CentreRattache;
import com.dcspa.prism.repository.CentreRepository;
import com.dcspa.prism.repository.spec.CentreCirconscriptionSpecifications;
import com.dcspa.prism.repository.spec.CentreListScopeSpecifications;
import com.dcspa.prism.security.AuthUser;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Accès aux centres et aux données qui leur sont rattachées : circonscription de l'utilisateur
 * (IEP / DRENA / région) et, pour un conseiller, son portefeuille (ses centres + non attribués de son IEP).
 * <p>
 * Même règle que la liste {@code /api/centres} ({@link CentreListScopeSpecifications#andOwnCentre}), pour les
 * endpoints génériques qui reçoivent un identifiant ou renvoient une table entière.
 */
@Service
@RequiredArgsConstructor
public class CentreAccessGuard {

	private final CentreRepository centreRepository;
	private final CirconscriptionResolver circonscriptionResolver;

	/** Spécification de périmètre sur {@link Centre} ; null = aucune restriction (vue nationale). */
	public Specification<Centre> scope(AuthUser user) {
		if (user == null) {
			return null;
		}
		return CentreListScopeSpecifications.andOwnCentre(
				CentreCirconscriptionSpecifications.forCentre(circonscriptionResolver.resolve(user)), user);
	}

	/** Identifiants accessibles parmi {@code centreIds} (tous si l'utilisateur n'est pas restreint). */
	public Set<Integer> accessibleAmong(Collection<Integer> centreIds, AuthUser user) {
		Set<Integer> ids = centreIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
		Specification<Centre> scope = scope(user);
		if (scope == null || ids.isEmpty()) {
			return ids;
		}
		Specification<Centre> inIds = (root, q, cb) -> root.get("id").in(ids);
		return centreRepository.findAll(Specification.where(scope).and(inIds)).stream()
				.map(Centre::getId)
				.collect(Collectors.toSet());
	}

	public boolean canAccess(Centre centre, AuthUser user) {
		if (centre == null || centre.getId() == null) {
			return scope(user) == null;
		}
		return accessibleAmong(List.of(centre.getId()), user).contains(centre.getId());
	}

	public boolean canAccess(CentreRattache row, AuthUser user) {
		return canAccess(CentreRattache.centreOf(row), user);
	}

	/** Liste générique : ne garde que les lignes dont le centre est dans le périmètre. */
	public <E extends CentreRattache> List<E> filterReadable(List<E> rows, AuthUser user) {
		if (scope(user) == null) {
			return rows;
		}
		Set<Integer> ok = accessibleAmong(rows.stream()
				.map(CentreRattache::centreOf)
				.filter(Objects::nonNull)
				.map(Centre::getId)
				.toList(), user);
		return rows.stream()
				.filter(r -> {
					Centre c = CentreRattache.centreOf(r);
					return c != null && ok.contains(c.getId());
				})
				.toList();
	}

	/** Détail générique : une ligne hors périmètre est traitée comme introuvable. */
	public <E extends CentreRattache> Optional<E> filterReadable(Optional<E> row, AuthUser user) {
		return row.filter(r -> canAccess(r, user));
	}

	/** Lecture par identifiant de centre : hors périmètre = introuvable (404). */
	public Centre requireReadable(Integer centreId, AuthUser user) {
		Centre centre = centreId == null ? null : centreRepository.findById(centreId).orElse(null);
		if (centre == null || !canAccess(centre, user)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Centre introuvable ou hors de votre périmètre.");
		}
		return centre;
	}

	public void requireWritable(Integer centreId, AuthUser user) {
		if (centreId == null) {
			return; // champ obligatoire : validé par le service métier
		}
		Centre centre = centreRepository.findById(centreId)
				.orElseThrow(() -> new IllegalArgumentException("Centre introuvable: " + centreId));
		requireWritable(centre, user);
	}

	/** Écriture : refus explicite (403) si le centre est hors périmètre. */
	public void requireWritable(Centre centre, AuthUser user) {
		if (centre != null && !canAccess(centre, user)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Accès refusé : ce centre n'est pas dans votre périmètre.");
		}
	}

	/** Écriture sur une ligne rattachée (centre résolu via {@code idCentre}, même typé). */
	public void requireWritable(CentreRattache row, AuthUser user) {
		if (row != null) {
			requireWritable(CentreRattache.centreOf(row), user);
		}
	}
}
