package com.dcspa.prism.repository;

import com.dcspa.prism.entity.EffectifPromuCp;
import com.dcspa.prism.repositorybase.BaseRepository;

public interface EffectifPromuCpRepository extends BaseRepository<EffectifPromuCp, Integer> {

	/** Le centre CP a-t-il encore au moins une ligne d'effectif promu ? */
	boolean existsByIdCentre_Id(Integer idCentre);
}
