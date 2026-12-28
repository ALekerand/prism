package com.dcspa.prism.security;

import com.dcspa.prism.entity.Alpha;
import com.dcspa.prism.entity.Cec;
import com.dcspa.prism.entity.Centre;
import com.dcspa.prism.entity.Cp;
import com.dcspa.prism.entity.Sie;
import com.dcspa.prism.service.CentreAccessGuard;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/**
 * Périmètre des écritures d'effectifs ({@code Effectif*Controller}) : le centre visé doit être dans la zone de
 * l'utilisateur (même règle que la liste des centres, {@link CentreAccessGuard}).
 * <ul>
 *   <li>création / modification : centre du corps de requête ({@code idCentre}, entier ou objet {@code {id}}) ;</li>
 *   <li>modification / suppression : centre de la fiche existante.</li>
 * </ul>
 * Hors périmètre → 403. Les effectifs sans centre dans le modèle (SIE, promu SIE, handicap CEC) ne relèvent que
 * des droits du menu ({@link MenuFeatureWriteGuardFilter}).
 */
@ControllerAdvice
@RequiredArgsConstructor
public class EffectifCentreScopeGuard extends RequestBodyAdviceAdapter implements HandlerInterceptor {

	private final CentreAccessGuard centreAccessGuard;
	private final EntityManager entityManager;
	private final Map<Class<?>, Class<?>> entityByController = new ConcurrentHashMap<>();

	static boolean isEffectifController(Class<?> type) {
		String n = type.getSimpleName();
		return n.startsWith("Effectif") && n.endsWith("Controller");
	}

	// ---------- Corps de requête (POST / PUT)

	@Override
	public boolean supports(MethodParameter p, Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
		return isEffectifController(p.getContainingClass());
	}

	@Override
	public Object afterBodyRead(Object body, HttpInputMessage inputMessage, MethodParameter parameter, Type targetType,
			Class<? extends HttpMessageConverter<?>> converterType) {
		Integer centreId = centreIdOf(body);
		if (centreId != null) {
			centreAccessGuard.requireWritable(centreId, currentUser());
		}
		return body;
	}

	// ---------- Fiche existante (PUT / DELETE …/{id})

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		if (!(handler instanceof HandlerMethod hm) || !isEffectifController(hm.getBeanType())) {
			return true;
		}
		String verb = request.getMethod();
		if (!"PUT".equalsIgnoreCase(verb) && !"DELETE".equalsIgnoreCase(verb) && !"PATCH".equalsIgnoreCase(verb)) {
			return true;
		}
		Object vars = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
		Object rawId = vars instanceof Map<?, ?> m ? m.get("id") : null;
		Integer id = parse(rawId);
		Class<?> entity = entityOf(hm.getBeanType());
		if (id == null || entity == null) {
			return true;
		}
		Object existing = entityManager.find(entity, id);
		Integer centreId = centreIdOf(existing);
		if (centreId != null) {
			centreAccessGuard.requireWritable(centreId, currentUser());
		}
		return true;
	}

	// ---------- Outils

	/** Identifiant du centre d'un corps / d'une entité via {@code getIdCentre()} (Integer, Centre ou centre typé). */
	static Integer centreIdOf(Object o) {
		if (o == null) {
			return null;
		}
		Object c;
		try {
			Method g = o.getClass().getMethod("getIdCentre");
			c = g.invoke(o);
		} catch (NoSuchMethodException e) {
			return null;
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
		if (c instanceof Integer i) {
			return i;
		}
		if (c instanceof Centre x) {
			return x.getId();
		}
		if (c instanceof Alpha x) {
			return x.getId();
		}
		if (c instanceof Cec x) {
			return x.getId();
		}
		if (c instanceof Cp x) {
			return x.getId();
		}
		if (c instanceof Sie x) {
			return x.getId();
		}
		return null;
	}

	/** Entité JPA gérée par un contrôleur d'effectif : type du {@code @RequestBody} de sa création. */
	private Class<?> entityOf(Class<?> controller) {
		Class<?> e = entityByController.computeIfAbsent(controller, EffectifCentreScopeGuard::resolveEntity);
		return e == Void.class ? null : e;
	}

	static Class<?> resolveEntity(Class<?> controller) {
		{
			Class<?> c = controller;
			for (Method m : c.getDeclaredMethods()) {
				if (!m.isAnnotationPresent(PostMapping.class)) {
					continue;
				}
				for (var param : m.getParameters()) {
					if (!param.isAnnotationPresent(RequestBody.class)) {
						continue;
					}
					Class<?> t = param.getType();
					if (t.isAnnotationPresent(Entity.class)) {
						return t;
					}
					try {
						Class<?> e = Class.forName("com.dcspa.prism.entity." + t.getSimpleName().replaceAll("Request$", ""));
						return e.isAnnotationPresent(Entity.class) ? e : Void.class;
					} catch (ClassNotFoundException ex) {
						return Void.class;
					}
				}
			}
			return Void.class;
		}
	}

	private static Integer parse(Object raw) {
		try {
			return raw == null ? null : Integer.valueOf(raw.toString());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static AuthUser currentUser() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		return auth != null && auth.getPrincipal() instanceof AuthUser u ? u : null;
	}
}
