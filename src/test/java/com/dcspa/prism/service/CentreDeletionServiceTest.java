package com.dcspa.prism.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CentreDeletionServiceTest {

	@Test
	void libellesLisiblesDesDonneesBloquantes() {
		assertThat(CentreDeletionService.humanLabel("personnel")).isEqualTo("personnel");
		assertThat(CentreDeletionService.humanLabel("effectif_cepe_cec")).isEqualTo("effectifs");
		assertThat(CentreDeletionService.humanLabel("suivi_iepp")).isEqualTo("visites et suivis");
		assertThat(CentreDeletionService.humanLabel("infrastructure_centre")).isEqualTo("données d'activité");
	}

	@Test
	void messageDeRefusListeLesDonneesEtProposeLaDesactivation() {
		Map<String, Long> blockers = new LinkedHashMap<>();
		blockers.put("personnel", 2L);
		blockers.put("effectifs", 5L);
		assertThat(CentreDeletionService.blockingMessage(blockers))
				.isEqualTo("Suppression impossible : des données sont encore rattachées à ce centre (personnel : 2, "
						+ "effectifs : 5). Supprimez-les d'abord ou désactivez le centre.");
	}
}
