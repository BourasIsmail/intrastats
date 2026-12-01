-- Exécuté par Flyway avant chaque migration (emplacement db/donnees, donc en production seulement).
-- Une base créée sur un serveur MySQL dont le jeu de caractères par défaut n'est pas utf8mb4 (latin1 par exemple)
-- donnerait des tables qui abîment l'arabe. Idempotent : sans effet quand la base est déjà en utf8mb4.
ALTER DATABASE CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
