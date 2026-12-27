package com.dcspa.prism.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Applique côté API les droits du catalogue menu sur les écritures des ressources « Centres », « Personnel »,
 * « Promoteurs » et du référentiel géographique (Paramétrage › Géographie) :
 * <ul>
 *   <li>{@code POST} (création) exige {@code <FONCTIONNALITE>:CREER} ;</li>
 *   <li>{@code PUT}, {@code PATCH}, {@code DELETE} (modification, activation, suppression) exigent
 *       {@code <FONCTIONNALITE>:MODIFIER}.</li>
 * </ul>
 * Les lectures ({@code GET}, {@code POST …/search}) restent régies par le périmètre du rôle dans les services, car
 * les listes de centres alimentent aussi les formulaires d'effectifs. Les rôles d'administration passent toujours
 * ({@link AuthUser#hasPermission}).
 */
public class MenuFeatureWriteGuardFilter extends OncePerRequestFilter {

	/** Préfixe d'API → code fonctionnalité menu. */
	record Rule(String apiPrefix, String feature) {}

	static final List<Rule> RULES = List.of(
			new Rule("/api/alpha", "CENTRES_ALPHA"),
			new Rule("/api/cec", "CENTRES_CEC"),
			new Rule("/api/cp", "CENTRES_CP"),
			new Rule("/api/sie", "CENTRES_SIE"),
			// Promotion d'un CP (classe passerelle) : change le statut du centre (cp.EST_PROMU).
			new Rule("/api/effectif-promu-cp", "CENTRES_CP_PROMUS"),
			new Rule("/api/admin/personnel", "PERSONNEL"),
			new Rule("/api/personnel", "PERSONNEL"),
			new Rule("/api/promoteur", "PROMOTEUR"),
			// Référentiel géographique : les centres et les périmètres des utilisateurs en dépendent.
			new Rule("/api/region", "PARAMETRAGE_GEOGRAPHIE"),
			new Rule("/api/departement", "PARAMETRAGE_GEOGRAPHIE"),
			new Rule("/api/drena", "PARAMETRAGE_GEOGRAPHIE"),
			new Rule("/api/drena-departement", "PARAMETRAGE_GEOGRAPHIE"),
			new Rule("/api/iep", "PARAMETRAGE_GEOGRAPHIE"),
			new Rule("/api/sous-prefecture", "PARAMETRAGE_GEOGRAPHIE"),
			new Rule("/api/commune", "PARAMETRAGE_GEOGRAPHIE"),
			new Rule("/api/localite-d-implantation", "PARAMETRAGE_GEOGRAPHIE"));

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {
		String required = requiredPermission(request.getMethod(), pathWithinApp(request));
		if (required == null) {
			filterChain.doFilter(request, response);
			return;
		}
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		AuthUser user = auth != null && auth.getPrincipal() instanceof AuthUser au ? au : null;
		if (user == null) {
			// Non authentifié : la chaîne Spring Security renverra 401.
			filterChain.doFilter(request, response);
			return;
		}
		int sep = required.indexOf(':');
		if (user.hasPermission(required.substring(0, sep), required.substring(sep + 1))) {
			filterChain.doFilter(request, response);
			return;
		}
		response.setStatus(HttpServletResponse.SC_FORBIDDEN);
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.getWriter().write("{\"message\":\"Accès refusé : permission " + required + " requise.\"}");
	}

	/**
	 * Permission exigée ({@code FONCTIONNALITE:ACTION}) pour une requête, ou {@code null} si la requête n'est pas une
	 * écriture couverte.
	 */
	static String requiredPermission(String method, String path) {
		if (method == null || path == null) {
			return null;
		}
		String action = switch (method.toUpperCase()) {
			case "POST" -> "CREER";
			case "PUT", "PATCH", "DELETE" -> "MODIFIER";
			default -> null;
		};
		if (action == null) {
			return null;
		}
		for (Rule rule : RULES) {
			String rest = remainderAfterPrefix(path, rule.apiPrefix());
			if (rest == null) {
				continue;
			}
			if ("CREER".equals(action) && (rest.equals("/search") || rest.startsWith("/search/"))) {
				return null; // recherche paginée = lecture
			}
			return rule.feature() + ":" + action;
		}
		return null;
	}

	/** Partie du chemin après le préfixe ("" ou "/…"), ou {@code null} si le préfixe ne correspond pas exactement. */
	private static String remainderAfterPrefix(String path, String prefix) {
		if (!path.startsWith(prefix)) {
			return null;
		}
		String rest = path.substring(prefix.length());
		if (rest.isEmpty() || rest.equals("/") || rest.startsWith("/")) {
			return rest.equals("/") ? "" : rest;
		}
		return null; // ex. /api/cp-niveau ne relève pas de /api/cp
	}

	private static String pathWithinApp(HttpServletRequest request) {
		String path = request.getRequestURI();
		String contextPath = request.getContextPath();
		if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
			path = path.substring(contextPath.length());
		}
		return path;
	}
}
