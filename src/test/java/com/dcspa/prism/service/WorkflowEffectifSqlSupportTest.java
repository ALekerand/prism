package com.dcspa.prism.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WorkflowEffectifSqlSupportTest {

	@Test
	void reverseFormelSieUsesLegacyPkAndOptionalSieCentre() {
		// V20 : colonne ID_CENTRE nullable ; LEFT JOIN pour garder visibles les saisies sans centre.
		var meta = WorkflowEffectifSqlSupport.meta("/api/effectif-reverse-formel-sie");
		assertThat(meta).isNotNull();
		assertThat(meta.pkColumn()).isEqualTo("id_effectif_debut23");
		assertThat(meta.centreLink()).isEqualTo(WorkflowEffectifSqlSupport.CentreLink.SIE_OPTIONAL);
		String sql = WorkflowEffectifSqlSupport.scopeSql(meta);
		assertThat(sql).contains("id_effectif_debut23");
		assertThat(sql).doesNotContain("id_effectif_reverse_formel_sie");
		assertThat(sql).contains("LEFT JOIN sie c ON e.id_centre");
		assertThat(sql).doesNotContain("INNER JOIN");
	}

	@Test
	void effectifSieUsesDebut20Pk() {
		var meta = WorkflowEffectifSqlSupport.meta("/api/effectif-sie");
		assertThat(meta).isNotNull();
		assertThat(meta.pkColumn()).isEqualTo("id_effectif_debut20");
	}
}