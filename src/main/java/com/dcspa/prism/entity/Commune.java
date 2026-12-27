package com.dcspa.prism.entity;

import com.dcspa.prism.codegen.AutoCode;
import com.dcspa.prism.codegen.AutoCodeEntityListener;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@AutoCode(field = "codeCommune", prefix = "CMN")
@EntityListeners(AutoCodeEntityListener.class)
@Table(name = "commune")
public class Commune {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ID_COMMUNE", nullable = false)
    private Integer id;

    @Size(max = 10)
    @Column(name = "CODE_COMMUNE", length = 10)
    private String codeCommune;

    @Size(max = 30)
    @Column(name = "NOM_COMMUNE", length = 30)
    private String nomCommune;

    /**
     * Sous-préfecture de rattachement (comme la localité). Colonne nullable en base pour les communes
     * historiques non rapprochées ; obligatoire à la création et à la modification (GeoReferentielRules).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ID_SOUS_PREFECTURE")
    private SousPrefecture idSousPrefecture;


}