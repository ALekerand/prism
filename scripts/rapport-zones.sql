-- Rapport (lecture seule) : incohérences de zone restantes après V23, à arbitrer manuellement.
-- Usage : mysql -u<user> -p prism_bd < scripts/rapport-zones.sql

-- A. Utilisateurs de terrain sans rattachement exploitable (ils ne voient rien).
SELECT u.USERNAME, r.CODE_ROLE, u.ID_IEP, u.ID_DRENA, u.ACTIF
FROM app_user u
JOIN user_role ur ON ur.ID_USER = u.ID_USER
JOIN app_role r ON r.ID_ROLE = ur.ID_ROLE
WHERE (r.CODE_ROLE IN ('CONSEILLER', 'COORDONNATEUR', 'IEPP') AND u.ID_IEP IS NULL)
   OR (r.CODE_ROLE = 'SUPERVISEUR' AND u.ID_DRENA IS NULL AND u.ID_IEP IS NULL);

-- B. Centres dont la localité n'est pas couverte par la DRENA de leur IEP (IEP ou localité à corriger).
SELECT c.ID_CENTRE, c.CODE_CENTRE, i.NOM_IEP, d.NOM_DRENA, l.NOM_LOCALITE, dep.NOM_DEPARTEMENT
FROM centre c
JOIN iep i ON i.ID_IEP = c.ID_IEP
JOIN drena d ON d.ID_DRENA = i.ID_DRENA
JOIN localite_d_implantation l ON l.ID_LOCALITE = c.ID_LOCALITE
JOIN sous_prefecture sp ON sp.ID_SOUS_PREFECTURE = l.ID_SOUS_PREFECTURE
JOIN departement dep ON dep.ID_DEPARTEMENT = sp.ID_DEPARTEMENT
WHERE NOT EXISTS (
	SELECT 1 FROM drena_departement dd
	WHERE dd.ID_DRENA = i.ID_DRENA AND dd.ID_DEPARTEMENT = sp.ID_DEPARTEMENT);

-- C. Centres dont l'auteur n'est pas un conseiller de leur IEP (invisibles pour les conseillers : à transférer).
SELECT c.ID_IEP, i.NOM_IEP, c.ENREGISTRE_PAR, COUNT(*) AS NB_CENTRES
FROM centre c
JOIN iep i ON i.ID_IEP = c.ID_IEP
WHERE c.ENREGISTRE_PAR IS NOT NULL AND TRIM(c.ENREGISTRE_PAR) <> ''
  AND NOT EXISTS (
	SELECT 1 FROM app_user u
	JOIN user_role ur ON ur.ID_USER = u.ID_USER
	JOIN app_role r ON r.ID_ROLE = ur.ID_ROLE
	WHERE r.CODE_ROLE = 'CONSEILLER' AND u.ACTIF = 1
	  AND LOWER(u.USERNAME) = LOWER(TRIM(c.ENREGISTRE_PAR)) AND u.ID_IEP = c.ID_IEP)
GROUP BY c.ID_IEP, i.NOM_IEP, c.ENREGISTRE_PAR
ORDER BY i.NOM_IEP;

-- D. Fiches typées encore en désaccord avec leur centre (IEP / localité).
SELECT 'alpha' AS TYPE_CENTRE, t.ID_CENTRE, t.ID_IEP, c.ID_IEP AS CENTRE_IEP, t.ID_LOCALITE, c.ID_LOCALITE AS CENTRE_LOCALITE
FROM alpha t JOIN centre c ON c.ID_CENTRE = t.ID_CENTRE
WHERE NOT (t.ID_IEP <=> c.ID_IEP) OR NOT (t.ID_LOCALITE <=> c.ID_LOCALITE)
UNION ALL
SELECT 'cec', t.ID_CENTRE, t.ID_IEP, c.ID_IEP, t.ID_LOCALITE, c.ID_LOCALITE
FROM cec t JOIN centre c ON c.ID_CENTRE = t.ID_CENTRE
WHERE NOT (t.ID_IEP <=> c.ID_IEP) OR NOT (t.ID_LOCALITE <=> c.ID_LOCALITE)
UNION ALL
SELECT 'cp', t.ID_CENTRE, t.ID_IEP, c.ID_IEP, t.ID_LOCALITE, c.ID_LOCALITE
FROM cp t JOIN centre c ON c.ID_CENTRE = t.ID_CENTRE
WHERE NOT (t.ID_IEP <=> c.ID_IEP) OR NOT (t.ID_LOCALITE <=> c.ID_LOCALITE)
UNION ALL
SELECT 'sie', t.ID_CENTRE, t.ID_IEP, c.ID_IEP, t.ID_LOCALITE, c.ID_LOCALITE
FROM sie t JOIN centre c ON c.ID_CENTRE = t.ID_CENTRE
WHERE NOT (t.ID_IEP <=> c.ID_IEP) OR NOT (t.ID_LOCALITE <=> c.ID_LOCALITE);

-- ============================================================================================
-- Référentiel géographique dont dépendent les centres (localité → sous-préfecture → département ↔ DRENA).
-- ============================================================================================

-- E. Localités dont le département n'est rattaché à aucune DRENA (aucun centre ne peut y être enregistré).
SELECT l.ID_LOCALITE, l.NOM_LOCALITE, sp.NOM_SOUS_PREFECTURE, d.NOM_DEPARTEMENT
FROM localite_d_implantation l
JOIN sous_prefecture sp ON sp.ID_SOUS_PREFECTURE = l.ID_SOUS_PREFECTURE
JOIN departement d ON d.ID_DEPARTEMENT = sp.ID_DEPARTEMENT
WHERE NOT EXISTS (SELECT 1 FROM drena_departement dd WHERE dd.ID_DEPARTEMENT = d.ID_DEPARTEMENT);

-- F. Localités en double dans une même sous-préfecture (même nom, casse / espaces ignorés).
SELECT sp.ID_SOUS_PREFECTURE, sp.NOM_SOUS_PREFECTURE, UPPER(TRIM(l.NOM_LOCALITE)) AS NOM,
       GROUP_CONCAT(l.ID_LOCALITE ORDER BY l.ID_LOCALITE) AS IDS,
       (SELECT COUNT(*) FROM centre c WHERE FIND_IN_SET(c.ID_LOCALITE, GROUP_CONCAT(l.ID_LOCALITE))) AS NB_CENTRES
FROM localite_d_implantation l
JOIN sous_prefecture sp ON sp.ID_SOUS_PREFECTURE = l.ID_SOUS_PREFECTURE
GROUP BY sp.ID_SOUS_PREFECTURE, sp.NOM_SOUS_PREFECTURE, UPPER(TRIM(l.NOM_LOCALITE))
HAVING COUNT(*) > 1;

-- G. Départements rattachés à plusieurs DRENA : normal pour Abidjan (DRENA 1 à 4), suspect ailleurs (à vérifier).
SELECT d.ID_DEPARTEMENT, d.NOM_DEPARTEMENT, GROUP_CONCAT(DISTINCT dr.NOM_DRENA ORDER BY dr.NOM_DRENA) AS DRENAS
FROM drena_departement dd
JOIN departement d ON d.ID_DEPARTEMENT = dd.ID_DEPARTEMENT
JOIN drena dr ON dr.ID_DRENA = dd.ID_DRENA
GROUP BY d.ID_DEPARTEMENT, d.NOM_DEPARTEMENT
HAVING COUNT(DISTINCT dd.ID_DRENA) > 1;

-- H. Libellés mal encodés (double encodage UTF-8 → CP850, ex. « TIASSAL├ë » pour « TIASSALÉ »).
SELECT 'localite' AS TABLE_REF, COUNT(*) AS NB FROM localite_d_implantation WHERE NOM_LOCALITE LIKE BINARY '%├%' OR NOM_LOCALITE LIKE BINARY '%┬%'
UNION ALL SELECT 'sous_prefecture', COUNT(*) FROM sous_prefecture WHERE NOM_SOUS_PREFECTURE LIKE BINARY '%├%' OR NOM_SOUS_PREFECTURE LIKE BINARY '%┬%'
UNION ALL SELECT 'departement', COUNT(*) FROM departement WHERE NOM_DEPARTEMENT LIKE BINARY '%├%' OR NOM_DEPARTEMENT LIKE BINARY '%┬%';
