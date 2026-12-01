# Déploiement sur une machine Ubuntu (172.16.20.42)

Cible : https://statistiques.entraide.ma/ (interface) et https://statistiques.entraide.ma/api/ (API). Un seul point d'entrée : Nginx
(conteneur `proxy`) sert l'interface et relaie `/api/` vers le backend. Seuls les ports 80 et 443 sont publiés.
La base MySQL est externe (172.16.20.111) ; ses identifiants ne sont que dans `.env` sur la machine.

## 0. Prérequis à vérifier avant

| Point | Détail |
|---|---|
| DNS | `statistiques.entraide.ma` doit pointer vers 172.16.20.42 (ou vers le reverse proxy / pare-feu de l'entreprise qui y renvoie). |
| Réseau | La machine 172.16.20.42 doit joindre `172.16.20.111:3306` (règle de pare-feu à ouvrir côté base si besoin). Test : `nc -zv 172.16.20.111 3306`. |
| Internet | Pour construire les images : accès à Docker Hub, Maven Central et npm (sinon, utiliser un miroir de l'entreprise). |
| Certificat | Certificat du domaine : `fullchain.pem` (certificat + chaîne) et `privkey.pem`. |
| Données | Les deux fichiers `V7_1__donnees_initiales.sql` et `V7_2__statistiques_initiales.sql` (non versionnés). |
| Ressources | 2 vCPU, 4 Go de RAM conseillés (un fichier d'échange est créé si moins), 10 Go de disque. |

## 1. Préparer la machine (une fois)

```bash
scp deploy/installer-ubuntu.sh utilisateur@172.16.20.42:~
ssh utilisateur@172.16.20.42
sudo bash installer-ubuntu.sh
exit      # puis se reconnecter pour activer le groupe docker
```

Installe Docker, active le pare-feu (SSH, 80, 443), les mises à jour de sécurité et crée `/opt/entraide`.

## 2. Récupérer le code

```bash
cd /opt/entraide
git clone https://github.com/BourasIsmail/intrastats.git .
```

## 3. Configurer `.env`

```bash
cp .env.example .env
nano .env
```

À renseigner : `DB_URL` (hôte `172.16.20.111`, base `entraide_intra_db`), `DB_USER`, `DB_PASSWORD`, `APP_JWT_SECRET`
(`openssl rand -base64 48`), et laisser `APP_COOKIE_SECURE=true`, `NGINX_MODE=https`, `HTTP_PORT=80`, `HTTPS_PORT=443`.
`chmod 600 .env`. Ce fichier ne doit jamais être commité.

## 4. Certificat

Copier `fullchain.pem` et `privkey.pem` dans `/opt/entraide/certs/` (`chmod 600 certs/privkey.pem`).
Pour un simple essai : `bash deploy/certificat-autosigne.sh` (avertissement navigateur ; ne pas le garder en production).

**Si le HTTPS est terminé par un autre équipement** (reverse proxy ou pare-feu d'entreprise) : mettre `NGINX_MODE=http` et
`HTTPS_PORT` est alors inutilisé ; l'équipement doit transmettre `X-Forwarded-For` et `X-Forwarded-Proto: https`
(sinon le cookie de session sécurisé ne sera pas accepté).

**Si l'équipement amont envoie `/` vers le port 80 et `/api/` vers le port 8080** (cas de statistiques.entraide.ma) :
le mode `NGINX_MODE=http` écoute aussi sur le port 8080 (`API_PORT`) et applique les mêmes règles qu'au port 80.
Si l'équipement retire le préfixe `/api` (l'API reçoit `/auth/me`), le port 8080 le rétablit ; un chemin déjà préfixé reste inchangé. Le pare-feu de la machine doit
laisser passer le port 8080 depuis l'équipement : `sudo ufw allow from <IP-équipement> to any port 8080 proto tcp`.
Une seule cible `:80` pour tous les chemins reste plus simple si l'équipement le permet.

## 5. Données initiales

Copier les deux fichiers SQL dans `/opt/entraide/backend/src/main/resources/db/donnees/` **avant** la construction des images
(ils sont intégrés à l'image du backend et appliqués par Flyway au premier démarrage, 30 à 80 s sur une base vide).
Si la base contient déjà ces données, ne rien copier.

## 6. Lancer

```bash
cd /opt/entraide
docker compose up --build -d
docker compose logs api -f --tail 30     # attendre « Started IntranetApplication »
bash deploy/verifier-deploiement.sh
```

Le premier démarrage peut durer plusieurs minutes (construction + migrations). Ouvrir ensuite https://statistiques.entraide.ma/.

## 7. Exploitation

| Action | Commande |
|---|---|
| Mettre à jour | `bash deploy/mettre-a-jour.sh` |
| Journaux | `docker compose logs -f api` (rotation 10 Mo × 5 déjà configurée) |
| Redémarrer | `docker compose restart` |
| Renouveler le certificat | remplacer les fichiers de `certs/` puis `docker compose restart proxy` |
| Sauvegarde | sur le serveur MySQL (`mysqldump entraide_intra_db`) ; la machine applicative ne stocke rien |

## 8. Dépannage

- `UnknownHostException` / `Communications link failure` : `DB_URL` incorrect ou base inaccessible depuis la machine.
- Connexion impossible alors que la page s'affiche : cookie `Secure` sans HTTPS de bout en bout (`APP_COOKIE_SECURE=true` exige HTTPS côté navigateur) ; en HTTP d'essai, mettre `APP_COOKIE_SECURE=false`.
- 502 juste après le lancement : l'API charge les données ; attendre la fin des migrations.
- Nginx ne démarre pas : vérifier la présence de `certs/fullchain.pem` et `certs/privkey.pem`.
- 429 à la connexion : limite de débit (20 requêtes/minute par IP) ; attendre une minute.
