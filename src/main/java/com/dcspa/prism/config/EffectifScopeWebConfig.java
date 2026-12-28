package com.dcspa.prism.config;

import com.dcspa.prism.security.EffectifCentreScopeGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Contrôle de périmètre (centre de la fiche existante) sur la modification / suppression des effectifs. */
@Configuration
@RequiredArgsConstructor
public class EffectifScopeWebConfig implements WebMvcConfigurer {

	private final EffectifCentreScopeGuard effectifCentreScopeGuard;

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(effectifCentreScopeGuard).addPathPatterns("/api/effectif-*", "/api/effectif-*/**");
	}
}
