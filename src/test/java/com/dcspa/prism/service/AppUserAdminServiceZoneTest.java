package com.dcspa.prism.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;

import com.dcspa.prism.entity.AppRole;
import com.dcspa.prism.entity.AppUser;
import com.dcspa.prism.entity.Departement;
import com.dcspa.prism.entity.Drena;
import com.dcspa.prism.entity.Iep;
import com.dcspa.prism.entity.Region;
import com.dcspa.prism.repository.DrenaDepartementRepository;
import com.dcspa.prism.repository.IeppRepository;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Zone de l'utilisateur alignée sur celle des centres (IEP → DRENA). */
@ExtendWith(MockitoExtension.class)
class AppUserAdminServiceZoneTest {

	@Mock
	private IeppRepository ieppRepository;

	@Mock
	private DrenaDepartementRepository drenaDepartementRepository;

	@InjectMocks
	private AppUserAdminService service;

	private Iep cocody;

	@BeforeEach
	void setUp() {
		cocody = new Iep();
		cocody.setId(1);
		cocody.setNomIep("IEP Cocody");
		cocody.setIdDrena(drena(1));
		lenient().when(ieppRepository.findById(1)).thenReturn(Optional.of(cocody));
	}

	private static Drena drena(int id) {
		Drena d = new Drena();
		d.setId(id);
		return d;
	}

	private static Set<AppRole> role(String code) {
		AppRole r = new AppRole();
		r.setCodeRole(code);
		return Set.of(r);
	}

	@Test
	void conseillerSansIepRefuse() {
		AppUser u = new AppUser();
		u.setIdDrena(drena(1));
		assertThatThrownBy(() -> service.validateScopeForRoles(role("CONSEILLER"), u))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("IEP est obligatoire");
	}

	@Test
	void coordonnateurDrenaDeduiteDeLiep() {
		AppUser u = new AppUser();
		u.setIdIep(cocody);
		u.setIdDrena(drena(5)); // saisie contradictoire : corrigée
		service.validateScopeForRoles(role("COORDONNATEUR"), u);
		assertThat(u.getIdDrena().getId()).isEqualTo(1);
	}

	@Test
	void superviseurSansDrenaNiIepRefuse() {
		AppUser u = new AppUser();
		assertThatThrownBy(() -> service.validateScopeForRoles(role("SUPERVISEUR"), u))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("DRENA est obligatoire");
	}

	@Test
	void superviseurIepHorsDeSaDrenaRefuse() {
		AppUser u = new AppUser();
		u.setIdDrena(drena(2));
		u.setIdIep(cocody);
		assertThatThrownBy(() -> service.validateScopeForRoles(role("SUPERVISEUR"), u))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("n'appartient pas à la DRENA");
	}

	@Test
	void superviseurDrenaDeduiteDeLiep() {
		AppUser u = new AppUser();
		u.setIdIep(cocody);
		service.validateScopeForRoles(role("SUPERVISEUR"), u);
		assertThat(u.getIdDrena().getId()).isEqualTo(1);
	}

	@Test
	void regionIncoherenteRefusee() {
		AppUser u = new AppUser();
		u.setIdIep(cocody);
		Region r = new Region();
		r.setId(2);
		u.setIdRegion(r);
		lenient().when(drenaDepartementRepository.existsByIdDrena_IdAndIdDepartement_IdRegion_Id(1, 2)).thenReturn(false);
		assertThatThrownBy(() -> service.validateScopeForRoles(role("CONSEILLER"), u))
				.hasMessageContaining("région");
	}

	@Test
	void departementHorsDrenaRefuse() {
		AppUser u = new AppUser();
		u.setIdIep(cocody);
		Departement d = new Departement();
		d.setId(49);
		u.setIdDepartement(d);
		lenient().when(drenaDepartementRepository.existsByIdDrena_IdAndIdDepartement_Id(1, 49)).thenReturn(false);
		assertThatThrownBy(() -> service.validateScopeForRoles(role("CONSEILLER"), u))
				.hasMessageContaining("département");
	}

	@Test
	void rolesCentrauxSansContrainte() {
		AppUser u = new AppUser();
		service.validateScopeForRoles(role("SUPERVISEUR_AENF"), u);
		service.validateScopeForRoles(role("ADMIN"), u);
		assertThat(u.getIdDrena()).isNull();
	}
}
