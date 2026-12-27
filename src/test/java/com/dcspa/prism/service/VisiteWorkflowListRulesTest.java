package com.dcspa.prism.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.dcspa.prism.entity.Alpha;
import com.dcspa.prism.entity.Centre;
import com.dcspa.prism.entity.Visite;
import com.dcspa.prism.security.AuthUser;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VisiteWorkflowListRulesTest {

	private static AuthUser user(String username, String role, Integer idIep) {
		return new AuthUser(
				1,
				username,
				"x",
				true,
				List.of(),
				List.of(role),
				null,
				null,
				idIep,
				null,
				null,
				null,
				null);
	}

	private static Visite visiteAvecIep(int id, int idIep) {
		return visiteAvecIep(id, idIep, null);
	}

	private static Visite visiteAvecIep(int id, int idIep, String enregistrePar) {
		Alpha alpha = new Alpha();
		alpha.setIdIep(idIep);
		if (enregistrePar != null) {
			Centre centre = new Centre();
			centre.setEnregistrePar(enregistrePar);
			alpha.setCentre(centre);
		}
		Visite v = new Visite();
		v.setId(id);
		v.setIdAlpha(alpha);
		return v;
	}

	private static Map<String, Object> workflowSoumisPar(String proprietaire, String soumisPar) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("workflowStatut", "SOUMIS");
		m.put("workflowProprietaire", proprietaire);
		m.put("workflowSoumisPar", soumisPar);
		return m;
	}

	@Test
	void conseiller2NeVoitPasLaSoumissionDuConseiller1() {
		Visite v = visiteAvecIep(1, 10);
		AuthUser c2 = user("commission_1_conseiller_2", "CONSEILLER", null);
		Map<String, Object> wf = workflowSoumisPar("commission_1_conseiller_1", "commission_1_conseiller_1");
		assertThat(VisiteWorkflowListRules.isRowVisible(v, wf, c2)).isFalse();
	}

	@Test
	void conseillerVoitSaPropreSoumission() {
		Visite v = visiteAvecIep(2, 10);
		AuthUser c1 = user("commission_1_conseiller_1", "CONSEILLER", null);
		Map<String, Object> wf = workflowSoumisPar("commission_1_conseiller_1", "commission_1_conseiller_1");
		assertThat(VisiteWorkflowListRules.isRowVisible(v, wf, c1)).isTrue();
	}

	@Test
	void conseiller2NeVoitPasLesVisitesDuPortefeuilleDuConseiller1() {
		Visite v = visiteAvecIep(1, 10, "commission_1_conseiller_1");
		AuthUser c2 = user("commission_1_conseiller_2", "CONSEILLER", 10);
		assertThat(VisiteWorkflowListRules.isRowVisible(v, Map.of(), c2)).isFalse();
		Map<String, Object> wf = workflowSoumisPar("commission_1_conseiller_1", "commission_1_conseiller_1");
		assertThat(VisiteWorkflowListRules.isRowVisible(v, wf, c2)).isFalse();
	}

	@Test
	void conseillerVoitLesVisitesDunCentreNonAttribueDeSonIep() {
		Visite v = visiteAvecIep(7, 10);
		AuthUser c2 = user("commission_1_conseiller_2", "CONSEILLER", 10);
		Map<String, Object> wf = workflowSoumisPar("ancien", "ancien");
		assertThat(VisiteWorkflowListRules.isRowVisible(v, wf, c2)).isTrue();
	}

	@Test
	void remplacantVoitLhistoriqueDuCentreTransfere() {
		// Centre transféré à c2 : les visites soumises par l'ancien titulaire restent visibles pour c2.
		Visite v = visiteAvecIep(8, 10, "commission_1_conseiller_2");
		AuthUser c2 = user("commission_1_conseiller_2", "CONSEILLER", 10);
		Map<String, Object> wf = workflowSoumisPar("commission_1_conseiller_1", "commission_1_conseiller_1");
		wf.put("workflowStatut", "VALIDEE_SUPERVISEUR");
		assertThat(VisiteWorkflowListRules.isRowVisible(v, wf, c2)).isTrue();
	}

	@Test
	void conseillerAutreIepNeVoitPasLaVisite() {
		Visite v = visiteAvecIep(1, 10, "commission_1_conseiller_1");
		AuthUser autre = user("commission_2_conseiller_1", "CONSEILLER", 20);
		Map<String, Object> wf = workflowSoumisPar("commission_1_conseiller_1", "commission_1_conseiller_1");
		assertThat(VisiteWorkflowListRules.isRowVisible(v, wf, autre)).isFalse();
		assertThat(VisiteWorkflowListRules.isRowVisible(v, Map.of(), autre)).isFalse();
	}

	@Test
	void conseillerVoitBrouillonSansProprietaireSurSonCentre() {
		Visite v = visiteAvecIep(5, 10, "commission_1_conseiller_2");
		AuthUser c2 = user("commission_1_conseiller_2", "CONSEILLER", 10);
		assertThat(VisiteWorkflowListRules.isRowVisible(v, Map.of(), c2)).isTrue();
	}

	@Test
	void coordinateurVoitSoumissionMemeIep() {
		Visite v = visiteAvecIep(3, 10);
		AuthUser coord = user("coord", "COORDONNATEUR", 10);
		Map<String, Object> wf = workflowSoumisPar("alice", "alice");
		assertThat(VisiteWorkflowListRules.isRowVisible(v, wf, coord)).isTrue();
	}

	@Test
	void coordinateurNeVoitPasAutreIep() {
		Visite v = visiteAvecIep(4, 99);
		AuthUser coord = user("coord", "COORDONNATEUR", 10);
		Map<String, Object> wf = workflowSoumisPar("alice", "alice");
		assertThat(VisiteWorkflowListRules.isRowVisible(v, wf, coord)).isFalse();
	}
}
