-- Promoteurs créés sans libellé (assistant de création de centre) : le libellé est déduit de la personne
-- (« Prénom NOM » ou dénomination) pour que listes et sélecteurs n'affichent plus le code technique.
-- Idempotent : ne touche que les libellés vides.

UPDATE personnephysique pp
SET pp.LIBELLE_PERSONNE_PHYSIQUE = LEFT(TRIM(CONCAT_WS(' ', NULLIF(TRIM(pp.PRENOM), ''), NULLIF(TRIM(pp.NOM), ''))), 100)
WHERE (pp.LIBELLE_PERSONNE_PHYSIQUE IS NULL OR TRIM(pp.LIBELLE_PERSONNE_PHYSIQUE) = '')
  AND (NULLIF(TRIM(pp.PRENOM), '') IS NOT NULL OR NULLIF(TRIM(pp.NOM), '') IS NOT NULL);

UPDATE promoteur p
JOIN personnephysique pp ON pp.ID_PROMOTEUR = p.ID_PROMOTEUR
SET p.LIBELLE_PROMOTEUR = pp.LIBELLE_PERSONNE_PHYSIQUE,
    pp.LIBELLE_PROMOTEUR = pp.LIBELLE_PERSONNE_PHYSIQUE
WHERE (p.LIBELLE_PROMOTEUR IS NULL OR TRIM(p.LIBELLE_PROMOTEUR) = '')
  AND pp.LIBELLE_PERSONNE_PHYSIQUE IS NOT NULL;

UPDATE promoteur p
JOIN personnemorale pm ON pm.ID_PROMOTEUR = p.ID_PROMOTEUR
SET p.LIBELLE_PROMOTEUR = LEFT(TRIM(pm.DENOMINATION), 100),
    pm.LIBELLE_PROMOTEUR = LEFT(TRIM(pm.DENOMINATION), 100)
WHERE (p.LIBELLE_PROMOTEUR IS NULL OR TRIM(p.LIBELLE_PROMOTEUR) = '')
  AND NULLIF(TRIM(pm.DENOMINATION), '') IS NOT NULL;
