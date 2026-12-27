package com.dcspa.prism.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Journal d'un transfert (ou d'une attribution) de portefeuille conseiller. */
@Getter
@Setter
@Entity
@Table(name = "portefeuille_transfert")
public class PortefeuilleTransfert {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "ID_PORTEFEUILLE_TRANSFERT", nullable = false)
	private Integer id;

	@Column(name = "DATE_TRANSFERT", nullable = false)
	private Instant dateTransfert;

	@Column(name = "EFFECTUE_PAR", nullable = false, length = 100)
	private String effectuePar;

	@Column(name = "ID_IEP", nullable = false)
	private Integer idIep;

	/** {@code null} : centres non attribués. */
	@Column(name = "SOURCE", length = 100)
	private String source;

	@Column(name = "CIBLE", nullable = false, length = 100)
	private String cible;

	@Column(name = "NB_CENTRES", nullable = false)
	private Integer nbCentres;

	@Column(name = "NB_SAISIES", nullable = false)
	private Integer nbSaisies;

	@Column(name = "SOURCE_DESACTIVEE", nullable = false)
	private Boolean sourceDesactivee;

	@Column(name = "COMMENTAIRE", length = 500)
	private String commentaire;
}
