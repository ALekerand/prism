package com.dcspa.prism.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.dcspa.prism.dto.PromoteurUpsertRequest;
import com.dcspa.prism.entity.TypePromoteur;
import org.junit.jupiter.api.Test;

class PromoteurUpsertServiceLibelleTest {

	@Test
	void libelleFourniEstConserve() {
		PromoteurUpsertRequest r = physique("Aya", "KOUASSI");
		r.setLibellePromoteur("  Promoteur Démo  ");
		assertThat(PromoteurUpsertService.libelleOrDerived(r)).isEqualTo("Promoteur Démo");
	}

	@Test
	void personnePhysiqueSansLibelleDonnePrenomNom() {
		assertThat(PromoteurUpsertService.libelleOrDerived(physique("Aya", "KOUASSI"))).isEqualTo("Aya KOUASSI");
		assertThat(PromoteurUpsertService.libelleOrDerived(physique(null, "KOUASSI"))).isEqualTo("KOUASSI");
	}

	@Test
	void personneMoraleSansLibelleDonneDenomination() {
		PromoteurUpsertRequest r = new PromoteurUpsertRequest();
		r.setTypePromoteur(TypePromoteur.MORALE);
		PromoteurUpsertRequest.PersonneMoralePayload m = new PromoteurUpsertRequest.PersonneMoralePayload();
		m.setDenomination(" ONG Savoir ");
		r.setPersonneMorale(m);
		assertThat(PromoteurUpsertService.libelleOrDerived(r)).isEqualTo("ONG Savoir");
	}

	@Test
	void libelleTronqueA100Caracteres() {
		assertThat(PromoteurUpsertService.libelleOrDerived(physique("P".repeat(80), "N".repeat(80)))).hasSize(100);
	}

	private static PromoteurUpsertRequest physique(String prenom, String nom) {
		PromoteurUpsertRequest r = new PromoteurUpsertRequest();
		r.setTypePromoteur(TypePromoteur.PHYSIQUE);
		PromoteurUpsertRequest.PersonnePhysiquePayload p = new PromoteurUpsertRequest.PersonnePhysiquePayload();
		p.setPrenom(prenom);
		p.setNom(nom);
		r.setPersonnePhysique(p);
		return r;
	}
}
