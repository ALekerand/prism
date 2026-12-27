package com.dcspa.prism.repository;

import com.dcspa.prism.dto.CentreAuteurScope;
import com.dcspa.prism.entity.Centre;
import com.dcspa.prism.repositorybase.BaseRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CentreRepository extends BaseRepository<Centre, Integer>, JpaSpecificationExecutor<Centre> {

	Optional<Centre> findByCodeCentre(String codeCentre);

	boolean existsByCodeCentre(String codeCentre);

	@Query("""
			select new com.dcspa.prism.dto.CentreAuteurScope(c.id, c.enregistrePar, iep.id)
			from Centre c
			left join c.idIep iep
			where c.id in :ids
			""")
	List<CentreAuteurScope> findAuteurScopesByIdIn(@Param("ids") Collection<Integer> ids);

	/** Centres d'une IEP dont l'utilisateur est titulaire (portefeuille conseiller). */
	@Query("select count(c) from Centre c where c.idIep.id = :iep and lower(trim(c.enregistrePar)) = lower(trim(:login))")
	long countByIdIep_IdAndEnregistreParIgnoreCase(@Param("iep") Integer iep, @Param("login") String login);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("update Centre c set c.actif = :actif where c.id = :id")
	int updateActifById(@Param("id") Integer id, @Param("actif") Boolean actif);
}
