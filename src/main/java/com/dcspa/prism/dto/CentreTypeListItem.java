package com.dcspa.prism.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class CentreTypeListItem {
    private Integer idCentre;
    private String codeCentre;
    private String codeType;
    private String libelle;

    // Champs "centre" utiles pour l'affichage (stockés dans les tables typées)
    private Integer idLocalite;
    private Integer idIep;
    private Integer idNaturecentre;
    private Integer idPeriodicite;
    private Integer idAutoriteAutorisation;
    private Boolean autorisation;
    private Boolean estElectrifie;

    /**
     * Getter explicite : Lombok {@code getADeLeau()} sérialisait aussi {@code ADeLeau}
     * en plus de {@code aDeLeau}, ce qui casse les parsers JSON stricts.
     */
    @Getter(AccessLevel.NONE)
    private Boolean aDeLeau;

    @JsonProperty("aDeLeau")
    @JsonAlias({"adeLeau", "ADeLeau"})
    public Boolean getADeLeau() {
        return aDeLeau;
    }

    private Integer nombreVisite;
    private Integer totalApprenants;
    private Integer totalHommes;
    private Integer totalFemmes;
    private String latitudeGps;
    private String longitudeGps;
    private Boolean gpsValide;
    private String structurePartenaire;
    private String nomPartenaire;
    private String localisationCentre;
    private String nomMilieuImplentation;
    private String encadreurNonMena;
    private Boolean encadrerParMena;

    /** FK promoteur (liste / filtres UI). */
    private Integer idPromoteur;

    /** Actif pour les statistiques ({@code false} = inactif). */
    private Boolean actif;

    /** Login du conseiller qui a enregistré le centre ({@code centre.enregistrePar}). */
    private String enregistrePar;

    /**
     * Nom affiché du conseiller (prénoms + nom), ou le login si l’utilisateur n’est pas résolu.
     */
    @lombok.Setter
    private String conseillerNom;

    /** Nom affiché du coordonnateur de l’IEP du centre. */
    @lombok.Setter
    private String coordonnateurNom;

    /**
     * Libellés d'affichage des références (renseignés en lot par {@code CentreConseillerLabelService}) : la liste
     * n'a plus besoin de télécharger localités, IEP, natures et promoteurs pour les traduire. Champ final initialisé :
     * hors du constructeur positionnel (mappeur et requête JPQL inchangés).
     */
    @Getter(AccessLevel.NONE)
    private final Libelles libelles = new Libelles();

    public String getLibelleLocalite() { return libelles.localite; }
    public String getLibelleIep() { return libelles.iep; }
    public String getLibelleNature() { return libelles.nature; }
    public String getLibellePromoteur() { return libelles.promoteur; }
    public void setLibelleLocalite(String v) { libelles.localite = v; }
    public void setLibelleIep(String v) { libelles.iep = v; }
    public void setLibelleNature(String v) { libelles.nature = v; }
    public void setLibellePromoteur(String v) { libelles.promoteur = v; }

    private static final class Libelles {
        private String localite;
        private String iep;
        private String nature;
        private String promoteur;
    }
}

