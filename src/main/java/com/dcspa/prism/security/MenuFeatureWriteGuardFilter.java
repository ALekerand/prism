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
 * Applique côté API les droits du catalogue menu (matrice Rôle permission) sur TOUTES les écritures :
 * <ul>
 *   <li>{@code POST} (création) exige {@code <FONCTIONNALITE>:CREER} ;</li>
 *   <li>{@code PUT}, {@code PATCH}, {@code DELETE} (modification, activation, suppression) exigent
 *       {@code <FONCTIONNALITE>:MODIFIER}.</li>
 * </ul>
 * Trois cas :
 * <ol>
 *   <li>préfixe listé dans {@link #RULES} : la permission de la fonctionnalité du menu est exigée ;</li>
 *   <li>préfixe listé dans {@link #SELF_GUARDED} : le contrôleur / service vérifie lui-même droits et périmètre ;</li>
 *   <li>toute autre écriture sous {@code /api/} est <b>refusée par défaut</b> (seuls les rôles d'administration
 *       technique passent) : un nouvel endpoint d'écriture doit être déclaré ici, sinon il est fermé.</li>
 * </ol>
 * Les lectures ({@code GET}, {@code POST …/search}) restent régies par le périmètre du rôle dans les services, car
 * les listes alimentent aussi les formulaires. Les rôles d'administration passent toujours
 * ({@link AuthUser#hasPermission}).
 */
public class MenuFeatureWriteGuardFilter extends OncePerRequestFilter {

	/** Préfixe d'API → code fonctionnalité menu. */
	record Rule(String apiPrefix, String feature) {}

	/** Fonctionnalité qu'aucun rôle métier ne possède : écritures non déclarées réservées à l'administration. */
	static final String DEFAULT_DENY_FEATURE = "ADMINISTRATION_TECHNIQUE";

	private static List<Rule> rules(String feature, String... prefixes) {
		return java.util.Arrays.stream(prefixes).map(p -> new Rule(p, feature)).toList();
	}

	static final List<Rule> RULES = java.util.stream.Stream.of(
			List.of(
					new Rule("/api/alpha", "CENTRES_ALPHA"),
					new Rule("/api/cec", "CENTRES_CEC"),
					new Rule("/api/cp", "CENTRES_CP"),
					new Rule("/api/sie", "CENTRES_SIE"),
					// Promotion d'un CP (classe passerelle) : change le statut du centre (cp.EST_PROMU).
					new Rule("/api/effectif-promu-cp", "CENTRES_CP_PROMUS"),
					new Rule("/api/admin/personnel", "PERSONNEL"),
					new Rule("/api/personnel", "PERSONNEL"),
					new Rule("/api/diplome-personnel", "PERSONNEL"),
					new Rule("/api/promoteur", "PROMOTEUR")),
			// Administration : rôles, catalogue des droits et matrice rôle × fonctionnalité × permission.
			rules("ADMIN_ACTEURS", "/api/app-role"),
			rules("ADMIN_ROLE_PERMISSIONS", "/api/role-fonctionnalite-permission", "/api/permission", "/api/fonctionnalite"),
			// Effectifs apprenants (menu Apprenant) — le périmètre du centre est contrôlé par EffectifCentreScopeGuard.
			rules("APPRENANT_EFFECTIF", "/api/effectif-alpha", "/api/effectif-cec", "/api/effectif-cp", "/api/effectif-sie",
					"/api/apprenants"),
			rules("APPRENANT_ABANDON", "/api/effectif-abandon-alpha", "/api/effectif-abandon-cec", "/api/effectif-abandon-cp",
					"/api/effectif-abondan-sie"),
			rules("APPRENANT_PASSAGE", "/api/effectif-passage-alpha"),
			rules("APPRENANT_HANDICAP", "/api/effectif-situation-handicap-alpha", "/api/effectif-situation-handicap-cec",
					"/api/effectif-situation-handicap-cp", "/api/effectif-situation-handicap-sie"),
			rules("APPRENANT_ADMIS_CEPE", "/api/effectif-cepe-cec", "/api/effectif-cepe-cp"),
			rules("APPRENANT_INTEGRES_FORMEL_CP", "/api/effectif-integration-formel-cp"),
			rules("APPRENANT_ADMIS_TEST_INTEGRATION_CP", "/api/effectif-admis-integration-cp"),
			rules("APPRENANT_REVERSE_FORMEL_SIE", "/api/effectif-reverse-formel-sie"),
			rules("APPRENANT_PROMUS", "/api/effectif-promu-cec", "/api/effectif-promu-sie"),
			// Paramétrage (groupes du menu, cf. referentiel-routes.data.ts côté front).
			rules("PARAMETRAGE_GEOGRAPHIE", "/api/region", "/api/departement", "/api/drena", "/api/drena-departement",
					"/api/iep", "/api/sous-prefecture", "/api/commune", "/api/milieu-implantation",
					"/api/localite-d-implantation"),
			rules("PARAMETRAGE_CENTRES_AUTORISATIONS", "/api/autoriteautorisation", "/api/campagnes", "/api/naturecentre",
					"/api/Periodicites"),
			rules("PARAMETRAGE_PEDAGOGIE", "/api/materielpedagogiques", "/api/modealpha", "/api/niveaualpha", "/api/niveaucp",
					"/api/niveausiecec", "/api/Regimealphabetisations", "/api/categorie-centre-alpha",
					"/api/SupportDidactiques", "/api/TypeAlphas", "/api/TypeSies", "/api/competence"),
			rules("PARAMETRAGE_ACTIVITES_CENTRE", "/api/disciplines", "/api/manuels", "/api/niveaux-controle",
					"/api/periodes-evaluation", "/api/niveaux-evaluation", "/api/themes-evaluation",
					"/api/aspects-a-ameliorer", "/api/taux-evaluation"),
			rules("PARAMETRAGE_DOCUMENTS", "/api/naturedocument", "/api/TypeDocuments"),
			rules("PARAMETRAGE_AUTRES", "/api/anneescolaire", "/api/categorieappuis", "/api/civilite", "/api/communautes",
					"/api/designation", "/api/source-financement", "/api/difficulte", "/api/diplome", "/api/niveau-personnel",
					"/api/structure-formation-certification", "/api/domaine-activite", "/api/fonctions", "/api/impact",
					"/api/infrastructure", "/api/ministeres", "/api/Partenaires", "/api/PeriodeActivites",
					"/api/ecole-tutrice", "/api/organisation-faitiere", "/api/StatutPersonnels", "/api/ong",
					"/api/particulier", "/api/personnemorale", "/api/personnephysique", "/api/ptf", "/api/societe-civile",
					"/api/type-personne-morale", "/api/programme"))
			.flatMap(List::stream)
			.toList();

	/**
	 * Écritures dont le contrôleur ou le service vérifie lui-même droits et périmètre (PermissionGuard,
	 * CentreAccessGuard, workflow de saisie…). Les déclarer ici est un engagement : ne pas y ajouter un endpoint
	 * qui ne fait pas ce contrôle.
	 */
	static final List<String> SELF_GUARDED = List.of(
			"/api/auth", "/api/app-users", "/api/portefeuilles", "/api/saisie-workflows",
			"/api/centres", "/api/documents", "/api/visite", "/api/controle", "/api/evaluation", "/api/performance",
			"/api/suivi-iepp", "/api/suivi-superviseur", "/api/appui-partenaire",
			// Liaisons du dossier centre (périmètre via CentreAccessGuard).
			"/api/LangueApprentissages", "/api/Modealphabetisations", "/api/cec-niveau", "/api/cp-niveau", "/api/sie-niveau",
			"/api/competence-centre", "/api/difficulte-alpha", "/api/domaine-activite-alpha", "/api/impact-alpha",
			"/api/infrastructure-centre", "/api/materielalpha", "/api/programme-alpha", "/api/ressource-financiere-materiel",
			"/api/support-didactique-alpha");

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
		String message = required.startsWith(DEFAULT_DENY_FEATURE + ":")
				? "Accès refusé : cette opération est réservée à l'administration."
				: "Accès refusé : permission " + required + " requise.";
		response.getWriter().write("{\"message\":\"" + message + "\"}");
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
		if (!path.startsWith("/api/")) {
			return null;
		}
		if ("CREER".equals(action) && (path.endsWith("/search") || path.contains("/search/"))) {
			return null; // recherche paginée = lecture
		}
		for (Rule rule : RULES) {
			if (remainderAfterPrefix(path, rule.apiPrefix()) != null) {
				return rule.feature() + ":" + action;
			}
		}
		for (String prefix : SELF_GUARDED) {
			if (remainderAfterPrefix(path, prefix) != null) {
				return null;
			}
		}
		return DEFAULT_DENY_FEATURE + ":" + action;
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
