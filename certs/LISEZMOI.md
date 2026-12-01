# Certificat HTTPS

Placez ici, avant de lancer l'application en mode `NGINX_MODE=https` :

- `fullchain.pem` : le certificat de `statistiques.entraide.ma` suivi des certificats intermédiaires ;
- `privkey.pem` : la clé privée correspondante.

Ces fichiers ne sont **pas versionnés** (`.gitignore`) : la clé privée ne doit jamais quitter la machine.
Pour un essai sans certificat de l'entreprise : `deploy/certificat-autosigne.sh` (le navigateur affichera un avertissement).
