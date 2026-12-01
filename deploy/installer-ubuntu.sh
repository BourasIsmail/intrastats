#!/usr/bin/env bash
# Prépare une machine Ubuntu vierge pour héberger l'application : Docker, pare-feu, mises à jour de sécurité, dossier /opt/entraide.
# À lancer une seule fois, avec sudo :   sudo bash installer-ubuntu.sh
# Idempotent : on peut le relancer sans risque.
set -euo pipefail

if [[ $EUID -ne 0 ]]; then
  echo "Lancez ce script avec sudo : sudo bash $0" >&2
  exit 1
fi
. /etc/os-release
if [[ "${ID:-}" != "ubuntu" ]]; then
  echo "Ce script est prévu pour Ubuntu (système détecté : ${PRETTY_NAME:-inconnu})." >&2
  exit 1
fi
UTILISATEUR="${SUDO_USER:-root}"
export DEBIAN_FRONTEND=noninteractive

echo "→ Mise à jour du système et outils de base"
apt-get update -y
apt-get upgrade -y
apt-get install -y ca-certificates curl gnupg git ufw openssl unattended-upgrades

echo "→ Docker et Docker Compose"
if command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1; then
  echo "   déjà installés : $(docker --version)"
else
  install -m 0755 -d /etc/apt/keyrings
  if curl -fsSL --max-time 30 https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc; then
    chmod a+r /etc/apt/keyrings/docker.asc
    echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu ${VERSION_CODENAME} stable" \
      > /etc/apt/sources.list.d/docker.list
    apt-get update -y
    apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
  else
    echo "   dépôt Docker injoignable : installation depuis les paquets Ubuntu"
    apt-get install -y docker.io docker-compose-v2
  fi
fi
systemctl enable --now docker
if [[ "$UTILISATEUR" != "root" ]]; then
  usermod -aG docker "$UTILISATEUR"
fi

echo "→ Heure synchronisée (les jetons de connexion en dépendent)"
timedatectl set-ntp true || true

echo "→ Mémoire d'échange (la construction des images demande environ 3 Go)"
RAM_MO=$(awk '/MemTotal/ {print int($2/1024)}' /proc/meminfo)
if [[ "$RAM_MO" -lt 3500 ]] && ! swapon --show | grep -q .; then
  echo "   ${RAM_MO} Mo de RAM seulement : création d'un fichier d'échange de 2 Go"
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

echo "→ Pare-feu : SSH, HTTP (80) et HTTPS (443) seulement"
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw --force enable
# Remarque : Docker contourne UFW pour les ports qu'il publie ; seuls 80 et 443 sont publiés (voir docker-compose.yml).

echo "→ Mises à jour de sécurité automatiques"
dpkg-reconfigure -f noninteractive unattended-upgrades

echo "→ Dossier de l'application : /opt/entraide"
install -d -o "$UTILISATEUR" -g "$UTILISATEUR" /opt/entraide

cat <<FIN

Machine prête.
  - Reconnectez-vous en SSH pour que le groupe « docker » soit pris en compte (ou : newgrp docker).
  - Suite : docs/deploiement.md (récupérer le code dans /opt/entraide, créer .env, déposer le certificat et les données, lancer).
FIN
