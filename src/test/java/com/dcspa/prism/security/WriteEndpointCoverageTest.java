package com.dcspa.prism.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Garde-fou : chaque endpoint d'écriture de l'API est soit rattaché à une fonctionnalité du menu, soit déclaré
 * auto-protégé. Un nouvel endpoint d'écriture non déclaré est refusé par défaut (sauf administration) : ce test
 * liste ceux qui tomberaient dans ce cas, pour qu'on décide consciemment de leur droit.
 */
class WriteEndpointCoverageTest {

	/** Écritures volontairement réservées à l'administration technique (aucun écran métier ne les utilise). */
	private static final Set<String> ADMIN_ONLY = Set.of();

	@Test
	void toutEndpointDEcritureADesDroitsExplicites() throws Exception {
		Set<String> nonDeclares = new TreeSet<>();
		for (String[] ep : writeEndpoints()) {
			String required = MenuFeatureWriteGuardFilter.requiredPermission(ep[0], ep[1]);
			if (required != null && required.startsWith(MenuFeatureWriteGuardFilter.DEFAULT_DENY_FEATURE + ":")
					&& !ADMIN_ONLY.contains(ep[0] + " " + ep[1])) {
				nonDeclares.add(ep[0] + " " + ep[1]);
			}
		}
		assertThat(nonDeclares).as("endpoints d'écriture sans droit déclaré (MenuFeatureWriteGuardFilter)").isEmpty();
	}

	@Test
	void leScanTrouveBienLesEcritures() throws Exception {
		List<String[]> eps = writeEndpoints();
		assertThat(eps.size()).isGreaterThan(200);
		assertThat(eps).anyMatch(e -> e[0].equals("DELETE") && e[1].startsWith("/api/app-role/"));
	}

	static List<String[]> writeEndpoints() throws Exception {
		ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
		scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
		List<String[]> out = new ArrayList<>();
		for (var bd : scanner.findCandidateComponents("com.dcspa.prism")) {
			Class<?> type = Class.forName(bd.getBeanClassName());
			RequestMapping base = AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
			String[] bases = base == null ? new String[] {""} : paths(base);
			for (Method m : type.getDeclaredMethods()) {
				RequestMapping rm = AnnotatedElementUtils.findMergedAnnotation(m, RequestMapping.class);
				if (rm == null) {
					continue;
				}
				for (RequestMethod verb : rm.method()) {
					if (verb == RequestMethod.GET || verb == RequestMethod.HEAD || verb == RequestMethod.OPTIONS) {
						continue;
					}
					for (String b : bases) {
						for (String p : paths(rm)) {
							out.add(new String[] {verb.name(), (b + p).replaceAll("\\{[^}]+}", "1")});
						}
					}
				}
			}
		}
		return out;
	}

	private static String[] paths(RequestMapping rm) {
		String[] p = rm.path().length > 0 ? rm.path() : rm.value();
		return p.length == 0 ? new String[] {""} : p;
	}
}
