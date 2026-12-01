#!/usr/bin/env bash
# Met l'application à jour : récupère le dernier code, reconstruit les images, relance sans toucher à la base.
# Usage (sur la machine, dans /opt/entraide) :   bash deploy/mettre-a-jour.sh
set -euo pipefail
cd "$(dirname "$0")/.."
git pull --ff-only
docker compose build
docker compose up -d --remove-orphans
docker image prune -f >/dev/null
docker compose ps
echo "Suivre le démarrage : docker compose logs api -f --tail 30"
