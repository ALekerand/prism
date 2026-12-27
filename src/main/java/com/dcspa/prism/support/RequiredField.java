package com.dcspa.prism.support;

/**
 * Contrôle des champs obligatoires d'une requête : une valeur absente est une erreur de saisie (HTTP 400 via
 * {@code IllegalArgumentException}), pas une erreur serveur comme le serait {@code Objects.requireNonNull}.
 */
public final class RequiredField {

	private RequiredField() {
	}

	public static <T> T require(T value, String message) {
		if (value == null) {
			throw new IllegalArgumentException(message);
		}
		return value;
	}
}
