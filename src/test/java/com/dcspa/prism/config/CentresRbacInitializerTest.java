package com.dcspa.prism.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dcspa.prism.entity.AppRole;
import com.dcspa.prism.entity.Fonctionnalite;
import com.dcspa.prism.entity.Permission;
import com.dcspa.prism.entity.RoleFonctionnalitePermission;
import com.dcspa.prism.repository.AppRoleRepository;
import com.dcspa.prism.repository.FonctionnaliteRepository;
import com.dcspa.prism.repository.PermissionRepository;
import com.dcspa.prism.repository.RoleFonctionnalitePermissionRepository;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Droits menu Centres / Personnel / Promoteurs avec les codes du catalogue menu. */
@ExtendWith(MockitoExtension.class)
class CentresRbacInitializerTest {

	@Mock
	private AppRoleRepository appRoleRepository;
	@Mock
	private FonctionnaliteRepository fonctionnaliteRepository;
	@Mock
	private PermissionRepository permissionRepository;
	@Mock
	private RoleFonctionnalitePermissionRepository roleFonctionnalitePermissionRepository;

	@InjectMocks
	private CentresRbacInitializer initializer;

	private AppRole conseiller;
	private AppRole coordonnateur;

	@BeforeEach
	void setUp() {
		conseiller = role("CONSEILLER");
		coordonnateur = role("COORDONNATEUR");
		lenient().when(appRoleRepository.findByCodeRole(anyString())).thenReturn(Optional.empty());
		when(appRoleRepository.findByCodeRole("CONSEILLER")).thenReturn(Optional.of(conseiller));
		when(appRoleRepository.findByCodeRole("COORDONNATEUR")).thenReturn(Optional.of(coordonnateur));
		for (String code : List.of("LIRE", "CREER", "MODIFIER")) {
			when(permissionRepository.findByCodePermission(code)).thenReturn(Optional.of(perm(code)));
		}
		for (String code : List.of(
				"CENTRES_ALPHA", "CENTRES_CEC", "CENTRES_CP", "CENTRES_SIE", "CENTRES_CP_PROMUS", "PERSONNEL", "PROMOTEUR")) {
			when(fonctionnaliteRepository.findByCodeFonctionnalite(code)).thenReturn(Optional.of(fn(code)));
		}
		when(roleFonctionnalitePermissionRepository.existsByRole_IdAndFonctionnalite_IdAndPermission_Id(
				anyInt(), anyInt(), anyInt())).thenReturn(false);
	}

	@Test
	void conseillerGereSesCentresEtPersonnelEtLitLesPromoteurs() {
		Set<String> granted = grantsFor(conseiller);
		assertThat(granted).contains(
				"CENTRES_ALPHA:CREER", "CENTRES_SIE:MODIFIER", "CENTRES_CP_PROMUS:CREER", "PERSONNEL:CREER",
				"PERSONNEL:MODIFIER", "PROMOTEUR:LIRE");
		assertThat(granted).doesNotContain("PROMOTEUR:CREER", "PROMOTEUR:MODIFIER");
	}

	@Test
	void coordonnateurConsulteSeulement() {
		Set<String> granted = grantsFor(coordonnateur);
		assertThat(granted).contains("CENTRES_CP:LIRE", "PERSONNEL:LIRE", "PROMOTEUR:LIRE");
		assertThat(granted).allMatch(g -> g.endsWith(":LIRE"));
	}

	private Set<String> grantsFor(AppRole role) {
		initializer.initCentresMenuPermissions();
		ArgumentCaptor<RoleFonctionnalitePermission> captor = ArgumentCaptor.forClass(RoleFonctionnalitePermission.class);
		verify(roleFonctionnalitePermissionRepository, atLeastOnce()).save(captor.capture());
		return captor.getAllValues().stream()
				.filter(r -> r.getRole() == role)
				.map(r -> r.getFonctionnalite().getCodeFonctionnalite() + ":" + r.getPermission().getCodePermission())
				.collect(Collectors.toSet());
	}

	private static AppRole role(String code) {
		AppRole r = new AppRole();
		r.setId(code.hashCode());
		r.setCodeRole(code);
		return r;
	}

	private static Permission perm(String code) {
		Permission p = new Permission();
		p.setId(code.hashCode());
		p.setCodePermission(code);
		return p;
	}

	private static Fonctionnalite fn(String code) {
		Fonctionnalite f = new Fonctionnalite();
		f.setId(code.hashCode());
		f.setCodeFonctionnalite(code);
		return f;
	}
}
