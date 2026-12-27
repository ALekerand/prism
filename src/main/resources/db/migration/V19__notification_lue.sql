-- Suivi « lu » des alertes métier (cloche) : une ligne par utilisateur et par alerte consultée.
-- NOTIF_KEY = type|ressource|enregistrement|horodatage de la décision ou soumission :
-- un nouveau retour sur la même saisie produit une nouvelle clé, donc une alerte de nouveau « non lue ».
CREATE TABLE IF NOT EXISTS notification_lue (
	ID_NOTIFICATION_LUE INT NOT NULL AUTO_INCREMENT,
	ID_USER INT NOT NULL,
	NOTIF_KEY VARCHAR(255) NOT NULL,
	DATE_LECTURE DATETIME(6) NOT NULL,
	PRIMARY KEY (ID_NOTIFICATION_LUE),
	UNIQUE KEY UK_NOTIFICATION_LUE_USER_KEY (ID_USER, NOTIF_KEY),
	CONSTRAINT FK_NOTIFICATION_LUE_USER FOREIGN KEY (ID_USER)
		REFERENCES app_user (ID_USER)
		ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
