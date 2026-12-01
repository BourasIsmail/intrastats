# Entraide Intranet : refonte

Intranet de gestion des centres, des activités et des statistiques mensuelles.
Cette version remplace l'ancienne application (PHP/MySQL) avec un modèle de données assaini.

| Couche | Technologie |
|---|---|
| Backend | Java 21, Spring Boot 3.4, Spring Data JPA, Spring Security (JWT en cookie HttpOnly), Flyway |
| Frontend | Next.js 15 (App Router), React 19, TypeScript |
| Base de données | MySQL 8.4 |
| Déploiement | Docker + Docker Compose, Nginx en reverse proxy |

## Démarrage rapide (Docker, base MySQL externe)

```bash
cp .env.example .env        # puis renseignez DB_URL, DB_USER, DB_PASSWORD et APP_JWT_SECRET
docker compose up --build -d
```

L'application se connecte à la base MySQL **externe** décrite dans `.env` (le fichier `.env` n'est jamais versionné : c'est là,
et nulle part ailleurs, que se trouvent l'adresse et le mot de passe de la base). Exemple de `DB_URL` :
`jdbc:mysql://HOTE:3306/entraide_intra_db?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true`.
Gardez `useUnicode=true&characterEncoding=utf8` : sans eux l'arabe peut être abîmé.

Pour une base MySQL dans Docker (essais, développement) : `docker compose -f docker-compose.local.yml up --build -d`.

En production, l'application est servie en HTTPS sur https://statistiques.entraide.ma (API sous `/api/`) : voir [docs/deploiement.md](docs/deploiement.md).
Pour un essai sans certificat, mettez `NGINX_MODE=http` et `HTTP_PORT=8080` dans `.env` (http://localhost:8080) ;
la variante locale `docker-compose.local.yml` sert toujours en HTTP sur le port 8080.

Pour essayer avec des données d'exemple (jamais en production), mettez `SPRING_PROFILES_ACTIVE=dev` dans `.env` :

| Compte | Mot de passe | Rôle |
|---|---|---|
| `admin` | `admin2026` | ADMIN |
| `prov.sale` | `prov2026` | PROVINCIAL (Salé) |
| `prov.kenitra` | `prov2026` | PROVINCIAL (Kénitra) |
| `reg.rsk` | `reg2026` | REGIONAL (Rabat-Salé-Kénitra) |

Ces comptes sont dans l'**ancien format de mot de passe MySQL** exprès : à la première connexion, le hash est
remplacé par du bcrypt, sans que l'utilisateur change de mot de passe (voir `docs/conception.md`).

## Développement local

```bash
# Backend (nécessite une base MySQL ; sinon lancer les tests, qui utilisent H2)
cd backend
mvn test
mvn spring-boot:run -Dspring-boot.run.profiles=dev

# Frontend
cd frontend
npm install
npm run dev          # http://localhost:3000, relaie /api vers http://localhost:8080
npm test             # règles de validation
```

## Reprendre les données de l'ancienne base au premier démarrage

Les données migrées sont embarquées dans l'application comme des migrations Flyway, dans le dossier `backend/src/main/resources/db/donnees/` :

- `V7_1__donnees_initiales.sql` : centres, activités, personnel, comptes ;
- `V7_2__statistiques_initiales.sql` : périodes et 627 772 lignes de statistiques depuis 2012 (environ 50 Mo).

Au **premier démarrage sur une base vide**, Flyway crée les tables (`V1` à `V7`) puis exécute ces deux fichiers, une seule fois ; ils s'arrêtent
là aux démarrages suivants. Le premier démarrage dure de quelques dizaines de secondes à quelques minutes selon le réseau vers la base.

```bash
# copier les deux fichiers dans backend/src/main/resources/db/donnees/ , puis :
docker compose up --build -d
```

- Ces fichiers contiennent des données personnelles (CIN, adresses) et des mots de passe chiffrés : ils sont **exclus de Git** (`.gitignore`) et
  restent donc sur la machine où l'on construit l'image. Ils sont **dans l'image** construite : ne publiez pas cette image.
- Sans ces fichiers, l'application démarre avec une base vide (schéma seulement).
- La base doit être **vide** au premier démarrage (ou ne pas exister : `createDatabaseIfNotExist=true`). Pour tout recharger : supprimer la base, reconstruire, relancer.
- `beforeMigrate.sql` (versionné) force le jeu de caractères utf8mb4 de la base avant la création des tables, même si le serveur MySQL est en latin1.
- Les fichiers se génèrent avec `migration/importer.sh` puis `migration/exporter_donnees.sh` (voir `migration/README.md`).

## Rôles et droits

| Rôle | Peut faire |
|---|---|
| **ADMIN** | Créer, clôturer et rouvrir les périodes ; gérer les utilisateurs ; gérer les centres (fermeture et réouverture), le **personnel** et le **catalogue des activités** ; ouvrir **plusieurs périodes** à la fois ; **vérifier** les saisies (valider, ou renvoyer pour correction, même une saisie déjà validée) ; tout consulter et exporter |
| **PROVINCIAL** | Gérer les centres et leurs activités de **sa province**, dont la **fermeture d'un centre** (seul l'admin le rouvre) ; **pas d'accès au personnel** (réservé à l'admin) ; saisir et soumettre ses statistiques sur la période ouverte ; consulter ses périodes passées |
| **REGIONAL** | Consulter et exporter les statistiques et les centres des provinces de **sa région** (lecture seule ; pas d'accès au personnel : CIN, adresse, situation familiale) |

**Mon profil** (tous les rôles) : chacun modifie son propre nom et son adresse e-mail, et change son mot de passe (ancien mot de passe exigé, 10 caractères minimum, différent de l'ancien). L'identifiant, le matricule, le rôle et le périmètre restent réservés à l'administrateur. Tant qu'un mot de passe est temporaire (compte créé ou réinitialisé par l'admin, ou mot de passe partagé à la migration), l'utilisateur est renvoyé vers cette page et doit le changer avant d'utiliser l'application.

Les droits fins sont dans les tables `droit` et `role_droit` : on peut en ajouter sans toucher aux trois rôles.

## Cycle d'une saisie

`BROUILLON` → `SOUMIS` → `VALIDE`, ou `SOUMIS` → `A_CORRIGER` (renvoi par l'admin, motif obligatoire) → `SOUMIS`.
La saisie n'est possible que sur une période **ouverte** ; plusieurs périodes peuvent être ouvertes en même temps. Une période clôturée verrouille tout ; seul l'admin
peut la rouvrir. Devant une saisie soumise, l'admin choisit : **Valider** ou **Rejeter** (renvoi pour correction, motif obligatoire saisi dans une fenêtre). Il peut aussi rejeter une saisie déjà validée (la période doit être ouverte). Chaque décision est tracée dans `journal_audit`.

## Règles de validation (client et serveur)

- Sept indicateurs obligatoires à la soumission : entiers de 0 à 99 999. Le **total des bénéficiaires** (masculins + féminins) est calculé automatiquement, il n'est pas saisi.
- Si l'état du centre n'est pas « Actif » : motif d'au moins 5 caractères.
- Avertissement non bloquant : centre actif sans aucun bénéficiaire.
- À la vérification, un écart d'au moins 50 % et 5 unités par rapport au mois précédent est signalé.

Le navigateur applique les mêmes règles pour un retour immédiat (`frontend/src/lib/rules.ts`) ; **le serveur fait foi**
(`backend/.../statistique/Regles.java`).

## API (extrait)

| Méthode | Chemin | Rôle |
|---|---|---|
| POST | `/api/auth/login`, `/logout` · GET `/api/auth/me` | tous |
| GET/PUT | `/api/auth/profil` (nom, e-mail) · POST `/api/auth/mot-de-passe` | l'utilisateur connecté, sur son propre compte uniquement |
| GET/POST | `/api/periodes` · POST `/{id}/cloturer`, `/{id}/rouvrir` | lecture : tous ; écriture : ADMIN |
| GET | `/api/regions`, `/api/provinces`, `/api/communes` | selon le périmètre |
| GET/POST/PUT | `/api/centres`, `/api/centres/{id}` (identité, localisation, foncier, équipements) · POST `/{id}/activites` · PUT `/{id}/activites/{n}` (responsable, capacité, superficie, gestion, partenaire, convention) · POST `/{id}/activites/{n}/cesser` | lecture : tous ; écriture : ADMIN, PROVINCIAL (sa province) |
| POST | `/api/centres/{id}/fermer` (date, motif) | ADMIN, PROVINCIAL (sa province) |
| POST | `/api/centres/{id}/rouvrir` · `/{id}/activites/{n}/rouvrir` | ADMIN |
| GET | `/api/centres/{id}/responsables` (id et nom des agents actifs du centre) | ADMIN, PROVINCIAL (sa province) |
| GET | `/api/activites` (liste de choix, activités actives) | tous |
| GET/POST/PUT | `/api/personnel` (filtres `centreId`, `provinceId`, `q`, `actifSeulement`) | ADMIN |
| GET/POST/PUT | `/api/admin/activites` (catalogue) · GET `/categories` | ADMIN |
| GET | `/api/statistiques?periodeId&provinceId` | tableau (saisie, vérification ou consultation) |
| PUT | `/api/statistiques/lignes` · POST `/soumettre`, `/brouillon` | PROVINCIAL |
| POST | `/api/statistiques/valider`, `/renvoyer` | ADMIN |
| GET | `/api/saisies` · `/api/tableau-de-bord` | selon le périmètre |
| GET | `/api/statistiques/export.pdf` · `/export.xlsx` (`periodeId`, option `regionId` ou `provinceId`) | selon le périmètre : une section par province |
| GET | `/api/statistiques/extraction.xlsx` · `/extraction.pdf` (`du`, `au` = périodes de début et de fin, `mode` = `DETAIL` ou `CUMUL`, option `regionId` ou `provinceId`) | selon le périmètre ; le PDF est limité à 15 000 lignes |
| GET/POST/PUT | `/api/utilisateurs` · POST `/{id}/reinitialiser` | ADMIN |

La documentation interactive (Swagger) est disponible sur `/swagger-ui.html` avec le profil `dev` uniquement.

## Sécurité

- Jeton JWT dans un cookie `HttpOnly`, `SameSite=Strict`, `Secure` (réglé par `APP_COOKIE_SECURE`).
- Toute requête qui modifie des données doit porter l'en-tête `X-Requested-With` (défense CSRF supplémentaire).
- Mots de passe : bcrypt ; ancien format MySQL accepté uniquement en lecture, remplacé à la première connexion.
- 5 échecs de connexion en 15 minutes bloquent l'identifiant (en mémoire, instance unique).
- Le périmètre géographique est contrôlé côté serveur à chaque lecture et écriture.
- `APP_JWT_SECRET` est obligatoire (32 caractères minimum) et n'a aucune valeur par défaut en production.

## Migration de l'ancienne base

Les scripts et la procédure sont dans [`migration/`](migration/README.md) : import avec contrôles (comptages, totaux de
bénéficiaires par période), rapport d'anomalies et test automatisé sur une copie synthétique de l'ancienne base.

## Langues : français et arabe (RTL)

L'interface est bilingue. Le bouton de langue est dans le menu (et sur la page de connexion) ; le choix est mémorisé dans un
cookie et lu côté serveur, donc la page arrive déjà dans le bon sens (droite à gauche en arabe).

- Les textes sont dans `frontend/src/lib/i18n/fr.ts` (référence) et `ar.ts`. Un test vérifie que les deux fichiers ont exactement
  les mêmes clés et les mêmes paramètres, et qu'aucun texte arabe n'est resté en français.
- Les noms arabes des régions, provinces, communes, centres et activités s'affichent en arabe quand ils existent (sinon le français).
- Les chiffres restent latins (0-9), comme dans l'administration marocaine.
- **Les traductions arabes doivent être relues par un arabophone de l'institution**, surtout les termes métier (statuts, catégories
  de personnel). Les corrections se font dans `ar.ts` uniquement.
- Les messages d'erreur renvoyés par le serveur sont en français : en arabe, l'interface affiche un message général traduit et
  garde le message d'origine entre parenthèses.
- Les exports PDF et Excel restent en français (avec les noms arabes des centres en PDF).

## Reste à faire

- Indicateurs de pauvreté des régions, provinces et communes (module `territoire_indicateur`), mis de côté à votre demande.
- Gestion des droits fins depuis l'interface (aujourd'hui dans les tables `droit` et `role_droit`).
- Messages d'erreur du serveur et exports PDF / Excel en arabe.
- TLS : Nginx le gère (certificats dans `certs/`) ; si un autre équipement le termine, utiliser `NGINX_MODE=http`. Voir `docs/deploiement.md`.
- Premier `docker compose up` sur une machine avec Docker : les images n'ont pas pu être construites dans l'environnement de développement
  (les migrations, elles, ont été validées sur MySQL 8.0).

## Extraction par période

Dans la page Statistiques, le bouton **Extraction** ouvre une fenêtre : période de début, période de fin, périmètre (province affichée, région, tout le périmètre) et contenu :

- **Détail par mois** : une ligne par centre, activité et mois, avec le total des bénéficiaires calculé et le statut de la saisie ;
- **Cumul sur la plage** : une ligne par centre et activité, les valeurs mensuelles étant **additionnées** (avec le nombre de mois saisis). Attention : pour les effectifs d'agents, une somme de mois n'a pas de sens comme effectif ; divisez par le nombre de mois pour une moyenne.

Un seul mois en détail donne l'export habituel du tableau de saisie. L'Excel peut contenir jusqu'à 800 000 lignes, le PDF 15 000 : au-delà, choisissez une plage plus courte, une région ou une province, ou le mode cumul.

## Fermeture d'un centre

Un administrateur ou le provincial d'une province ferme un centre (date et motif obligatoires) : toutes ses activités ouvertes sont cessées à cette date, il disparaît de la saisie des mois suivants et on ne peut plus lui ajouter d'activité. **Seul l'administrateur peut le rouvrir**, ce qui rouvre aussi les activités cessées par la fermeture (pas celles cessées à la main auparavant, qu'il peut rouvrir une à une).
