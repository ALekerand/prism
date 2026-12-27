package com.dcspa.prism.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.dcspa.prism.security.AuthUser;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Portefeuille conseiller : ses centres + les centres non attribués de son IEP. */
class ConseillerPortefeuilleRulesTest {

	private static AuthUser conseiller(String login, Integer iep) {
		return new AuthUser(1, login, "x", true, List.of(), List.of("CONSEILLER"), null, null, iep, null, null, null, null);
	}

	@Test
	void sesCentresEtLesNonAttribuesDeSonIep() {
		AuthUser c1 = conseiller("commission_1_conseiller_1", 1);
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(c1, 1, "commission_1_conseiller_1")).isTrue();
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(c1, 1, "COMMISSION_1_CONSEILLER_1 ")).isTrue();
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(c1, 1, null)).isTrue();
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(c1, 1, "  ")).isTrue();
	}

	@Test
	void pasLesCentresDunCollegueNiDuneAutreIep() {
		AuthUser c1 = conseiller("commission_1_conseiller_1", 1);
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(c1, 1, "commission_1_conseiller_2")).isFalse();
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(c1, 2, null)).isFalse();
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(c1, 2, "commission_1_conseiller_1")).isFalse();
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(c1, null, null)).isFalse();
	}

	@Test
	void conseillerSansIepNaRien() {
		AuthUser sansIep = conseiller("x", null);
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(sansIep, 1, null)).isFalse();
		assertThat(ConseillerPortefeuilleRules.inPortefeuille(sansIep, 1, "x")).isFalse();
	}

	@Test
	void visibiliteSaisiesSelonLauteurDuCentre() {
		AuthUser c2 = conseiller("commission_1_conseiller_2", 1);
		// Saisie validée de l'ancien titulaire sur un centre transféré à c2 : visible (historique).
		assertThat(SaisieWorkflowVisibilityRules.rowVisibleInCommissionList(
				c2, "VALIDEE_SUPERVISEUR", "commission_1_conseiller_1", "commission_1_conseiller_1", 1, null,
				"commission_1_conseiller_2")).isTrue();
		// Saisie sur un centre resté au conseiller 1 : invisible pour c2.
		assertThat(SaisieWorkflowVisibilityRules.rowVisibleInCommissionList(
				c2, "SOUMIS", "commission_1_conseiller_1", "commission_1_conseiller_1", 1, null,
				"commission_1_conseiller_1")).isFalse();
		// Sa propre saisie reste visible quel que soit le centre.
		assertThat(SaisieWorkflowVisibilityRules.rowVisibleInCommissionList(
				c2, "SOUMIS", "commission_1_conseiller_2", "commission_1_conseiller_2", 1, null,
				"commission_1_conseiller_1")).isTrue();
	}
}
