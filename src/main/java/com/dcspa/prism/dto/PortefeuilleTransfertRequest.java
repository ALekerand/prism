package com.dcspa.prism.dto;

import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** Aperçu / exécution d'un transfert de portefeuille conseiller. */
@Getter
@Setter
public class PortefeuilleTransfertRequest {
	private Integer idIep;
	/** Login de l'ancien titulaire ; vide = centres non attribués. */
	private String source;
	/** Login du conseiller qui reçoit les centres. */
	private String cible;
	/** Centres à transférer ; vide = tout le portefeuille source de l'IEP. */
	private List<Integer> centreIds;
	/** Désactive le compte source après transfert complet. */
	private Boolean desactiverSource;
	private String commentaire;
}
