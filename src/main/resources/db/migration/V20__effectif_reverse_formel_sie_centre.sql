-- Reverse formel SIE : rattachement au centre SIE (même modèle que effectif_abondan_sie.ID_CENTRE).
-- Colonne nullable : les saisies existantes restent valides.
CALL prism_add_column_if_missing('effectif_reverse_formel_sie', 'ID_CENTRE', 'INT NULL');
