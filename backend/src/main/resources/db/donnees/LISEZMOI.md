# Données initiales (Flyway)

Ce dossier est un **emplacement Flyway** de l'application (`classpath:db/donnees`), à côté de `db/migration`.
Au premier démarrage sur une base vide, Flyway exécute dans l'ordre : les migrations de schéma `V1` à `V7`, puis ici
`V7_1__donnees_initiales.sql` (centres, activités, personnel, comptes) et `V7_2__statistiques_initiales.sql`
(périodes et statistiques), puis les migrations suivantes. Chaque fichier n'est exécuté qu'une fois.

- `V7_3__centres_manquants.sql` (complément, si vous l'avez) : ajoute les centres récupérés après coup (voir `migration/README.md`, « fichier de complément »). Il ne fait que des ajouts et s'applique sur une base qui a déjà V7_1 et V7_2, ou en même temps qu'eux sur une base vide.
- Copiez ces fichiers ici **avant** de construire l'image (`docker compose up --build`) : ils sont embarqués dans l'application.
- Ils contiennent des données personnelles (CIN, adresses) et des mots de passe chiffrés : ils sont **exclus de Git**
  (`.gitignore`) et ne doivent jamais être publiés.
- Sans ces fichiers, l'application démarre avec une base vide (schéma seulement).
- Pour recharger d'autres données : vider la base, remplacer les fichiers, reconstruire et relancer.
- `beforeMigrate.sql` (versionné) force le jeu de caractères utf8mb4 de la base avant la création des tables : indispensable
  pour l'arabe sur un serveur MySQL dont le jeu de caractères par défaut n'est pas utf8mb4.
