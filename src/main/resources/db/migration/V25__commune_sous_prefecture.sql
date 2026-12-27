-- V25 : rattachement de la commune à sa sous-préfecture (comme la localité).
-- Avant : la table commune n'avait aucun lien géographique (532 communes « flottantes ») ; la localité référence
-- une commune facultative sans garantie qu'elle soit dans la même sous-préfecture.
-- Colonne nullable : les communes historiques non rapprochées restent valides en lecture ; l'API exige la
-- sous-préfecture à la création et à la modification (GeoReferentielRules.validateCommune).
-- Idempotent : ne renseigne que les communes sans sous-préfecture.

CALL prism_add_column_if_missing('commune', 'ID_SOUS_PREFECTURE', 'INT NULL');

-- Index + clé étrangère (si absents).
SET @has_fk := (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
	WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'commune' AND CONSTRAINT_NAME = 'fk_commune_sous_prefecture');
SET @sql := IF(@has_fk = 0,
	'ALTER TABLE commune ADD CONSTRAINT fk_commune_sous_prefecture FOREIGN KEY (ID_SOUS_PREFECTURE) REFERENCES sous_prefecture (id_sous_prefecture)',
	'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 1. Déduite des localités qui utilisent la commune, quand elles sont toutes dans la même sous-préfecture.
UPDATE commune c
JOIN (
	SELECT id_commune, MIN(id_sous_prefecture) AS sp
	FROM localite_d_implantation
	WHERE id_commune IS NOT NULL AND id_sous_prefecture IS NOT NULL
	GROUP BY id_commune
	HAVING COUNT(DISTINCT id_sous_prefecture) = 1
) x ON x.id_commune = c.id_commune
SET c.ID_SOUS_PREFECTURE = x.sp
WHERE c.ID_SOUS_PREFECTURE IS NULL;

-- 2. Sinon, sous-préfecture de même nom (casse / accents ignorés), seulement si elle est unique.
UPDATE commune c
JOIN (
	SELECT c2.id_commune, MIN(sp.id_sous_prefecture) AS sp
	FROM commune c2
	JOIN sous_prefecture sp
		ON CONVERT(TRIM(sp.nom_sous_prefecture) USING utf8mb4) COLLATE utf8mb4_general_ci
		 = CONVERT(TRIM(c2.nom_commune) USING utf8mb4) COLLATE utf8mb4_general_ci
	WHERE c2.ID_SOUS_PREFECTURE IS NULL
	GROUP BY c2.id_commune
	HAVING COUNT(*) = 1
) x ON x.id_commune = c.id_commune
SET c.ID_SOUS_PREFECTURE = x.sp
WHERE c.ID_SOUS_PREFECTURE IS NULL;
