package com.dcspa.prism.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Règles d'enregistrement du référentiel géographique dont dépendent les centres et les utilisateurs.
 * <p>
 * Chaîne : localité → sous-préfecture → département ↔ DRENA (table {@code drena_departement}) ← IEP ← centre.
 * Un centre n'est valide que si le département de sa localité est couvert par la DRENA de son IEP
 * ({@link CirconscriptionWriteGuard#assertCoherentPair}). Ces règles empêchent qu'une écriture sur le référentiel
 * crée une localité inutilisable, un doublon, ou rende incohérents des centres déjà enregistrés.
 */
@Service
public class GeoReferentielRules {

	static final int NOM_LOCALITE_MAX = 30;

	private static final Charset CP850 = Charset.forName("IBM850");

	@PersistenceContext
	private EntityManager em;

	// ------------------------------------------------------------------ localité

	/**
	 * Contrôle création / modification d'une localité. {@code idLocalite} null en création.
	 *
	 * @return le nom normalisé (espaces superflus retirés) à enregistrer
	 */
	@Transactional(readOnly = true)
	public String validateLocalite(Integer idLocalite, String nomLocalite, Integer idSousPrefecture) {
		String nom = nomLocalite == null ? "" : nomLocalite.trim().replaceAll("\\s+", " ");
		if (nom.isEmpty()) {
			throw new IllegalArgumentException("Le nom de la localité est obligatoire.");
		}
		if (nom.length() > NOM_LOCALITE_MAX) {
			throw new IllegalArgumentException(
					"Le nom de la localité ne doit pas dépasser " + NOM_LOCALITE_MAX + " caractères.");
		}
		Object[] sp = sousPrefecture(idSousPrefecture);
		Integer idDepartement = toInt(sp[1]);
		if (!departementCouvert(idDepartement)) {
			throw new IllegalArgumentException("Le département « " + sp[2] + " » de la sous-préfecture « " + sp[0]
					+ " » n'est rattaché à aucune DRENA : aucun centre ne pourrait y être enregistré. "
					+ "Rattachez d'abord le département à sa DRENA (Paramétrage › Géographie › DRENA / départements).");
		}
		String cle = cle(nom);
		@SuppressWarnings("unchecked")
		List<Object[]> memes = em.createNativeQuery(
						"SELECT id_localite, nom_localite FROM localite_d_implantation WHERE id_sous_prefecture = :sp")
				.setParameter("sp", idSousPrefecture)
				.getResultList();
		for (Object[] r : memes) {
			Integer id = toInt(r[0]);
			if (!id.equals(idLocalite) && cle.equals(cle((String) r[1]))) {
				throw new IllegalArgumentException("La localité « " + r[1] + " » existe déjà dans la sous-préfecture « "
						+ sp[0] + " » (n° " + id + ") : utilisez-la au lieu d'en créer une autre.");
			}
		}
		if (idLocalite != null) {
			long casses = count("SELECT COUNT(*) FROM centre c JOIN iep i ON i.id_iep = c.id_iep "
					+ "WHERE c.id_localite = :loc AND NOT EXISTS (SELECT 1 FROM drena_departement dd "
					+ "WHERE dd.id_drena = i.id_drena AND dd.id_departement = :dep)", "loc", idLocalite, "dep", idDepartement);
			if (casses > 0) {
				throw new IllegalArgumentException(casses + " centre(s) de cette localité dépendent d'une IEP dont la DRENA "
						+ "ne couvre pas le département « " + sp[2] + " » : changement de sous-préfecture refusé. "
						+ "Corrigez d'abord l'IEP ou la localité de ces centres.");
			}
		}
		return nom;
	}

	@Transactional(readOnly = true)
	public void assertLocaliteSupprimable(Integer idLocalite) {
		long centres = count("SELECT COUNT(*) FROM centre WHERE id_localite = :id", "id", idLocalite);
		long users = count("SELECT COUNT(*) FROM app_user WHERE id_localite = :id", "id", idLocalite);
		if (centres + users > 0) {
			throw new IllegalArgumentException("Localité utilisée par " + centres + " centre(s) et " + users
					+ " utilisateur(s) : suppression impossible. Rattachez-les d'abord à une autre localité.");
		}
	}

	// ------------------------------------------------------------------ sous-préfecture

	@Transactional(readOnly = true)
	public void validateSousPrefecture(Integer idSousPrefecture, Integer idDepartement) {
		if (idDepartement == null) {
			throw new IllegalArgumentException("Le département de la sous-préfecture est obligatoire.");
		}
		if (idSousPrefecture == null) {
			return;
		}
		long casses = count("SELECT COUNT(*) FROM centre c JOIN iep i ON i.id_iep = c.id_iep "
				+ "JOIN localite_d_implantation l ON l.id_localite = c.id_localite "
				+ "WHERE l.id_sous_prefecture = :sp AND NOT EXISTS (SELECT 1 FROM drena_departement dd "
				+ "WHERE dd.id_drena = i.id_drena AND dd.id_departement = :dep)", "sp", idSousPrefecture, "dep", idDepartement);
		if (casses > 0) {
			throw new IllegalArgumentException(casses + " centre(s) de cette sous-préfecture dépendent d'une IEP dont la DRENA "
					+ "ne couvre pas le nouveau département : changement refusé.");
		}
	}

	@Transactional(readOnly = true)
	public void assertSousPrefectureSupprimable(Integer idSousPrefecture) {
		long localites = count("SELECT COUNT(*) FROM localite_d_implantation WHERE id_sous_prefecture = :id", "id", idSousPrefecture);
		long users = count("SELECT COUNT(*) FROM app_user WHERE id_sous_prefecture = :id", "id", idSousPrefecture);
		if (localites + users > 0) {
			throw new IllegalArgumentException("Sous-préfecture utilisée par " + localites + " localité(s) et " + users
					+ " utilisateur(s) : suppression impossible.");
		}
	}

	// ------------------------------------------------------------------ commune

	/**
	 * Contrôle création / modification d'une commune ({@code idCommune} null en création) : sous-préfecture
	 * obligatoire, nom obligatoire et unique dans la sous-préfecture, et les localités déjà rattachées à la commune
	 * doivent rester dans la même sous-préfecture.
	 *
	 * @return le nom normalisé à enregistrer
	 */
	@Transactional(readOnly = true)
	public String validateCommune(Integer idCommune, String nomCommune, Integer idSousPrefecture) {
		String nom = nomCommune == null ? "" : nomCommune.trim().replaceAll("\\s+", " ");
		if (nom.isEmpty()) {
			throw new IllegalArgumentException("Le nom de la commune est obligatoire.");
		}
		if (nom.length() > NOM_LOCALITE_MAX) {
			throw new IllegalArgumentException("Le nom de la commune ne doit pas dépasser " + NOM_LOCALITE_MAX + " caractères.");
		}
		if (idSousPrefecture == null) {
			throw new IllegalArgumentException("La sous-préfecture de rattachement de la commune est obligatoire.");
		}
		Object[] sp = sousPrefecture(idSousPrefecture);
		String cle = cle(nom);
		@SuppressWarnings("unchecked")
		List<Object[]> memes = em.createNativeQuery(
						"SELECT id_commune, nom_commune FROM commune WHERE id_sous_prefecture = :sp")
				.setParameter("sp", idSousPrefecture)
				.getResultList();
		for (Object[] r : memes) {
			Integer id = toInt(r[0]);
			if (!id.equals(idCommune) && cle.equals(cle((String) r[1]))) {
				throw new IllegalArgumentException("La commune « " + r[1] + " » existe déjà dans la sous-préfecture « "
						+ sp[0] + " » (n° " + id + ").");
			}
		}
		if (idCommune != null) {
			long ailleurs = count("SELECT COUNT(*) FROM localite_d_implantation WHERE id_commune = :c "
					+ "AND id_sous_prefecture <> :sp", "c", idCommune, "sp", idSousPrefecture);
			if (ailleurs > 0) {
				throw new IllegalArgumentException(ailleurs + " localité(s) de cette commune sont dans une autre sous-préfecture "
						+ "que « " + sp[0] + " » : rattachement refusé. Corrigez d'abord ces localités.");
			}
			// Utilisateurs rattachés à la commune avec une sous-préfecture (directe ou via leur localité) différente.
			long users = count("SELECT COUNT(*) FROM app_user u LEFT JOIN localite_d_implantation l ON l.id_localite = u.id_localite "
					+ "WHERE u.id_commune = :c AND COALESCE(u.id_sous_prefecture, l.id_sous_prefecture) <> :sp",
					"c", idCommune, "sp", idSousPrefecture);
			if (users > 0) {
				throw new IllegalArgumentException(users + " utilisateur(s) de cette commune sont rattachés à une autre "
						+ "sous-préfecture que « " + sp[0] + " » : rattachement refusé.");
			}
		}
		return nom;
	}

	@Transactional(readOnly = true)
	public void assertCommuneSupprimable(Integer idCommune) {
		long localites = count("SELECT COUNT(*) FROM localite_d_implantation WHERE id_commune = :id", "id", idCommune);
		long users = count("SELECT COUNT(*) FROM app_user WHERE id_commune = :id", "id", idCommune);
		if (localites + users > 0) {
			throw new IllegalArgumentException("Commune utilisée par " + localites + " localité(s) et " + users
					+ " utilisateur(s) : suppression impossible. Retirez-la d'abord de ces localités et utilisateurs.");
		}
	}

	/** La commune (facultative) d'une localité doit appartenir à la même sous-préfecture que la localité. */
	@Transactional(readOnly = true)
	public void assertCommuneDeLaSousPrefecture(Integer idCommune, Integer idSousPrefecture) {
		if (idCommune == null || idSousPrefecture == null) {
			return;
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT c.nom_commune, c.id_sous_prefecture, sp.nom_sous_prefecture "
						+ "FROM commune c LEFT JOIN sous_prefecture sp ON sp.id_sous_prefecture = c.id_sous_prefecture "
						+ "WHERE c.id_commune = :id")
				.setParameter("id", idCommune)
				.getResultList();
		if (rows.isEmpty()) {
			throw new IllegalArgumentException("Commune introuvable: " + idCommune);
		}
		Object[] c = rows.get(0);
		Integer spCommune = toInt(c[1]);
		if (spCommune != null && !spCommune.equals(idSousPrefecture)) {
			throw new IllegalArgumentException("La commune « " + c[0] + " » appartient à la sous-préfecture « " + c[2]
					+ " », pas à celle de la localité.");
		}
	}

	// ------------------------------------------------------------------ département

	@Transactional(readOnly = true)
	public void validateDepartement(Integer idRegion, String nomDepartement) {
		if (idRegion == null) {
			throw new IllegalArgumentException("La région du département est obligatoire.");
		}
		if (nomDepartement == null || nomDepartement.isBlank()) {
			throw new IllegalArgumentException("Le nom du département est obligatoire.");
		}
	}

	@Transactional(readOnly = true)
	public void assertDepartementSupprimable(Integer idDepartement) {
		long sps = count("SELECT COUNT(*) FROM sous_prefecture WHERE id_departement = :id", "id", idDepartement);
		long dd = count("SELECT COUNT(*) FROM drena_departement WHERE id_departement = :id", "id", idDepartement);
		long users = count("SELECT COUNT(*) FROM app_user WHERE id_departement = :id", "id", idDepartement);
		if (sps + dd + users > 0) {
			throw new IllegalArgumentException("Département utilisé par " + sps + " sous-préfecture(s), " + dd
					+ " rattachement(s) DRENA et " + users + " utilisateur(s) : suppression impossible.");
		}
	}

	// ------------------------------------------------------------------ région

	/** Libellé de région obligatoire (≤ 100), sans doublon (accents / casse / encodage ignorés) ; renvoie le libellé nettoyé. */
	@Transactional(readOnly = true)
	public String validateRegion(Integer idRegion, String libelleRegion) {
		String nom = libelleRegion == null ? "" : libelleRegion.trim().replaceAll("\\s+", " ");
		if (nom.isEmpty()) {
			throw new IllegalArgumentException("Le libellé de la région est obligatoire.");
		}
		if (nom.length() > 100) {
			throw new IllegalArgumentException("Le libellé de la région ne doit pas dépasser 100 caractères.");
		}
		String cle = cle(nom);
		@SuppressWarnings("unchecked")
		List<Object[]> regions = em.createNativeQuery("SELECT id_region, libelle_region FROM region").getResultList();
		// Doublons historiques en base : une région existante dont le libellé ne change pas reste modifiable.
		for (Object[] r : regions) {
			if (idRegion != null && idRegion.equals(toInt(r[0])) && cle.equals(cle((String) r[1]))) {
				return nom;
			}
		}
		for (Object[] r : regions) {
			Integer id = toInt(r[0]);
			if (!id.equals(idRegion) && cle.equals(cle((String) r[1]))) {
				throw new IllegalArgumentException("La région « " + r[1] + " » existe déjà (n° " + id + ").");
			}
		}
		return nom;
	}

	@Transactional(readOnly = true)
	public void assertRegionSupprimable(Integer idRegion) {
		long deps = count("SELECT COUNT(*) FROM departement WHERE id_region = :id", "id", idRegion);
		long users = count("SELECT COUNT(*) FROM app_user WHERE id_region = :id", "id", idRegion);
		if (deps + users > 0) {
			throw new IllegalArgumentException("Région utilisée par " + deps + " département(s) et " + users
					+ " utilisateur(s) : suppression impossible.");
		}
	}

	// ------------------------------------------------------------------ DRENA / IEP

	@Transactional(readOnly = true)
	public void assertDrenaSupprimable(Integer idDrena) {
		long ieps = count("SELECT COUNT(*) FROM iep WHERE id_drena = :id", "id", idDrena);
		long dd = count("SELECT COUNT(*) FROM drena_departement WHERE id_drena = :id", "id", idDrena);
		long users = count("SELECT COUNT(*) FROM app_user WHERE id_drena = :id", "id", idDrena);
		if (ieps + dd + users > 0) {
			throw new IllegalArgumentException("DRENA utilisée par " + ieps + " IEP, " + dd + " rattachement(s) de département et "
					+ users + " utilisateur(s) : suppression impossible.");
		}
	}

	@Transactional(readOnly = true)
	public void assertIepSupprimable(Integer idIep) {
		long centres = count("SELECT COUNT(*) FROM centre WHERE id_iep = :id", "id", idIep);
		long users = count("SELECT COUNT(*) FROM app_user WHERE id_iep = :id", "id", idIep);
		if (centres + users > 0) {
			throw new IllegalArgumentException("IEP utilisée par " + centres + " centre(s) et " + users
					+ " utilisateur(s) : suppression impossible. Rattachez-les d'abord à une autre IEP.");
		}
	}

	/**
	 * Changement de DRENA d'une IEP : ses centres doivent rester couverts par la nouvelle DRENA, et ses utilisateurs
	 * suivent (règle de zone : la DRENA d'un conseiller / coordonnateur / IEPP est celle de son IEP). Un superviseur
	 * rattaché à l'IEP verrait son périmètre changer : refusé, à corriger d'abord dans Administration › Utilisateurs.
	 *
	 * @return nombre d'utilisateurs dont la DRENA a été alignée
	 */
	@Transactional
	public int changerDrenaIep(Integer idIep, Integer ancienneDrena, Integer nouvelleDrena) {
		if (nouvelleDrena == null) {
			throw new IllegalArgumentException("La DRENA de l'IEP est obligatoire.");
		}
		if (idIep == null || nouvelleDrena.equals(ancienneDrena)) {
			return 0;
		}
		long casses = count("SELECT COUNT(*) FROM centre c JOIN localite_d_implantation l ON l.id_localite = c.id_localite "
				+ "JOIN sous_prefecture sp ON sp.id_sous_prefecture = l.id_sous_prefecture WHERE c.id_iep = :iep "
				+ "AND NOT EXISTS (SELECT 1 FROM drena_departement dd WHERE dd.id_drena = :drena AND dd.id_departement = sp.id_departement)",
				"iep", idIep, "drena", nouvelleDrena);
		if (casses > 0) {
			throw new IllegalArgumentException(casses + " centre(s) de cette IEP sont situés dans un département que la nouvelle "
					+ "DRENA ne couvre pas : changement refusé. Rattachez d'abord ces départements à la DRENA, ou corrigez les centres.");
		}
		long superviseurs = count("SELECT COUNT(*) FROM app_user u JOIN user_role ur ON ur.id_user = u.id_user "
				+ "JOIN app_role r ON r.id_role = ur.id_role WHERE u.id_iep = :iep AND r.code_role LIKE 'SUPERVISEUR%'", "iep", idIep);
		if (superviseurs > 0) {
			throw new IllegalArgumentException(superviseurs + " superviseur(s) sont rattachés à cette IEP : leur périmètre "
					+ "(DRENA) changerait. Retirez-leur d'abord l'IEP (Administration › Utilisateurs).");
		}
		return em.createNativeQuery("UPDATE app_user SET id_drena = :drena WHERE id_iep = :iep AND (id_drena IS NULL OR id_drena <> :drena)")
				.setParameter("drena", nouvelleDrena)
				.setParameter("iep", idIep)
				.executeUpdate();
	}

	// ------------------------------------------------------------------ DRENA ↔ département

	/** Retrait (ou remplacement) du rattachement {@code idDrena ↔ idDepartement}. */
	@Transactional(readOnly = true)
	public void assertRattachementRetirable(Integer idDrena, Integer idDepartement) {
		if (idDrena == null || idDepartement == null) {
			return;
		}
		long casses = count("SELECT COUNT(*) FROM centre c JOIN iep i ON i.id_iep = c.id_iep "
				+ "JOIN localite_d_implantation l ON l.id_localite = c.id_localite "
				+ "JOIN sous_prefecture sp ON sp.id_sous_prefecture = l.id_sous_prefecture "
				+ "WHERE i.id_drena = :drena AND sp.id_departement = :dep", "drena", idDrena, "dep", idDepartement);
		if (casses > 0) {
			throw new IllegalArgumentException(casses + " centre(s) d'IEP de cette DRENA sont situés dans ce département : "
					+ "retirer ce rattachement les rendrait incohérents.");
		}
	}

	@Transactional(readOnly = true)
	public void assertRattachementUnique(Integer idRattachement, Integer idDrena, Integer idDepartement) {
		long n = count("SELECT COUNT(*) FROM drena_departement WHERE id_drena = :drena AND id_departement = :dep "
				+ "AND id_drena_depart <> :id", "drena", idDrena, "dep", idDepartement, "id", idRattachement == null ? -1 : idRattachement);
		if (n > 0) {
			throw new IllegalArgumentException("Ce département est déjà rattaché à cette DRENA.");
		}
	}

	// ------------------------------------------------------------------ outils

	/**
	 * Clé de comparaison des noms : répare le double encodage (« TIASSAL├ë » → « TIASSALÉ »), puis ignore
	 * accents, casse, ponctuation et espaces.
	 */
	static String cle(String nom) {
		if (nom == null) {
			return "";
		}
		String s = reparerEncodage(nom);
		s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
		return s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
	}

	/** Texte UTF-8 relu en CP850 puis réenregistré (caractères « ├ », « ┬ »…) : on retrouve l'original. */
	static String reparerEncodage(String s) {
		if (s == null || s.chars().noneMatch(c -> c >= 0x2500 && c <= 0x257F)) {
			return s;
		}
		String repare = new String(s.getBytes(CP850), StandardCharsets.UTF_8);
		return repare.contains("�") ? s : repare;
	}

	private Object[] sousPrefecture(Integer idSousPrefecture) {
		if (idSousPrefecture == null) {
			throw new IllegalArgumentException("La sous-préfecture est obligatoire.");
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT sp.nom_sous_prefecture, sp.id_departement, d.nom_departement "
						+ "FROM sous_prefecture sp LEFT JOIN departement d ON d.id_departement = sp.id_departement "
						+ "WHERE sp.id_sous_prefecture = :id")
				.setParameter("id", idSousPrefecture)
				.getResultList();
		if (rows.isEmpty()) {
			throw new IllegalArgumentException("Sous-préfecture introuvable: " + idSousPrefecture);
		}
		return rows.get(0);
	}

	private boolean departementCouvert(Integer idDepartement) {
		return idDepartement != null
				&& count("SELECT COUNT(*) FROM drena_departement WHERE id_departement = :id", "id", idDepartement) > 0;
	}

	private long count(String sql, Object... params) {
		var q = em.createNativeQuery(sql);
		for (int i = 0; i < params.length; i += 2) {
			q.setParameter((String) params[i], params[i + 1]);
		}
		return ((Number) q.getSingleResult()).longValue();
	}

	private static Integer toInt(Object o) {
		return o == null ? null : ((Number) o).intValue();
	}
}
