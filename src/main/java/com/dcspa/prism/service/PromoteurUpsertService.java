package com.dcspa.prism.service;

import com.dcspa.prism.dto.PromoteurUpsertRequest;
import com.dcspa.prism.entity.OrganisationFaitiere;
import com.dcspa.prism.entity.Personnephysique;
import com.dcspa.prism.entity.Personnemorale;
import com.dcspa.prism.entity.Promoteur;
import com.dcspa.prism.entity.TypePersonneMorale;
import com.dcspa.prism.entity.TypePromoteur;
import com.dcspa.prism.repository.OrganisationFaitiereRepository;
import com.dcspa.prism.repository.PersonnephysiqueRepository;
import com.dcspa.prism.repository.PersonnemoraleRepository;
import com.dcspa.prism.repository.PromoteurRepository;
import com.dcspa.prism.repository.TypePersonneMoraleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PromoteurUpsertService {

    private final PromoteurRepository promoteurRepository;
    private final PersonnephysiqueRepository personnephysiqueRepository;
    private final PersonnemoraleRepository personnemoraleRepository;
    private final TypePersonneMoraleRepository typePersonneMoraleRepository;
    private final OrganisationFaitiereRepository organisationFaitiereRepository;

    @Transactional
    public Promoteur resolveOrCreate(PromoteurUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("promoteur est obligatoire");
        }
        if (request.getId() != null) {
            return promoteurRepository.findById(request.getId())
                    .orElseThrow(() -> new IllegalArgumentException("Promoteur introuvable: " + request.getId()));
        }
        if (request.getTypePromoteur() == null) {
            throw new IllegalArgumentException("typePromoteur est obligatoire");
        }

        Promoteur promoteur = new Promoteur();
        // Le code est généré côté backend (AutoCodeEntityListener).
        promoteur.setCodePromoteur(null);
        // Libellé facultatif à la saisie : à défaut, il est déduit de la personne (« Prénom NOM » ou dénomination)
        // pour que listes et sélecteurs affichent un nom plutôt que le code technique.
        promoteur.setLibellePromoteur(libelleOrDerived(request));
        promoteur.setTypePromoteur(request.getTypePromoteur());
        promoteur = promoteurRepository.save(promoteur);

        if (request.getTypePromoteur() == TypePromoteur.PHYSIQUE) {
            createPhysique(promoteur, request);
        } else {
            createMorale(promoteur, request);
        }
        return promoteur;
    }

    private void createPhysique(Promoteur promoteur, PromoteurUpsertRequest request) {
        PromoteurUpsertRequest.PersonnePhysiquePayload payload = request.getPersonnePhysique();
        if (payload == null) {
            throw new IllegalArgumentException("personnePhysique est obligatoire si typePromoteur = PHYSIQUE");
        }
        Personnephysique physique = new Personnephysique();
        physique.setPromoteur(promoteur);
        physique.setCodePromoteur(promoteur.getCodePromoteur());
        physique.setLibellePromoteur(promoteur.getLibellePromoteur());
        String libellePhysique = trim(payload.getLibellePersonnePhysique());
        physique.setLibellePersonnePhysique(libellePhysique != null ? libellePhysique : fullName(payload.getPrenom(), payload.getNom()));
        physique.setNom(trim(payload.getNom()));
        physique.setPrenom(trim(payload.getPrenom()));
        physique.setContact(trim(payload.getContact()));
        physique.setFonction(trim(payload.getFonction()));
        physique.setSexe(trim(payload.getSexe()));
        physique.setDateNaissance(payload.getDateNaissance());
        physique.setAnciennete(trim(payload.getAnciennete()));
        physique.setBoitePostale(trim(payload.getBoitePostale()));
        physique.setNiveauEtudes(trim(payload.getNiveauEtudes()));
        physique.setCivilite(trim(payload.getCivilite()));
        physique.setMail(trim(payload.getMail()));
        physique.setIdOrganisationFaitiere(resolveOrganisationFaitiere(payload.getIdOrganisationFaitiere()));
        personnephysiqueRepository.save(physique);
    }

    private void createMorale(Promoteur promoteur, PromoteurUpsertRequest request) {
        PromoteurUpsertRequest.PersonneMoralePayload payload = request.getPersonneMorale();
        if (payload == null) {
            throw new IllegalArgumentException("personneMorale est obligatoire si typePromoteur = MORALE");
        }
        if (payload.getIdTypePersonneMorale() == null) {
            throw new IllegalArgumentException("idTypePersonneMorale est obligatoire si typePromoteur = MORALE");
        }
        TypePersonneMorale type = typePersonneMoraleRepository.findById(payload.getIdTypePersonneMorale())
                .orElseThrow(() -> new IllegalArgumentException("Type personne morale introuvable: " + payload.getIdTypePersonneMorale()));

        Personnemorale morale = new Personnemorale();
        morale.setPromoteur(promoteur);
        morale.setCodePromoteur(promoteur.getCodePromoteur());
        morale.setLibellePromoteur(promoteur.getLibellePromoteur());
        morale.setDenomination(payload.getDenomination());
        morale.setNomProgramme(payload.getNomProgramme());
        morale.setNomRepresentantLegalStructure(payload.getNomRepresentant());
        morale.setContact(payload.getContact());
        morale.setBoitePostale(payload.getBoitePostale());
        morale.setMail(payload.getMail());
        morale.setTypePersonneMorale(type);
        personnemoraleRepository.save(morale);
    }

    /** Longueur de LIBELLE_PROMOTEUR / LIBELLE_PERSONNE_PHYSIQUE. */
    private static final int LIBELLE_MAX = 100;

    static String libelleOrDerived(PromoteurUpsertRequest request) {
        String value = rawLibelleOrDerived(request);
        return value != null && value.length() > LIBELLE_MAX ? value.substring(0, LIBELLE_MAX) : value;
    }

    private static String rawLibelleOrDerived(PromoteurUpsertRequest request) {
        String given = normalizeStatic(request.getLibellePromoteur());
        if (given != null) {
            return given;
        }
        if (request.getTypePromoteur() == TypePromoteur.PHYSIQUE && request.getPersonnePhysique() != null) {
            PromoteurUpsertRequest.PersonnePhysiquePayload p = request.getPersonnePhysique();
            String libelle = normalizeStatic(p.getLibellePersonnePhysique());
            return libelle != null ? libelle : fullName(p.getPrenom(), p.getNom());
        }
        if (request.getTypePromoteur() == TypePromoteur.MORALE && request.getPersonneMorale() != null) {
            return normalizeStatic(request.getPersonneMorale().getDenomination());
        }
        return null;
    }

    static String fullName(String prenom, String nom) {
        String p = normalizeStatic(prenom);
        String n = normalizeStatic(nom);
        if (p == null && n == null) {
            return null;
        }
        String full = p == null ? n : n == null ? p : p + " " + n;
        return full.length() > LIBELLE_MAX ? full.substring(0, LIBELLE_MAX) : full;
    }

    private static String normalizeStatic(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String trim(String value) {
        return normalize(value);
    }

    private OrganisationFaitiere resolveOrganisationFaitiere(Integer id) {
        if (id == null) {
            return null;
        }
        return organisationFaitiereRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Organisation faîtière introuvable: " + id));
    }
}
