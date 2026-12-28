-- V26 : diplômes du personnel rattachés à un agent qui n'existe plus.
-- Constat 2026-12-28 (serveur) : 38 lignes de diplome_personnel pointaient vers des agents supprimés (n° 9, 93 à 130)
-- alors que le compteur de personnel était revenu à 93 : chaque nouvel agent héritait des diplômes d'un ancien.
-- Aucune clé étrangère n'existait (index seuls). Correctif : suppression des orphelins + clé étrangère
-- ON DELETE CASCADE (supprimer un agent supprime ses diplômes). Idempotent.

DELETE dp
FROM diplome_personnel dp
LEFT JOIN personnel p ON p.id_personnel = dp.id_personnel
WHERE p.id_personnel IS NULL;

SET @has_fk := (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
	WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'diplome_personnel'
	  AND CONSTRAINT_NAME = 'fk_diplome_personnel_personnel');
SET @sql := IF(@has_fk = 0,
	'ALTER TABLE diplome_personnel ADD CONSTRAINT fk_diplome_personnel_personnel FOREIGN KEY (id_personnel) REFERENCES personnel (id_personnel) ON DELETE CASCADE',
	'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- Centre de démonstration CTR-ALPHA-01 : « non attribué » avant les tests en ligne du 2026-12-28, attribué par un
-- test de l'écran Portefeuilles (l'interface ne permet pas de rendre un centre non attribué). Retour à l'état
-- d'origine, uniquement s'il est toujours dans l'état laissé par le test.
UPDATE centre SET enregistre_par = NULL
WHERE code_centre = 'CTR-ALPHA-01' AND enregistre_par = 'commission_1_conseiller_1';
