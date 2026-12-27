package com.dcspa.prism.service;

import com.dcspa.prism.entity.Cp;
import com.dcspa.prism.entity.EffectifPromuCp;
import com.dcspa.prism.repository.CpRepository;
import com.dcspa.prism.repository.EffectifPromuCpRepository;
import com.dcspa.prism.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Centres CP promus (classes passerelles).
 * <p>
 * Promouvoir un centre = enregistrer au moins une ligne d'effectif promu pour ce centre : le drapeau
 * {@code cp.EST_PROMU} suit l'existence de ces lignes (posé à la création, retiré quand la dernière ligne
 * est supprimée ou rattachée à un autre centre). Un centre promu sort de la liste CP standard.
 * Seuls les centres du périmètre de l'utilisateur peuvent être promus ({@link CentreAccessGuard}).
 */
@Service
@RequiredArgsConstructor
public class EffectifPromuCpService {

	private final EffectifPromuCpRepository repository;
	private final CpRepository cpRepository;
	private final CentreAccessGuard centreAccessGuard;

	@Transactional(readOnly = true)
	public List<EffectifPromuCp> findAll() {
		return repository.findAll();
	}

	@Transactional(readOnly = true)
	public Optional<EffectifPromuCp> findById(Integer id) {
		return repository.findById(id);
	}

	@Transactional
	public EffectifPromuCp save(EffectifPromuCp entity, AuthUser user) {
		Integer nouveauCentre = centreId(entity);
		Integer ancienCentre = entity.getId() == null ? null
				: repository.findById(entity.getId()).map(EffectifPromuCpService::centreId).orElse(null);
		if (ancienCentre != null) {
			centreAccessGuard.requireWritable(ancienCentre, user);
		}
		centreAccessGuard.requireWritable(nouveauCentre, user);
		EffectifPromuCp saved = repository.save(entity);
		synchroniserStatut(nouveauCentre);
		if (ancienCentre != null && !ancienCentre.equals(nouveauCentre)) {
			synchroniserStatut(ancienCentre);
		}
		return saved;
	}

	@Transactional
	public void deleteById(Integer id, AuthUser user) {
		Integer centre = repository.findById(id).map(EffectifPromuCpService::centreId).orElse(null);
		if (centre != null) {
			centreAccessGuard.requireWritable(centre, user);
		}
		repository.deleteById(id);
		synchroniserStatut(centre);
	}

	/** EST_PROMU = le centre a au moins une ligne d'effectif promu. */
	private void synchroniserStatut(Integer idCentre) {
		if (idCentre == null) {
			return;
		}
		cpRepository.findById(idCentre).ifPresent(cp -> {
			boolean promu = repository.existsByIdCentre_Id(idCentre);
			if (!Objects.equals(cp.getEstPromu(), promu)) {
				cp.setEstPromu(promu);
				cpRepository.save(cp);
			}
		});
	}

	private static Integer centreId(EffectifPromuCp e) {
		Cp cp = e.getIdCentre();
		return cp == null ? null : cp.getId();
	}
}
