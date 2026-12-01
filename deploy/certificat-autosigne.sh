#!/usr/bin/env bash
# Génère un certificat AUTO-SIGNÉ dans certs/ pour un essai (le navigateur affichera un avertissement).
# En production, utilisez le certificat de l'entreprise (certs/fullchain.pem et certs/privkey.pem).
# Usage :  bash deploy/certificat-autosigne.sh [nom-de-domaine] [adresse-ip]
set -euo pipefail
cd "$(dirname "$0")/.."
DOMAINE="${1:-statistiques.entraide.ma}"
IP="${2:-172.16.20.42}"
mkdir -p certs
if [[ -e certs/privkey.pem ]]; then
  echo "certs/privkey.pem existe déjà : rien n'est écrasé." >&2
  exit 1
fi
openssl req -x509 -newkey rsa:2048 -nodes -days 90 \
  -keyout certs/privkey.pem -out certs/fullchain.pem \
  -subj "/CN=${DOMAINE}" -addext "subjectAltName=DNS:${DOMAINE},IP:${IP}"
chmod 600 certs/privkey.pem
echo "Certificat auto-signé créé dans certs/ (valable 90 jours) pour ${DOMAINE} et ${IP}."
echo "N'activez pas HSTS durablement avec ce certificat : remplacez-le par celui de l'entreprise avant l'ouverture."
