package com.dcspa.prism.utils;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.server.ResponseStatusException;

/** Les erreurs client portées par Spring ne doivent plus remonter en 500. */
class GlobalExceptionHandlerStatusTest {

	private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

	@Test
	void responseStatusExceptionGardeSonStatutEtSonMessage() {
		ResponseEntity<Map<String, Object>> res = handler.handleAny(
				new ResponseStatusException(HttpStatus.NOT_FOUND, "Utilisateur introuvable."));
		assertThat(res.getStatusCode().value()).isEqualTo(404);
		assertThat(res.getBody()).containsEntry("message", "Utilisateur introuvable.");
	}

	@Test
	void parametreManquantDonne400() throws Exception {
		ResponseEntity<Map<String, Object>> res = handler.handleAny(
				new MissingServletRequestParameterException("resource", "String"));
		assertThat(res.getStatusCode().value()).isEqualTo(400);
	}

	@Test
	void exceptionInattendueResteEn500() {
		ResponseEntity<Map<String, Object>> res = handler.handleAny(new IllegalStateException("boom"));
		assertThat(res.getStatusCode().value()).isEqualTo(500);
	}
}
