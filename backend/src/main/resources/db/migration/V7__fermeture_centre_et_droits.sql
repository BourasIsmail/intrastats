-- Fermeture d'un centre : date et motif. Fermer un centre cesse ses activités ouvertes ;
-- fermee_avec_centre permet de ne rouvrir que celles-là quand l'administrateur rouvre le centre.
ALTER TABLE centre ADD COLUMN date_fermeture DATE;
ALTER TABLE centre ADD COLUMN motif_fermeture VARCHAR(255);
ALTER TABLE centre_activite ADD COLUMN fermee_avec_centre BOOLEAN NOT NULL DEFAULT FALSE;

-- Seul l'administrateur rouvre un centre ou une activité fermés.
INSERT INTO droit (code, description) VALUES
    ('CENTRE_ROUVRIR', 'Rouvrir un centre ou une activité fermés');
INSERT INTO role_droit (role, droit_code) VALUES ('ADMIN', 'CENTRE_ROUVRIR');

-- Le personnel n'est plus accessible qu'à l'administrateur.
DELETE FROM role_droit WHERE role = 'PROVINCIAL' AND droit_code IN ('PERSONNEL_LIRE', 'PERSONNEL_GERER');
