-- V24 : centre CEN0000006 — localité incohérente avec son IEP (seul cas relevé par scripts/rapport-zones.sql, requête B).
--
-- Constat (base locale, 2026-12-27) :
--   * IEP BONON → DRENA BOUAFLE (région Marahoué) ;
--   * localité n° 2 « tiassalé » (code loc12) rangée sous la sous-préfecture « Abidjan » (département Abidjan),
--     hors de la DRENA de l'IEP. Cette localité sert par ailleurs de localité de test à des centres de l'IEP Cocody.
--   * Le centre (« ALPHA NAME », lieu-dit « laba ») n'a ni personnel, ni effectif, ni visite, ni document.
-- Décision : l'IEP fait foi (c'est elle qui fixe qui suit le centre, et elle a des utilisateurs actifs) ;
-- la localité est ramenée à BONON (sous-préfecture Bonon), couverte par la DRENA BOUAFLE.
--
-- Ciblage par code et par noms (pas par identifiant) pour donner le même résultat sur toutes les bases.
-- Conditionnel et idempotent : ne change rien si le centre est déjà cohérent ou si la localité BONON est absente.

SET @loc_bonon := (
	SELECT l.id_localite
	FROM localite_d_implantation l
	JOIN sous_prefecture sp ON sp.id_sous_prefecture = l.id_sous_prefecture
	JOIN iep i ON UPPER(TRIM(i.nom_iep)) = 'BONON'
	JOIN drena_departement dd ON dd.id_drena = i.id_drena AND dd.id_departement = sp.id_departement
	WHERE UPPER(TRIM(l.nom_localite)) = 'BONON'
	ORDER BY l.id_localite
	LIMIT 1);

UPDATE centre c
JOIN iep i ON i.id_iep = c.id_iep
JOIN localite_d_implantation l ON l.id_localite = c.id_localite
JOIN sous_prefecture sp ON sp.id_sous_prefecture = l.id_sous_prefecture
SET c.id_localite = @loc_bonon
WHERE c.code_centre = 'CEN0000006'
	AND UPPER(TRIM(i.nom_iep)) = 'BONON'
	AND @loc_bonon IS NOT NULL
	AND NOT EXISTS (
		SELECT 1 FROM drena_departement dd
		WHERE dd.id_drena = i.id_drena AND dd.id_departement = sp.id_departement);

-- Tables typées : même localité et même IEP que le centre.
UPDATE alpha t JOIN centre c ON c.id_centre = t.id_centre
SET t.id_localite = c.id_localite, t.id_iep = c.id_iep
WHERE c.code_centre = 'CEN0000006' AND (t.id_localite <> c.id_localite OR t.id_iep <> c.id_iep);

UPDATE cec t JOIN centre c ON c.id_centre = t.id_centre
SET t.id_localite = c.id_localite, t.id_iep = c.id_iep
WHERE c.code_centre = 'CEN0000006' AND (t.id_localite <> c.id_localite OR t.id_iep <> c.id_iep);

UPDATE cp t JOIN centre c ON c.id_centre = t.id_centre
SET t.id_localite = c.id_localite, t.id_iep = c.id_iep
WHERE c.code_centre = 'CEN0000006' AND (t.id_localite <> c.id_localite OR t.id_iep <> c.id_iep);

UPDATE sie t JOIN centre c ON c.id_centre = t.id_centre
SET t.id_localite = c.id_localite, t.id_iep = c.id_iep
WHERE c.code_centre = 'CEN0000006' AND (t.id_localite <> c.id_localite OR t.id_iep <> c.id_iep);
