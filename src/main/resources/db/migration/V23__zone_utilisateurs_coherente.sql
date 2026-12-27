-- Zone des utilisateurs alignée sur celle des centres (décision 2026-12-28).
-- Les centres sont rattachés à une IEP (elle-même dans une DRENA) : le périmètre des utilisateurs de terrain
-- doit l'être aussi. Idempotent : ne modifie que les lignes incohérentes. Le périmètre effectivement visible
-- par chaque utilisateur est conservé (le superviseur garde sa DRENA, le conseiller / coordonnateur son IEP).

-- 1. Conseiller / coordonnateur / IEPP : DRENA = DRENA de leur IEP.
UPDATE app_user u
JOIN user_role ur ON ur.ID_USER = u.ID_USER
JOIN app_role r ON r.ID_ROLE = ur.ID_ROLE
JOIN iep i ON i.ID_IEP = u.ID_IEP
SET u.ID_DRENA = i.ID_DRENA
WHERE r.CODE_ROLE IN ('CONSEILLER', 'COORDONNATEUR', 'IEPP')
  AND (u.ID_DRENA IS NULL OR u.ID_DRENA <> i.ID_DRENA);

-- 2. Superviseur sans DRENA mais avec une IEP : DRENA déduite de l'IEP (même périmètre qu'aujourd'hui).
UPDATE app_user u
JOIN user_role ur ON ur.ID_USER = u.ID_USER
JOIN app_role r ON r.ID_ROLE = ur.ID_ROLE
JOIN iep i ON i.ID_IEP = u.ID_IEP
SET u.ID_DRENA = i.ID_DRENA
WHERE r.CODE_ROLE = 'SUPERVISEUR'
  AND u.ID_DRENA IS NULL;

-- 3. Superviseur dont l'IEP n'est pas dans sa DRENA : la DRENA détermine déjà ce qu'il voit ; l'IEP
--    contradictoire est retirée.
UPDATE app_user u
JOIN user_role ur ON ur.ID_USER = u.ID_USER
JOIN app_role r ON r.ID_ROLE = ur.ID_ROLE
JOIN iep i ON i.ID_IEP = u.ID_IEP
SET u.ID_IEP = NULL
WHERE r.CODE_ROLE = 'SUPERVISEUR'
  AND u.ID_DRENA IS NOT NULL
  AND u.ID_DRENA <> i.ID_DRENA;

-- 4. Région incohérente avec la DRENA (utilisateurs de terrain) : région de la DRENA si elle est unique,
--    sinon vide (la région ne sert pas au périmètre de ces rôles).
UPDATE app_user u
JOIN user_role ur ON ur.ID_USER = u.ID_USER
JOIN app_role r ON r.ID_ROLE = ur.ID_ROLE
SET u.ID_REGION = (
	SELECT CASE WHEN COUNT(DISTINCT d.ID_REGION) = 1 THEN MIN(d.ID_REGION) END
	FROM drena_departement dd
	JOIN departement d ON d.ID_DEPARTEMENT = dd.ID_DEPARTEMENT
	WHERE dd.ID_DRENA = u.ID_DRENA)
WHERE r.CODE_ROLE IN ('CONSEILLER', 'COORDONNATEUR', 'IEPP', 'SUPERVISEUR')
  AND u.ID_DRENA IS NOT NULL
  AND u.ID_REGION IS NOT NULL
  AND NOT EXISTS (
	SELECT 1 FROM drena_departement dd
	JOIN departement d ON d.ID_DEPARTEMENT = dd.ID_DEPARTEMENT
	WHERE dd.ID_DRENA = u.ID_DRENA AND d.ID_REGION = u.ID_REGION);

-- 5. Département hors de la DRENA (utilisateurs de terrain) : vidé.
UPDATE app_user u
JOIN user_role ur ON ur.ID_USER = u.ID_USER
JOIN app_role r ON r.ID_ROLE = ur.ID_ROLE
SET u.ID_DEPARTEMENT = NULL
WHERE r.CODE_ROLE IN ('CONSEILLER', 'COORDONNATEUR', 'IEPP', 'SUPERVISEUR')
  AND u.ID_DRENA IS NOT NULL
  AND u.ID_DEPARTEMENT IS NOT NULL
  AND NOT EXISTS (
	SELECT 1 FROM drena_departement dd
	WHERE dd.ID_DRENA = u.ID_DRENA AND dd.ID_DEPARTEMENT = u.ID_DEPARTEMENT);

-- 6. Fiches typées (Alpha / CEC / CP / SIE) : IEP et localité recopiées du centre lorsqu'elles sont vides,
--    ou lorsqu'elles contredisent un centre cohérent (localité couverte par la DRENA de l'IEP du centre).
UPDATE alpha t JOIN centre c ON c.ID_CENTRE = t.ID_CENTRE
SET t.ID_IEP = c.ID_IEP, t.ID_LOCALITE = c.ID_LOCALITE
WHERE (t.ID_IEP IS NULL AND t.ID_LOCALITE IS NULL)
   OR ((NOT (t.ID_IEP <=> c.ID_IEP) OR NOT (t.ID_LOCALITE <=> c.ID_LOCALITE))
       AND EXISTS (SELECT 1 FROM iep i
	       JOIN localite_d_implantation l ON l.ID_LOCALITE = c.ID_LOCALITE
	       JOIN sous_prefecture sp ON sp.ID_SOUS_PREFECTURE = l.ID_SOUS_PREFECTURE
	       JOIN drena_departement dd ON dd.ID_DRENA = i.ID_DRENA AND dd.ID_DEPARTEMENT = sp.ID_DEPARTEMENT
	       WHERE i.ID_IEP = c.ID_IEP));

UPDATE cec t JOIN centre c ON c.ID_CENTRE = t.ID_CENTRE
SET t.ID_IEP = c.ID_IEP, t.ID_LOCALITE = c.ID_LOCALITE
WHERE (t.ID_IEP IS NULL AND t.ID_LOCALITE IS NULL)
   OR ((NOT (t.ID_IEP <=> c.ID_IEP) OR NOT (t.ID_LOCALITE <=> c.ID_LOCALITE))
       AND EXISTS (SELECT 1 FROM iep i
	       JOIN localite_d_implantation l ON l.ID_LOCALITE = c.ID_LOCALITE
	       JOIN sous_prefecture sp ON sp.ID_SOUS_PREFECTURE = l.ID_SOUS_PREFECTURE
	       JOIN drena_departement dd ON dd.ID_DRENA = i.ID_DRENA AND dd.ID_DEPARTEMENT = sp.ID_DEPARTEMENT
	       WHERE i.ID_IEP = c.ID_IEP));

UPDATE cp t JOIN centre c ON c.ID_CENTRE = t.ID_CENTRE
SET t.ID_IEP = c.ID_IEP, t.ID_LOCALITE = c.ID_LOCALITE
WHERE (t.ID_IEP IS NULL AND t.ID_LOCALITE IS NULL)
   OR ((NOT (t.ID_IEP <=> c.ID_IEP) OR NOT (t.ID_LOCALITE <=> c.ID_LOCALITE))
       AND EXISTS (SELECT 1 FROM iep i
	       JOIN localite_d_implantation l ON l.ID_LOCALITE = c.ID_LOCALITE
	       JOIN sous_prefecture sp ON sp.ID_SOUS_PREFECTURE = l.ID_SOUS_PREFECTURE
	       JOIN drena_departement dd ON dd.ID_DRENA = i.ID_DRENA AND dd.ID_DEPARTEMENT = sp.ID_DEPARTEMENT
	       WHERE i.ID_IEP = c.ID_IEP));

UPDATE sie t JOIN centre c ON c.ID_CENTRE = t.ID_CENTRE
SET t.ID_IEP = c.ID_IEP, t.ID_LOCALITE = c.ID_LOCALITE
WHERE (t.ID_IEP IS NULL AND t.ID_LOCALITE IS NULL)
   OR ((NOT (t.ID_IEP <=> c.ID_IEP) OR NOT (t.ID_LOCALITE <=> c.ID_LOCALITE))
       AND EXISTS (SELECT 1 FROM iep i
	       JOIN localite_d_implantation l ON l.ID_LOCALITE = c.ID_LOCALITE
	       JOIN sous_prefecture sp ON sp.ID_SOUS_PREFECTURE = l.ID_SOUS_PREFECTURE
	       JOIN drena_departement dd ON dd.ID_DRENA = i.ID_DRENA AND dd.ID_DEPARTEMENT = sp.ID_DEPARTEMENT
	       WHERE i.ID_IEP = c.ID_IEP));
