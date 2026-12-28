package com.dcspa.prism.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

class MenuFeatureWriteGuardFilterTest {

	@AfterEach
	void clear() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void creationEtModificationDesCentresExigentLesDroitsMenu() {
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/alpha")).isEqualTo("CENTRES_ALPHA:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PUT", "/api/cec/12/infos")).isEqualTo("CENTRES_CEC:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PATCH", "/api/sie/3/actif")).isEqualTo("CENTRES_SIE:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("DELETE", "/api/cp/7")).isEqualTo("CENTRES_CP:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/admin/personnel")).isEqualTo("PERSONNEL:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("DELETE", "/api/promoteur/4")).isEqualTo("PROMOTEUR:MODIFIER");
	}

	@Test
	void referentielGeographiqueExigeParametrageGeographie() {
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/localite-d-implantation")).isEqualTo("PARAMETRAGE_GEOGRAPHIE:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PUT", "/api/sous-prefecture/4")).isEqualTo("PARAMETRAGE_GEOGRAPHIE:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("DELETE", "/api/drena-departement/9")).isEqualTo("PARAMETRAGE_GEOGRAPHIE:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/drena")).isEqualTo("PARAMETRAGE_GEOGRAPHIE:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PUT", "/api/iep/2")).isEqualTo("PARAMETRAGE_GEOGRAPHIE:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("GET", "/api/localite-d-implantation")).isNull();
	}

	@Test
	void promotionDesCpExigeCentresCpPromus() {
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/effectif-promu-cp")).isEqualTo("CENTRES_CP_PROMUS:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PUT", "/api/effectif-promu-cp/3")).isEqualTo("CENTRES_CP_PROMUS:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("DELETE", "/api/effectif-promu-cp/3")).isEqualTo("CENTRES_CP_PROMUS:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/effectif-promu-cec")).isEqualTo("APPRENANT_PROMUS:CREER");
	}

	@Test
	void administrationDesRolesEtDesDroitsExigeLesPermissionsAdmin() {
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("DELETE", "/api/app-role/3")).isEqualTo("ADMIN_ACTEURS:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/role-fonctionnalite-permission")).isEqualTo("ADMIN_ROLE_PERMISSIONS:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("DELETE", "/api/permission/1")).isEqualTo("ADMIN_ROLE_PERMISSIONS:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PUT", "/api/fonctionnalite/1")).isEqualTo("ADMIN_ROLE_PERMISSIONS:MODIFIER");
	}

	@Test
	void effectifsEtReferentielsExigentLaFonctionnaliteDuMenu() {
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/effectif-alpha")).isEqualTo("APPRENANT_EFFECTIF:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("DELETE", "/api/effectif-cp/9")).isEqualTo("APPRENANT_EFFECTIF:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PUT", "/api/effectif-abondan-sie/2")).isEqualTo("APPRENANT_ABANDON:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/effectif-situation-handicap-cec")).isEqualTo("APPRENANT_HANDICAP:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("DELETE", "/api/Periodicites/4")).isEqualTo("PARAMETRAGE_CENTRES_AUTORISATIONS:MODIFIER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/anneescolaire")).isEqualTo("PARAMETRAGE_AUTRES:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/diplome-personnel")).isEqualTo("PERSONNEL:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/milieu-implantation")).isEqualTo("PARAMETRAGE_GEOGRAPHIE:CREER");
	}

	@Test
	void lecturesEtEndpointsAutoProtegesNeSontPasConcernes() {
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("GET", "/api/alpha")).isNull();
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("GET", "/api/app-role")).isNull();
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/alpha/search")).isNull();
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/cp-niveau")).isNull();
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/auth/login")).isNull();
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PUT", "/api/saisie-workflows/soumettre")).isNull();
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/documents")).isNull();
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PUT", "/api/app-users/3")).isNull();
	}

	@Test
	void ecritureNonDeclareeRefuseeParDefaut() throws Exception {
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("POST", "/api/effectif-promu-cp-x")).isEqualTo("ADMINISTRATION_TECHNIQUE:CREER");
		assertThat(MenuFeatureWriteGuardFilter.requiredPermission("PUT", "/api/alphabetisation/1")).isEqualTo("ADMINISTRATION_TECHNIQUE:MODIFIER");
		MockHttpServletResponse response = run(user("CONSEILLER", List.of("CENTRES_ALPHA:CREER")), "DELETE", "/api/nouvelle-ressource/1");
		assertThat(response.getStatus()).isEqualTo(403);
		assertThat(response.getContentAsString()).contains("réservée à l'administration");
	}

	@Test
	void conseillerNePeutPasToucherAuxRoles() throws Exception {
		MockHttpServletResponse response = run(user("CONSEILLER", List.of("CENTRES_ALPHA:CREER", "APPRENANT_EFFECTIF:CREER")), "DELETE", "/api/app-role/1");
		assertThat(response.getStatus()).isEqualTo(403);
	}

	@Test
	void coordonnateurSansCreerEstRefuse() throws Exception {
		MockHttpServletResponse response = run(user("COORDONNATEUR", List.of("CENTRES_ALPHA:LIRE")), "POST", "/api/alpha");
		assertThat(response.getStatus()).isEqualTo(403);
		assertThat(response.getContentAsString()).contains("CENTRES_ALPHA:CREER");
	}

	@Test
	void conseillerAvecCreerPasse() throws Exception {
		MockHttpServletResponse response =
				run(user("CONSEILLER", List.of("CENTRES_ALPHA:LIRE", "CENTRES_ALPHA:CREER")), "POST", "/api/alpha");
		assertThat(response.getStatus()).isEqualTo(200);
	}

	private MockHttpServletResponse run(AuthUser user, String method, String uri) throws Exception {
		JwtAuthenticationToken token = mock(JwtAuthenticationToken.class);
		when(token.getPrincipal()).thenReturn(user);
		SecurityContextHolder.getContext().setAuthentication(token);
		MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
		MockHttpServletResponse response = new MockHttpServletResponse();
		FilterChain chain = mock(FilterChain.class);
		new MenuFeatureWriteGuardFilter().doFilter(request, response, chain);
		if (response.getStatus() == 403) {
			verify(chain, never()).doFilter(request, response);
		} else {
			verify(chain).doFilter(request, response);
		}
		return response;
	}

	private static AuthUser user(String role, List<String> permissions) {
		AuthUser u = mock(AuthUser.class);
		when(u.hasPermission(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
				.thenAnswer(inv -> permissions.contains(inv.getArgument(0) + ":" + inv.getArgument(1)));
		return u;
	}
}
