package com.dcspa.prism.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Comparaison des noms du référentiel géographique (détection des doublons). */
class GeoReferentielRulesTest {

	@Test
	void reparerLeDoubleEncodage() {
		assertThat(GeoReferentielRules.reparerEncodage("TIASSAL├ë")).isEqualTo("TIASSALÉ");
		assertThat(GeoReferentielRules.reparerEncodage("H├öPITAL")).isEqualTo("HÔPITAL");
		assertThat(GeoReferentielRules.reparerEncodage("Tiassal├®")).isEqualTo("Tiassalé");
		assertThat(GeoReferentielRules.reparerEncodage("Bonon")).isEqualTo("Bonon");
	}

	@Test
	void cleIgnoreAccentsCasseEspacesEtEncodage() {
		String attendu = GeoReferentielRules.cle("TIASSALE");
		assertThat(GeoReferentielRules.cle("Tiassalé")).isEqualTo(attendu);
		assertThat(GeoReferentielRules.cle("  tiassal├ë ")).isEqualTo(attendu);
		assertThat(GeoReferentielRules.cle("Tias-salé")).isEqualTo(attendu);
		assertThat(GeoReferentielRules.cle("Biétry")).isEqualTo(GeoReferentielRules.cle("BIETRY"));
		assertThat(GeoReferentielRules.cle("Bonon")).isNotEqualTo(attendu);
	}
}
