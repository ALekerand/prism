package com.dcspa.prism.service;

import com.dcspa.prism.codegen.AutoCodePutMerge;
import com.dcspa.prism.dto.AlphaCreateRequest;
import com.dcspa.prism.dto.AlphaFullCreateRequest;
import com.dcspa.prism.dto.AlphaListFilter;
import com.dcspa.prism.dto.CentreCreatePayload;
import com.dcspa.prism.dto.CentreSearchRequest;
import com.dcspa.prism.dto.CentreTypeListItem;
import com.dcspa.prism.dto.CentreWithPromoteurItem;
import com.dcspa.prism.dto.UpdateCentreTypeInfosRequest;
import com.dcspa.prism.dto.UpdateLibelleRequest;
import com.dcspa.prism.entity.Alpha;
import com.dcspa.prism.entity.AlphaNiveau;
import com.dcspa.prism.entity.AutoriteAutorisation;
import com.dcspa.prism.entity.Campagne;
import com.dcspa.prism.entity.CategorieCentreAlpha;
import com.dcspa.prism.entity.Centre;
import com.dcspa.prism.entity.Commune;
import com.dcspa.prism.entity.Departement;
import com.dcspa.prism.entity.Drena;
import com.dcspa.prism.entity.Iep;
import com.dcspa.prism.entity.LocaliteDImplantation;
import com.dcspa.prism.entity.MilieuImplantation;
import com.dcspa.prism.entity.Naturecentre;
import com.dcspa.prism.entity.NiveauAlpha;
import com.dcspa.prism.entity.Periodicite;
import com.dcspa.prism.entity.Personnephysique;
import com.dcspa.prism.entity.Personnemorale;
import com.dcspa.prism.entity.Promoteur;
import com.dcspa.prism.entity.Regimealphabetisation;
import com.dcspa.prism.entity.Region;
import com.dcspa.prism.entity.SousPrefecture;
import com.dcspa.prism.entity.TypeAlpha;
import com.dcspa.prism.entity.TypePromoteur;
import com.dcspa.prism.repository.AlphaNiveauRepository;
import com.dcspa.prism.repository.AlphaRepository;
import com.dcspa.prism.repository.AutoriteAutorisationRepository;
import com.dcspa.prism.repository.CampagneRepository;
import com.dcspa.prism.repository.CategorieCentreAlphaRepository;
import com.dcspa.prism.repository.CentreRepository;
import com.dcspa.prism.repository.IeppRepository;
import com.dcspa.prism.repository.LocaliteDImplantationRepository;
import com.dcspa.prism.repository.MilieuImplantationRepository;
import com.dcspa.prism.repository.NaturecentreRepository;
import com.dcspa.prism.repository.PeriodiciteRepository;
import com.dcspa.prism.repository.PersonnephysiqueRepository;
import com.dcspa.prism.repository.PersonnemoraleRepository;
import com.dcspa.prism.repository.PromoteurRepository;
import com.dcspa.prism.repository.RegimealphabetisationRepository;
import com.dcspa.prism.repository.TypeAlphaRepository;
import com.dcspa.prism.repository.spec.AlphaSpecifications;
import com.dcspa.prism.repository.spec.CentreCirconscriptionSpecifications;
import com.dcspa.prism.repository.spec.CentreListScopeSpecifications;
import com.dcspa.prism.security.AuthUser;
import com.dcspa.prism.service.pagination.PageableUtils;
import com.dcspa.prism.support.NumericSanitizer;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AlphaService {

	private final AlphaRepository alphaRepository;
	private final CentreDeletionService centreDeletionService;
	private final CentreRepository centreRepository;
	private final CentreService centreService;
	private final CampagneRepository campagneRepository;
	private final CategorieCentreAlphaRepository categorieCentreAlphaRepository;
	private final TypeAlphaRepository typeAlphaRepository;
	private final RegimealphabetisationRepository regimealphabetisationRepository;
	private final PromoteurUpsertService promoteurUpsertService;
	private final LocaliteDImplantationRepository localiteRepository;
	private final MilieuImplantationRepository milieuImplantationRepository;
	private final IeppRepository iepRepository;
	private final NaturecentreRepository naturecentreRepository;
	private final PeriodiciteRepository periodiciteRepository;
	private final AutoriteAutorisationRepository autoriteAutorisationRepository;
	private final PromoteurRepository promoteurRepository;
	private final PersonnephysiqueRepository personnephysiqueRepository;
	private final PersonnemoraleRepository personnemoraleRepository;
	private final CentreNiveauCreationService centreNiveauCreationService;
	private final AlphaNiveauRepository alphaNiveauRepository;
	private final CirconscriptionResolver circonscriptionResolver;
	private final CirconscriptionWriteGuard circonscriptionWriteGuard;
	private final CentreConseillerLabelService centreConseillerLabelService;

	// Charge toutes les entités Alpha depuis la base.
	@Transactional(readOnly = true)
	public List<Alpha> findAll() {
		return alphaRepository.findAll();
	}

	// Liste paginée pour l’API avec filtres optionnels sur chaque colonne.
	@Transactional(readOnly = true)
	public Page<CentreTypeListItem> findAllListItems(Pageable pageable, AlphaListFilter filter, AuthUser authUser) {
		Pageable p = PageableUtils.cap(pageable);
		AlphaListFilter f = filter == null ? new AlphaListFilter() : filter;
		Specification<Alpha> scope = CentreListScopeSpecifications.combine(
				CentreCirconscriptionSpecifications.forAlpha(circonscriptionResolver.resolve(authUser)),
				authUser);
		if (f.isEmpty() && scope == null) {
			return centreConseillerLabelService.enrich(alphaRepository.findAllAsListItems(p));
		}
		Specification<Alpha> combined = scope == null
				? AlphaSpecifications.fromFilter(f)
				: Specification.where(scope).and(AlphaSpecifications.fromFilter(f));
		return centreConseillerLabelService.enrich(alphaRepository.findAll(combined, p).map(CentreTypeListItemMapper::fromAlpha));
	}

	// Recherche un Alpha par clé primaire.
	@Transactional(readOnly = true)
	public Optional<Alpha> findById(Integer id) {
		return alphaRepository.findById(id);
	}

	@Transactional(readOnly = true)
	public Optional<CentreWithPromoteurItem> findDetailedById(Integer id, AuthUser authUser) {
		if (!isAlphaWithinCirconscription(id, authUser)) {
			return Optional.empty();
		}
		return alphaRepository.findDetailWithRefsById(id).map(this::toDetailedItem);
	}

	@Transactional(readOnly = true)
	public List<CentreWithPromoteurItem> searchDetailed(CentreSearchRequest request, AuthUser authUser) {
		Map<String, String> criteria = request == null ? null : request.getCriteria();
		Specification<Alpha> scope = CentreListScopeSpecifications.combine(
				CentreCirconscriptionSpecifications.forAlpha(circonscriptionResolver.resolve(authUser)),
				authUser);
		List<Alpha> source = scope == null ? alphaRepository.findAll() : alphaRepository.findAll(scope);
		return source.stream()
				.map(this::toDetailedItem)
				.filter(item -> CentreDetailedSearchSupport.matchesCriteria(item, criteria))
				.toList();
	}

	/** Zone géographique + portefeuille du conseiller (même règle que la liste). */
	private boolean isAlphaWithinCirconscription(Integer alphaId, AuthUser user) {
		Specification<Alpha> scope = CentreListScopeSpecifications.combine(
				CentreCirconscriptionSpecifications.forAlpha(circonscriptionResolver.resolve(user)), user);
		if (scope == null) {
			return true;
		}
		Specification<Alpha> idEq = (root, query, cb) -> cb.equal(root.get("id"), alphaId);
		return alphaRepository.count(Specification.where(scope).and(idEq)) > 0;
	}

	// Enregistre après validation des champs obligatoires.
	@Transactional
	public Alpha save(Alpha alpha) {
		validateRequiredFields(alpha);
		return alphaRepository.save(alpha);
	}

	// Crée un Alpha à partir d’un centre existant et des références (campagne, type, régime).
	@Transactional
	public CentreTypeListItem create(AlphaCreateRequest req, AuthUser authUser) {
		if (req == null || req.getCentreId() == null) {
			throw new IllegalArgumentException("centreId est obligatoire");
		}
		Centre centre = centreRepository.findById(req.getCentreId())
				.orElseThrow(() -> new IllegalArgumentException("Centre introuvable: " + req.getCentreId()));
		circonscriptionWriteGuard.assertCentreEntityMatchesUser(centre, authUser);

		Campagne campagne = campagneRepository.findById(com.dcspa.prism.support.RequiredField.require(req.getCampagneId(), "campagneId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Campagne introuvable: " + req.getCampagneId()));
		CategorieCentreAlpha categorie = categorieCentreAlphaRepository.findById(com.dcspa.prism.support.RequiredField.require(req.getCategorieCentreAlphaId(), "categorieCentreAlphaId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Categorie centre alpha introuvable: " + req.getCategorieCentreAlphaId()));
		TypeAlpha typeAlpha = typeAlphaRepository.findById(com.dcspa.prism.support.RequiredField.require(req.getTypeAlphaId(), "typeAlphaId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Type alpha introuvable: " + req.getTypeAlphaId()));
		Regimealphabetisation regime = regimealphabetisationRepository.findById(com.dcspa.prism.support.RequiredField.require(req.getRegimeAlphaId(), "regimeAlphaId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Regime alpha introuvable: " + req.getRegimeAlphaId()));

		Alpha alpha = new Alpha();
		alpha.setCentre(centre);
		alpha.setIdCompagne(campagne);
		alpha.setIdCategorieCentreAlpha(categorie);
		alpha.setIdTypeAlpha(typeAlpha);
		alpha.setIdRegimeAlpha(regime);
		alpha.setLibelleAlpha(req.getLibelleAlpha());
		copyCentreFieldsToAlpha(alpha, centre);
		return CentreTypeListItemMapper.fromAlpha(save(alpha));
	}

	// Chaîne promoteur → centre → Alpha puis retourne le DTO liste.
	@Transactional
	public CentreTypeListItem createFull(AlphaFullCreateRequest req, AuthUser authUser) {
		if (req == null) throw new IllegalArgumentException("Requête obligatoire");
		if (req.getCentre() == null) throw new IllegalArgumentException("centre est obligatoire");
		if (req.getPromoteur() == null) throw new IllegalArgumentException("promoteur est obligatoire");

		CentreCreatePayload c = req.getCentre();
		circonscriptionWriteGuard.prepareCentreCreatePayload(c, authUser);
		Promoteur promoteur = promoteurUpsertService.resolveOrCreate(req.getPromoteur());

		LocaliteDImplantation localite = localiteRepository.findById(com.dcspa.prism.support.RequiredField.require(c.getLocaliteId(), "localiteId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Localite introuvable: " + c.getLocaliteId()));
		Iep iep = iepRepository.findById(com.dcspa.prism.support.RequiredField.require(c.getIepId(), "iepId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("IEP introuvable: " + c.getIepId()));
		Naturecentre nature = naturecentreRepository.findById(com.dcspa.prism.support.RequiredField.require(c.getNatureCentreId(), "natureCentreId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Nature centre introuvable: " + c.getNatureCentreId()));

		Periodicite periodicite = null;
		if (c.getPeriodiciteId() != null) {
			periodicite = periodiciteRepository.findById(c.getPeriodiciteId().longValue())
					.orElseThrow(() -> new IllegalArgumentException("Periodicite introuvable: " + c.getPeriodiciteId()));
		}
		AutoriteAutorisation autorite = null;
		if (c.getAutoriteAutorisationId() != null) {
			autorite = autoriteAutorisationRepository.findById(c.getAutoriteAutorisationId())
					.orElseThrow(() -> new IllegalArgumentException("Autorite autorisation introuvable: " + c.getAutoriteAutorisationId()));
		}

		Centre centre = new Centre();
		centre.setIdLocalite(localite);
		centre.setIdIep(iep);
		centre.setIdNaturecentre(nature);
		centre.setIdPromoteur(promoteur);
		centre.setIdPeriodicite(periodicite);
		centre.setIdAutoriteAutorisation(autorite);
		centre.setCodeCentre(com.dcspa.prism.support.CentreCodeUniqueness.requireAvailable(centreRepository, c.getCodeCentre()));
		centre.setAutorisation(c.getAutorisation());
		centre.setEncadreurNonMena(c.getEncadreurNonMena());
		centre.setEncadrerParMena(c.getEncadrerParMena());
		centre.setEstElectrifie(c.getEstElectrifie());
		centre.setADeLeau(c.getADeLeau());
		centre.setNombreVisite(NumericSanitizer.nonNegativeOrNull(c.getNombreVisite()));
		centre.setLocalisationCentre(c.getLocalisationCentre());
		centre.setNomMilieuImplentation(resolveNomMilieuImplentation(c.getIdMilieuImplentation(), localite));
		CentreSupplementalFields.applyToCentre(centre, c);
		CentreRegistrationMetadata.applyOnCreate(centre, authUser);
		Centre savedCentre = centreService.save(centre);

		Campagne campagne = campagneRepository.findById(com.dcspa.prism.support.RequiredField.require(req.getCampagneId(), "campagneId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Campagne introuvable: " + req.getCampagneId()));
		CategorieCentreAlpha categorie = categorieCentreAlphaRepository.findById(com.dcspa.prism.support.RequiredField.require(req.getCategorieCentreAlphaId(), "categorieCentreAlphaId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Categorie centre alpha introuvable: " + req.getCategorieCentreAlphaId()));
		TypeAlpha typeAlpha = typeAlphaRepository.findById(com.dcspa.prism.support.RequiredField.require(req.getTypeAlphaId(), "typeAlphaId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Type alpha introuvable: " + req.getTypeAlphaId()));
		Regimealphabetisation regime = regimealphabetisationRepository.findById(com.dcspa.prism.support.RequiredField.require(req.getRegimeAlphaId(), "regimeAlphaId est obligatoire"))
				.orElseThrow(() -> new IllegalArgumentException("Regime alpha introuvable: " + req.getRegimeAlphaId()));

		Alpha alpha = new Alpha();
		alpha.setCentre(savedCentre);
		alpha.setIdCompagne(campagne);
		alpha.setIdCategorieCentreAlpha(categorie);
		alpha.setIdTypeAlpha(typeAlpha);
		alpha.setIdRegimeAlpha(regime);
		alpha.setLibelleAlpha(req.getLibelleAlpha());
		copyCentreFieldsToAlpha(alpha, savedCentre);
		Alpha savedAlpha = save(alpha);
		centreNiveauCreationService.createAlphaNiveaux(savedAlpha, req.getNiveaux());
		return CentreTypeListItemMapper.fromAlpha(savedAlpha);
	}

	// Met à jour le libellé ; vide si l’identifiant n’existe pas.
	@Transactional
	public Optional<CentreTypeListItem> updateLibelle(Integer id, UpdateLibelleRequest req, AuthUser authUser) {
		if (!isAlphaWithinCirconscription(id, authUser)) {
			return Optional.empty();
		}
		Optional<Alpha> opt = findById(id);
		if (opt.isEmpty()) return Optional.empty();
		Alpha existing = opt.get();
		existing.setLibelleAlpha(req == null ? null : req.getLibelle());
		return Optional.of(CentreTypeListItemMapper.fromAlpha(save(existing)));
	}

	@Transactional
	public Optional<CentreTypeListItem> updateActif(Integer id, boolean actif, AuthUser authUser) {
		if (!isAlphaWithinCirconscription(id, authUser)) {
			return Optional.empty();
		}
		if (!alphaRepository.existsById(id)) {
			return Optional.empty();
		}
		int updated = centreRepository.updateActifById(id, actif);
		if (updated == 0) {
			throw new IllegalArgumentException("Centre introuvable pour Alpha #" + id);
		}
		Alpha existing = alphaRepository.findById(id).orElse(null);
		if (existing == null) {
			return Optional.empty();
		}
		return Optional.of(CentreTypeListItemMapper.fromAlpha(existing, actif));
	}

	// Met à jour les champs détaillés ; vide si l’identifiant n’existe pas.
	@Transactional
	public Optional<CentreTypeListItem> updateInfos(Integer id, UpdateCentreTypeInfosRequest req, AuthUser authUser) {
		if (!isAlphaWithinCirconscription(id, authUser)) {
			return Optional.empty();
		}
		Optional<Alpha> opt = findById(id);
		if (opt.isEmpty()) return Optional.empty();
		Alpha existing = opt.get();
		if (req != null) {
			circonscriptionWriteGuard.sanitizeUpdateCentreInfos(req, authUser, existing.getIdIep(), existing.getIdLocalite());
			existing.setLibelleAlpha(req.getLibelle());
			existing.setIdLocalite(req.getIdLocalite());
			existing.setIdIep(req.getIdIep());
			existing.setIdNaturecentre(req.getIdNaturecentre());
			existing.setIdPeriodicite(req.getIdPeriodicite());
			existing.setIdAutoriteAutorisation(req.getIdAutoriteAutorisation());
			existing.setAutorisation(req.getAutorisation());
			existing.setEstElectrifie(req.getEstElectrifie());
			existing.setADeLeau(req.getADeLeau());
			existing.setNombreVisite(NumericSanitizer.nonNegativeOrNull(req.getNombreVisite()));
			existing.setLocalisationCentre(req.getLocalisationCentre());
			existing.setNomMilieuImplentation(resolveNomMilieuImplentationForUpdate(req, existing.getIdLocalite()));
			existing.setEncadreurNonMena(req.getEncadreurNonMena());
			existing.setEncadrerParMena(req.getEncadrerParMena());
			CentreSupplementalFields.applyUpdate(existing, req);
			CentrePromoteurSync.applyPromoteurChange(req, existing.getId(), centreRepository, promoteurRepository, existing::setIdPromoteur);
			if (req.getNiveauxAlpha() != null) {
				centreNiveauCreationService.replaceAlphaNiveaux(existing, req.getNiveauxAlpha());
			}
			syncCentreActif(existing.getId(), req);
		}
		Alpha saved = save(existing);
		centreRepository.findById(saved.getId()).ifPresent(saved::setCentre);
		return Optional.of(CentreTypeListItemMapper.fromAlpha(saved));
	}

	// Supprime un Alpha par identifiant.
	@Transactional
	public boolean deleteById(Integer id, AuthUser authUser) {
		if (!isAlphaWithinCirconscription(id, authUser)) {
			return false;
		}
		return centreDeletionService.deleteCentre(CentreDeletionService.Kind.ALPHA, id);
	}

	/**
	 * PUT référentiel : fusionne le code auto et refuse si l’Alpha est hors périmètre.
	 */
	@Transactional
	public Optional<Alpha> putPreservingAutoCode(Integer id, Alpha incoming, AuthUser authUser) {
		if (!isAlphaWithinCirconscription(id, authUser)) {
			return Optional.empty();
		}
		Optional<Alpha> opt = findById(id);
		if (opt.isEmpty() || incoming == null) {
			return Optional.empty();
		}
		Alpha existing = opt.get();
		AutoCodePutMerge.preserveAutoCodeFromExisting(existing, incoming);
		incoming.setId(id);
		return Optional.of(save(incoming));
	}

	// Vérifie les associations minimales avant persistance.
	private void validateRequiredFields(Alpha alpha) {
		if (alpha.getCentre() == null) {
			throw new IllegalArgumentException("Le centre est obligatoire pour une Alpha.");
		}
		if (alpha.getIdCompagne() == null) {
			throw new IllegalArgumentException("La campagne est obligatoire pour une Alpha.");
		}
		if (alpha.getIdTypeAlpha() == null) {
			throw new IllegalArgumentException("Le type d'alpha est obligatoire.");
		}
		if (alpha.getIdRegimeAlpha() == null) {
			throw new IllegalArgumentException("Le régime d'alphabétisation est obligatoire.");
		}
	}

	// Recopie les attributs « centre » sur la ligne Alpha (dénormalisation métier).
	private void copyCentreFieldsToAlpha(Alpha alpha, Centre centre) {
		alpha.setIdLocalite(centre.getIdLocalite() != null ? centre.getIdLocalite().getId() : null);
		alpha.setIdPeriodicite(centre.getIdPeriodicite() != null ? centre.getIdPeriodicite().getId() : null);
		alpha.setIdIep(centre.getIdIep() != null ? centre.getIdIep().getId() : null);
		alpha.setIdAutoriteAutorisation(centre.getIdAutoriteAutorisation() != null ? centre.getIdAutoriteAutorisation().getId() : null);
		alpha.setIdNaturecentre(centre.getIdNaturecentre() != null ? centre.getIdNaturecentre().getId() : null);
		alpha.setIdPromoteur(centre.getIdPromoteur() != null ? centre.getIdPromoteur().getId() : null);
		alpha.setCodeCentre(centre.getCodeCentre());
		alpha.setAutorisation(centre.getAutorisation());
		alpha.setEncadreurNonMena(centre.getEncadreurNonMena());
		alpha.setEncadrerParMena(centre.getEncadrerParMena());
		alpha.setEstElectrifie(centre.getEstElectrifie());
		alpha.setADeLeau(centre.getADeLeau());
		alpha.setNombreVisite(centre.getNombreVisite());
		alpha.setLocalisationCentre(centre.getLocalisationCentre());
		alpha.setNomMilieuImplentation(centre.getNomMilieuImplentation());
		CentreSupplementalFields.copyToAlpha(alpha, centre);
	}

	private CentreWithPromoteurItem toDetailedItem(Alpha alpha) {
		CentreWithPromoteurItem item = new CentreWithPromoteurItem();
		item.setIdCentre(alpha.getId());
		item.setCodeCentre(alpha.getCodeCentre());
		item.setCodeType(alpha.getCodeAlpha());
		item.setLibelle(alpha.getLibelleAlpha());
		item.setIdLocalite(alpha.getIdLocalite());
		item.setIdIep(alpha.getIdIep());
		item.setIdNaturecentre(alpha.getIdNaturecentre());
		item.setIdPeriodicite(alpha.getIdPeriodicite());
		item.setIdAutoriteAutorisation(alpha.getIdAutoriteAutorisation());
		item.setAutorisation(alpha.getAutorisation());
		item.setEstElectrifie(alpha.getEstElectrifie());
		item.setADeLeau(alpha.getADeLeau());
		item.setNombreVisite(alpha.getNombreVisite());
		CentreSupplementalFields.fillItem(item, alpha);
		item.setLocalisationCentre(alpha.getLocalisationCentre());
		item.setNomMilieuImplentation(alpha.getNomMilieuImplentation());
		item.setEncadreurNonMena(alpha.getEncadreurNonMena());
		item.setEncadrerParMena(alpha.getEncadrerParMena());
		attachReferences(item, alpha);
		attachPromoteur(item, alpha.getIdPromoteur());
		attachAlphaSpecificRefs(item, alpha);
		centreRepository.findById(alpha.getId()).ifPresent(c -> {
			item.setActif(CentreSupplementalFields.actifForApi(c));
			centreConseillerLabelService.fill(item, c);
		});
		item.setNiveaux(alphaNiveauRepository.findByIdCentre_Id(alpha.getId()).stream()
				.map(this::toNiveauDetails)
				.toList());
		return item;
	}

	private CentreWithPromoteurItem.NiveauDetails toNiveauDetails(AlphaNiveau alphaNiveau) {
		NiveauAlpha niveau = alphaNiveau.getIdNiveauAlpha();
		CentreWithPromoteurItem.NiveauDetails details = new CentreWithPromoteurItem.NiveauDetails();
		details.setId(alphaNiveau.getId());
		if (niveau != null) {
			details.setNiveauId(niveau.getId());
			details.setCodeNiveau(niveau.getCodeNiveauAlpha());
			details.setLibelleNiveau(niveau.getLibelleNiveauAlpha());
		}
		return details;
	}

	private void attachReferences(CentreWithPromoteurItem item, Alpha alpha) {
		if (alpha.getIdLocalite() != null) {
			localiteRepository.findById(alpha.getIdLocalite()).ifPresent(localite -> {
				item.setLocalite(toLocaliteRef(localite));
				attachLocaliteGeography(item, localite);
			});
		}
		if (alpha.getIdIep() != null) {
			iepRepository.findById(alpha.getIdIep()).ifPresent(iep -> {
				item.setIep(toIepRef(iep));
				item.setDrena(toDrenaRef(iep.getIdDrena()));
			});
		}
		if (alpha.getIdNaturecentre() != null) {
			naturecentreRepository.findById(alpha.getIdNaturecentre()).ifPresent(nature -> {
				CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
				ref.setId(nature.getId());
				ref.setCode(nature.getCodeNatureCentre());
				ref.setLibelle(nature.getLibelleNatureCentre());
				item.setNaturecentre(ref);
			});
		}
		if (alpha.getIdPeriodicite() != null) {
			periodiciteRepository.findById(alpha.getIdPeriodicite().longValue()).ifPresent(periodicite -> {
				CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
				ref.setId(periodicite.getId().intValue());
				ref.setCode(periodicite.getCodePeriodicite());
				ref.setLibelle(periodicite.getLibellePeriodicite());
				item.setPeriodicite(ref);
			});
		}
		if (alpha.getIdAutoriteAutorisation() != null) {
			autoriteAutorisationRepository.findById(alpha.getIdAutoriteAutorisation()).ifPresent(autorite -> {
				CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
				ref.setId(autorite.getId());
				ref.setCode(autorite.getCodeAutorisation());
				ref.setLibelle(autorite.getLibelleAutoriteAutorisation());
				item.setAutoriteAutorisation(ref);
			});
		}
	}

	private void attachLocaliteGeography(CentreWithPromoteurItem item, LocaliteDImplantation localite) {
		Commune commune = localite.getIdCommune();
		if (commune != null) {
			item.setCommune(toCommuneRef(commune));
		}
		SousPrefecture sousPrefecture = localite.getIdSousPrefecture();
		if (sousPrefecture != null) {
			item.setSousPrefecture(toSousPrefectureRef(sousPrefecture));
			Departement departement = sousPrefecture.getIdDepartement();
			if (departement != null) {
				item.setDepartement(toDepartementRef(departement));
				item.setRegion(toRegionRef(departement.getIdRegion()));
			}
		}
	}

	private CentreWithPromoteurItem.ReferenceDetails toLocaliteRef(LocaliteDImplantation localite) {
		CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
		ref.setId(localite.getId());
		ref.setCode(localite.getCodeLocalite());
		ref.setLibelle(localite.getNomLocalite());
		return ref;
	}

	private CentreWithPromoteurItem.ReferenceDetails toIepRef(Iep iep) {
		CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
		ref.setId(iep.getId());
		ref.setCode(iep.getCodeIep());
		ref.setLibelle(iep.getNomIep());
		return ref;
	}

	private CentreWithPromoteurItem.ReferenceDetails toDrenaRef(Drena drena) {
		if (drena == null) return null;
		CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
		ref.setId(drena.getId());
		ref.setCode(drena.getCodeDrena());
		ref.setLibelle(drena.getNomDrena());
		return ref;
	}

	private CentreWithPromoteurItem.ReferenceDetails toCommuneRef(Commune commune) {
		CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
		ref.setId(commune.getId());
		ref.setCode(commune.getCodeCommune());
		ref.setLibelle(commune.getNomCommune());
		return ref;
	}

	private CentreWithPromoteurItem.ReferenceDetails toSousPrefectureRef(SousPrefecture sousPrefecture) {
		CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
		ref.setId(sousPrefecture.getId());
		ref.setCode(sousPrefecture.getCodeSousPrefecture());
		ref.setLibelle(sousPrefecture.getNomSousPrefecture());
		return ref;
	}

	private CentreWithPromoteurItem.ReferenceDetails toDepartementRef(Departement departement) {
		CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
		ref.setId(departement.getId());
		ref.setCode(departement.getCodeDepartement());
		ref.setLibelle(departement.getNomDepartement());
		return ref;
	}

	private CentreWithPromoteurItem.ReferenceDetails toRegionRef(Region region) {
		if (region == null) return null;
		CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
		ref.setId(region.getId());
		ref.setCode(region.getCodeRegion());
		ref.setLibelle(region.getLibelleRegion());
		return ref;
	}

	private void attachAlphaSpecificRefs(CentreWithPromoteurItem item, Alpha alpha) {
		Hibernate.initialize(alpha.getIdCompagne());
		Hibernate.initialize(alpha.getIdCategorieCentreAlpha());
		Hibernate.initialize(alpha.getIdTypeAlpha());
		Hibernate.initialize(alpha.getIdRegimeAlpha());

		Integer campagneId = alpha.getIdCompagne() == null ? null : alpha.getIdCompagne().getId();
		item.setIdCompagne(campagneId);
		if (campagneId != null) {
			campagneRepository.findById(campagneId).ifPresent(c -> {
				CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
				ref.setId(c.getId());
				ref.setCode(c.getCodeCampagne());
				if (c.getDateDebutCampagne() != null && c.getDateFinCampagne() != null) {
					ref.setLibelle(c.getDateDebutCampagne() + " → " + c.getDateFinCampagne());
				} else if (c.getDateDebutCampagne() != null) {
					ref.setLibelle(String.valueOf(c.getDateDebutCampagne()));
				} else if (c.getDateFinCampagne() != null) {
					ref.setLibelle(String.valueOf(c.getDateFinCampagne()));
				} else {
					ref.setLibelle(c.getCodeCampagne());
				}
				item.setCampagne(ref);
			});
		}

		Integer categorieId = alpha.getIdCategorieCentreAlpha() == null ? null : alpha.getIdCategorieCentreAlpha().getId();
		item.setIdCategorieCentreAlpha(categorieId);
		if (categorieId != null) {
			categorieCentreAlphaRepository.findById(categorieId).ifPresent(cat -> {
				CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
				ref.setId(cat.getId());
				ref.setCode(cat.getCodeCategorieCentreAlpha());
				ref.setLibelle(cat.getLibelleCategorieCentreAlpha());
				item.setCategorieCentreAlpha(ref);
			});
		}

		Integer typeAlphaId = alpha.getIdTypeAlpha() == null ? null : alpha.getIdTypeAlpha().getId();
		item.setIdTypeAlpha(typeAlphaId);
		if (typeAlphaId != null) {
			typeAlphaRepository.findById(typeAlphaId).ifPresent(t -> {
				CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
				ref.setId(t.getId());
				ref.setCode(null);
				ref.setLibelle(t.getLibelleTypeAlpha());
				item.setTypeAlpha(ref);
			});
		}

		Integer regimeId = alpha.getIdRegimeAlpha() == null ? null : alpha.getIdRegimeAlpha().getId();
		item.setIdRegimeAlpha(regimeId);
		if (regimeId != null) {
			regimealphabetisationRepository.findById(regimeId).ifPresent(r -> {
				CentreWithPromoteurItem.ReferenceDetails ref = new CentreWithPromoteurItem.ReferenceDetails();
				ref.setId(r.getId());
				ref.setCode(null);
				ref.setLibelle(r.getLibelleRegimeAlpha());
				item.setRegimeAlpha(ref);
			});
		}
	}

	private String resolveNomMilieuImplentation(Integer milieuId, LocaliteDImplantation localite) {
		if (milieuId != null) {
			MilieuImplantation milieu = milieuImplantationRepository.findById(milieuId)
					.orElseThrow(() -> new IllegalArgumentException("Milieu implantation introuvable: " + milieuId));
			return milieu.getLibelleTypeImplentation();
		}
		if (localite != null && localite.getIdMilieuImplentation() != null) {
			return localite.getIdMilieuImplentation().getLibelleTypeImplentation();
		}
		return null;
	}

	private String resolveNomMilieuImplentationForUpdate(UpdateCentreTypeInfosRequest req, Integer currentLocaliteId) {
		Integer localiteId = req.getIdLocalite() != null ? req.getIdLocalite() : currentLocaliteId;
		LocaliteDImplantation localite = null;
		if (localiteId != null) {
			localite = localiteRepository.findById(localiteId).orElse(null);
		}
		return resolveNomMilieuImplentation(req.getIdMilieuImplentation(), localite);
	}

	private void attachPromoteur(CentreWithPromoteurItem item, Integer promoteurId) {
		if (promoteurId == null) return;
		Promoteur promoteur = promoteurRepository.findById(promoteurId).orElse(null);
		if (promoteur == null) return;

		CentreWithPromoteurItem.PromoteurDetails details = new CentreWithPromoteurItem.PromoteurDetails();
		details.setIdPromoteur(promoteur.getId());
		details.setCodePromoteur(promoteur.getCodePromoteur());
		details.setLibellePromoteur(promoteur.getLibellePromoteur());
		details.setTypePromoteur(promoteur.getTypePromoteur());

		Personnephysique pp = personnephysiqueRepository.findById(promoteurId).orElse(null);
		if (pp != null) {
			CentreWithPromoteurItem.PersonnePhysiqueDetails p = new CentreWithPromoteurItem.PersonnePhysiqueDetails();
			p.setLibellePersonnePhysique(pp.getLibellePersonnePhysique());
			p.setNom(pp.getNom());
			p.setPrenom(pp.getPrenom());
			p.setContact(pp.getContact());
			p.setFonction(pp.getFonction());
			p.setSexe(pp.getSexe());
			p.setDateNaissance(pp.getDateNaissance());
			p.setAnciennete(pp.getAnciennete());
			p.setBoitePostale(pp.getBoitePostale());
			p.setNiveauEtudes(pp.getNiveauEtudes());
			p.setCivilite(pp.getCivilite());
			details.setPersonnePhysique(p);
		}

		Personnemorale pm = personnemoraleRepository.findById(promoteurId).orElse(null);
		if (pm != null) {
			CentreWithPromoteurItem.PersonneMoraleDetails m = new CentreWithPromoteurItem.PersonneMoraleDetails();
			m.setDenomination(pm.getDenomination());
			m.setNomProgramme(pm.getNomProgramme());
			m.setNomRepresentant(pm.getNomRepresentantLegalStructure());
			m.setContact(pm.getContact());
			m.setBoitePostale(pm.getBoitePostale());
			m.setMail(pm.getMail());
			m.setIdTypePersonneMorale(pm.getTypePersonneMorale() != null ? pm.getTypePersonneMorale().getId() : null);
			m.setLibelleTypePersonneMorale(pm.getTypePersonneMorale() != null ? pm.getTypePersonneMorale().getLibelle() : null);
			details.setPersonneMorale(m);
		}
		if (details.getTypePromoteur() == null) {
			if (details.getPersonneMorale() != null) {
				details.setTypePromoteur(TypePromoteur.MORALE);
			} else if (details.getPersonnePhysique() != null) {
				details.setTypePromoteur(TypePromoteur.PHYSIQUE);
			}
		}
		item.setPromoteur(details);
	}

	private void syncCentreActif(Integer centreId, UpdateCentreTypeInfosRequest req) {
		if (req == null || req.getActif() == null || centreId == null) {
			return;
		}
		centreRepository.findById(centreId).ifPresent(c -> {
			CentreSupplementalFields.applyActifToCentre(c, req.getActif());
			centreRepository.save(c);
		});
	}

}
