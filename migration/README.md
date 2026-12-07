# Migration de l'ancienne base

Scripts SQL qui reprennent l'ancienne base (`locaux`, `centres`, `regions_nv`, `provinces`, `delegations`, `structures`, `communes`, `activites`,
`activite_centre`, `personnel`, `users`, et en option `periodicites` et `statistiques`) dans le nouveau schéma. Rien n'est modifié dans l'ancienne base.

## Avec Docker (Windows, PowerShell) : importer vos exports et migrer

Ces scripts tournent dans le conteneur MySQL de `docker-compose.local.yml` (base locale jetable, servant seulement à préparer les fichiers de données) : lancez d'abord `docker compose -f docker-compose.local.yml up --build -d`.

Mettez les exports `.sql` (provinces, regions_nv, delegations, structures, communes, users, locaux, centres, activites, activite_centre, personnel) dans un dossier, puis, depuis la racine du projet :

```powershell
docker compose -f docker-compose.local.yml exec db rm -rf /dumps /migration
docker compose -f docker-compose.local.yml cp C:\Users\hp\Desktop\dumps db:/dumps
docker compose -f docker-compose.local.yml cp migration db:/migration
docker compose -f docker-compose.local.yml exec db bash /migration/importer.sh
```

`importer.sh` recrée la base temporaire `entraide_old`, y charge les fichiers, vérifie que les 11 tables sont présentes (sinon il s'arrête en les nommant), puis lance `migrate.sh --reset` sur la base `entraide`. Ajoutez `--avec-statistiques` à la fin de la dernière commande pour reprendre aussi périodes et statistiques.

### Générer le fichier de données initiales (chargé automatiquement au premier démarrage)

Après `importer.sh` (base `entraide` migrée), exportez-la en un fichier SQL que l'application chargera toute seule sur une base vide :

```powershell
docker compose -f docker-compose.local.yml exec db bash /migration/exporter_donnees.sh entraide
docker compose -f docker-compose.local.yml cp db:/tmp/V7_1__donnees_initiales.sql backend/src/main/resources/db/donnees/
```

Puis `docker compose down -v` et `docker compose up --build` : Flyway exécute le fichier une seule fois (version 7.1).

**Avec l'historique des statistiques** : mettez aussi `periodicites.sql` et `statistiques.sql` dans le dossier d'exports, lancez `importer.sh` avec `--avec-statistiques` (il vérifie la présence de ces deux tables), puis exportez le second fichier :

```powershell
docker compose -f docker-compose.local.yml exec db bash /migration/importer.sh /dumps --avec-statistiques
docker compose -f docker-compose.local.yml exec db bash /migration/exporter_donnees.sh entraide /tmp/V7_2__statistiques_initiales.sql --statistiques
docker compose -f docker-compose.local.yml cp db:/tmp/V7_2__statistiques_initiales.sql backend/src/main/resources/db/donnees/
```

Sur l'export examiné : 165 périodes (164 clôturées, septembre 2026 ouverte), 627 772 statistiques migrées, 15 586 lignes écartées car leur centre ou leur activité n'est pas migré, et les totaux de bénéficiaires de chacune des 148 périodes sont identiques entre l'ancienne et la nouvelle base. Le fichier contient des données personnelles : il est exclu de Git.

### Vérifier que les données sont bien migrées

```powershell
docker compose -f docker-compose.local.yml exec db rm -rf /migration
docker compose -f docker-compose.local.yml cp migration db:/migration
docker compose -f docker-compose.local.yml exec db bash /migration/verifier.sh
```

Le script compte les lignes de chaque table (avec les valeurs attendues pour les exports fournis), contrôle la cohérence (provinces sans région, centres sans province, comptes sans périmètre...), affiche la répartition par rôle et par région, et l'historique Flyway. Il se termine par « Tout est conforme » ou liste les écarts.

## Procédure

1. **Sauvegarder** l'ancienne base (`mysqldump`) et la restaurer sur le serveur MySQL 8 de migration, par exemple sous le nom `entraide_intranet_db`.
2. **Créer le nouveau schéma vide** : démarrer l'application une fois SANS le profil `dev` (Flyway crée les tables), puis l'arrêter.
3. **Lancer la migration** :
   ```bash
   cd migration
   ./migrate.sh entraide_intranet_db entraide --reset -- -uroot -p
   ```
   `--reset` vide d'abord le nouveau schéma. Sans lui, le script refuse de tourner si le nouveau schéma contient déjà des données.
   Les périodes et statistiques ne sont **pas** migrées par défaut (l'application démarre sans historique) ; ajouter `--avec-statistiques` pour les reprendre (`01b_statistiques.sql`).
4. **Lire les contrôles** affichés à la fin :
   - comptages ancien / nouveau / écartés, tous à `OK` ;
   - avec `--avec-statistiques` : totaux de bénéficiaires par période, identiques, à `OK` ;
   - anomalies par catégorie (table `migration_rapport`) ;
   - comptes sans périmètre : la liste doit être vide.
5. **Traiter le rapport** : `SELECT * FROM migration_rapport WHERE categorie = '…'` donne le détail de chaque anomalie.
6. Démarrer l'application, se connecter avec un compte migré (le mot de passe reste le même).
7. Quand tout est validé : `DROP TABLE migration_rapport;`.

## Ce que fait la migration

| Ancienne table | Reprise |
|---|---|
| `regions_nv`, `provinces`, `delegations`, `communes` | Régions = table `regions_nv` (12 régions). Chaque province prend sa **région** (`delegations.id_region_nv`) et son **nom arabe** (`delegations.delegation_ar`) dans la table `delegations`, liée par `provinces.id_delegation`. Identifiants conservés. Doublons d'identifiant écartés, communes sans province ou sans nom listées. Coordonnées à 0 ou hors bornes remplacées par `NULL`. Code ArcGIS en double non repris. |
| `locaux` + `centres` | Seuls les locaux qui ont une ligne dans `centres` sont repris (les autres sont listés). Codes vides ou en double corrigés (`C-<id>`, `<code>-<id>`). Dates `0000-00-00` deviennent `NULL`. Coordonnées : `latitude/longitude`, sinon `latitu/longit`. Foncier et équipements dans leurs tables. |
| `activites` | Hiérarchie reconstruite à partir des textes (`programme`, `axe`, `categorie2`) ; valeurs vides = « Non classé ». |
| `activite_centre` | Une ligne par (centre, activité), la plus récente. **L'état (Ouvert / Fermé) fait foi** : fermé sans date valide → date de saisie ; ouvert → pas de date de cessation ; `2222-12-31` devient `NULL`. Reprend responsable (`id_responsable` → `personnel`), superficie, gestion (Entraide Nationale, Association, Cogestion ; autre valeur → « Autre » avec le texte d'origine), association et date de convention. `salle1..6` deviennent des lignes `salle`. |
| `personnel` | Identifiants conservés. Province = celle du centre (`id_local`), sinon celle dont la structure est la délégation (`id_structure`) ; sans province ou sans nom : non migré et listé. Dates invalides → `NULL`, enfants bornés à 30. Non repris : `som`, `verif`, `verif1`, `prov`, `id_str2`, `id_activite`. |
| `periodicites` (option) | Périodes invalides écartées, doublons (année, mois) fusionnés. **Une seule période reste ouverte** (la plus récente). |
| `statistiques` (option) | Rattachées par (centre, activité, période). Lignes `test = 1` écartées. Valeurs hors bornes reprises mais listées. Etat du centre converti. |
| (déduit) | `saisie_province` : `VALIDE` pour les périodes clôturées (historique), `BROUILLON` pour la période ouverte. |
| `users` | Rôle et périmètre déduits de la structure de rattachement (voir ci-dessous). Mot de passe repris au format `{mysql}` : remplacé par bcrypt à la première connexion. |

### Régions des provinces

`provinces.id_region` est vide ou suit l'ancien découpage ; il n'est pas utilisé. La table `delegations` (une ligne par province, `id` = `provinces.id_delegation`) donne la région du nouveau découpage (`id_region_nv`) et le nom arabe. Sur l'export examiné, les 82 provinces ont une délégation et une région valides ; le résultat a été confronté à une liste établie à la main d'après le découpage de 2015 : 82 concordances sur 82. Une province sans délégation valide n'est pas migrée et est listée (`province_sans_region`).

### Utilisateurs : règles de déduction

- `type` contenant « admin », ou structure de type `message_admin` (comptes `admin` et `webadmin`) → **ADMIN** ;
- sinon `id_structure` = `provinces.id_delegation` d'une province → **PROVINCIAL** de cette province ;
- sinon `id_structure` = `regions_nv.id_coordination` d'une région → **REGIONAL** de cette région ;
- sinon (services centraux, divisions, direction, inspection...) : compte **non migré**, listé dans le rapport (à créer à la main dans l'application avec le rôle voulu).

Les comptes qui partagent le même mot de passe (par exemple un mot de passe par défaut) sont marqués « mot de passe
temporaire » : l'application leur demande de le changer.

## À confirmer sur vos données réelles

Ces points sont des hypothèses faites faute d'avoir vu les données :

1. `periodicites.etat = 1` : période encore ouverte à la saisie. Plusieurs périodes le sont à la fois dans l'ancienne base (janvier à septembre 2026) : seule la plus récente reste ouverte, les autres sont clôturées.
2. `nb_pers_part` = agents des associations et `nb_pers_prom` = agents autre département.
3. La valeur « admin » dans `users.type` (sinon aucun compte ADMIN n'est reconnu : en créer un dans l'application).
4. Le lien `users.id_structure` → `provinces.id_delegation` / `regions.id_coordination`.
5. Les locaux migrés sont ceux présents dans `centres`, plus ceux de catégorie « centre » qui n'y ont pas de ligne (2 sur l'export examiné : type et nom arabe vides) ; les autres (sièges, délégations) sont exclus.
6. `activite_centre.id_responsable` désigne un `personnel.id` (vérifié sur un extrait réel : 80 % des valeurs existent dans l'extrait de `personnel` fourni).

### Constats sur un extrait réel (tables `locaux`, `centres`, `activites`, `activite_centre`, `personnel`)

Essai fait avec les vrais exports de `regions_nv`, `provinces`, `structures`, `communes`, `locaux`, `centres`, `activites`, `activite_centre` et `personnel` (les tables `users`, `periodicites` et `statistiques` n'avaient pas été fournies). Durée : environ 1,5 s.

- 12 régions, 82 provinces (toutes avec leur nom arabe) et 2 028 communes migrées (26 communes sans nom et 5 sans province écartées).
- Comptes : 165 PROVINCIAL (les 82 provinces ont au moins un compte, la plupart en ont deux : `xxx` et `xxx2`), 2 ADMIN, 1 REGIONAL (`coord_marrakech`) ; 66 comptes non migrés (services centraux sans province, un identifiant en double, un mot de passe corrompu). 11 comptes partagent un mot de passe : changement forcé à la première connexion.
- 266 agents sans province (structures centrales, sans centre) ou sans nom ne sont pas migrés.
- `centres` contient 437 lignes sans `locaux` correspondant (ni nom, ni province) : non migrées, listées (`centre_sans_local`).
- 143 locaux ont `id_province = 0`. Leur province est déduite : de leur commune pour 111 d'entre eux, de la délégation qui les supervise (`id_str_superv` → `provinces.id_delegation`, seulement si cette délégation ne couvre qu'une province) pour les 32 autres. Chaque déduction est signalée au rapport (`centre_province_deduite`). Le local rattaché à la structure (`structures.id_local`) n'est pas utilisé : il pointe souvent vers un centre sans rapport. Au total 6 010 centres migrés, soit tous les locaux (5 865 lors du premier chargement).
- `locaux.code` n'est pas un code unique : 3 243 valeurs vides, beaucoup de doublons, des valeurs comme `100000` ou `0`. Presque tous les centres reçoivent donc un code généré (`C-<id>`). Il faut décider de quoi faire de ce champ.
- Dans `activite_centre.etat`, « Fermé » apparaît sous les formes `Ferme`, `Ferm&eacute;` (tronqué en `Ferm&ea`), `Fermer` : toutes reconnues par le préfixe `ferm`.
- Quelques incohérences état / date de cessation sont corrigées et comptées dans le rapport (`activite_fermee_sans_date`, `activite_ouverte_avec_date`, `date_ouverture_inconnue`, `convention_sans_association`).

## Test

`test/run_test.sh` rejoue toute la migration sur une copie **synthétique** de l'ancienne base (schéma reconstruit d'après les
`DESCRIBE`, avec des anomalies volontaires) et vérifie les résultats attendus. Il crée et supprime deux bases jetables :

```bash
cd migration/test
./run_test.sh -uroot -p
```

## Corriger la migration alors que les données sont déjà chargées : fichier de complément

Flyway n'accepte ni qu'on modifie un fichier de données déjà appliqué (`V7_1`, `V7_2`), ni qu'on le rejoue. Quand la migration est corrigée
(ex. centres manquants récupérés), on produit un fichier de **complément** qui ne contient que les ajouts, à poser à côté des premiers
(`V7_3__centres_manquants.sql`) ; il s'applique au prochain démarrage de l'application :

```bash
# 1. base « avant » : le schéma chargé avec les fichiers déjà déployés (V7_1 puis V7_2)
# 2. base « après » : importer.sh --avec-statistiques avec la migration corrigée
bash migration/exporter_complement.sh BASE_AVANT BASE_APRES V7_3__centres_manquants.sql
```

Le complément ne fait que des ajouts (`INSERT IGNORE`) ; les identifiants des activités de centre et des statistiques sont retrouvés par clé
naturelle (centre + activité, période). Il peut être rejoué sans doublon, et appliqué que `V7_1`/`V7_2` aient été générés avant ou après la
correction. Sur l'export examiné : 145 centres, 177 activités de centre et 10 127 statistiques en plus ; les totaux de bénéficiaires
de chacune des 165 périodes sont identiques à ceux d'une migration complète.
