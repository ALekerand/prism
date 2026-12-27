package com.dcspa.prism.dto;

/** Périmètre d’une saisie workflow : IEP / DRENA, auteur et identifiant du centre. */
public record WorkflowRecordScope(Integer idIep, Integer idDrena, String enregistrePar, Integer idCentre) {

	public WorkflowRecordScope(Integer idIep, Integer idDrena, String enregistrePar) {
		this(idIep, idDrena, enregistrePar, null);
	}
}
