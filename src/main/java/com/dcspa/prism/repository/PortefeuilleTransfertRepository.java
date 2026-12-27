package com.dcspa.prism.repository;

import com.dcspa.prism.entity.PortefeuilleTransfert;
import java.util.Collection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PortefeuilleTransfertRepository extends JpaRepository<PortefeuilleTransfert, Integer> {

	Page<PortefeuilleTransfert> findByIdIepIn(Collection<Integer> ieps, Pageable pageable);
}
