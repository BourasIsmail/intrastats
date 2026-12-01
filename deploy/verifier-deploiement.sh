#!/usr/bin/env bash
# Contrôle rapide d'un déploiement, à lancer sur la machine, dans /opt/entraide :   bash deploy/verifier-deploiement.sh [nom-de-domaine]
set -uo pipefail
cd "$(dirname "$0")/.."
DOMAINE="${1:-statistiques.entraide.ma}"
echec=0
ok()  { printf '  OK     %s\n' "$1"; }
ko()  { printf '  ECHEC  %s\n' "$1"; echec=1; }

echo "1) Conteneurs"
for s in api web proxy; do
  etat=$(docker compose ps --format '{{.Service}} {{.State}}' | awk -v s="$s" '$1==s {print $2}')
  [[ "$etat" == "running" ]] && ok "$s démarré" || ko "$s : ${etat:-absent}"
done
docker compose logs api --tail 200 2>/dev/null | grep -q "Started IntranetApplication" && ok "l'API a fini de démarrer (base atteinte, migrations appliquées)" || ko "l'API n'a pas fini de démarrer : docker compose logs api --tail 50"

echo "2) Accès"
code=$(curl -ks -o /dev/null -w '%{http_code}' --resolve "$DOMAINE:443:127.0.0.1" "https://$DOMAINE/")
[[ "$code" == "200" ]] && ok "https://$DOMAINE/ répond 200" || ko "https://$DOMAINE/ répond $code"
code=$(curl -ks -o /dev/null -w '%{http_code}' --resolve "$DOMAINE:443:127.0.0.1" "https://$DOMAINE/api/auth/me")
[[ "$code" == "401" ]] && ok "https://$DOMAINE/api/ joint (401 sans connexion : attendu)" || ko "/api/auth/me répond $code (401 attendu)"
code=$(curl -s -o /dev/null -w '%{http_code}' --resolve "$DOMAINE:80:127.0.0.1" "http://$DOMAINE/")
[[ "$code" == "301" ]] && ok "HTTP redirigé vers HTTPS" || ko "HTTP répond $code (301 attendu)"
for u in /actuator/health /swagger-ui/index.html; do
  code=$(curl -ks -o /dev/null -w '%{http_code}' --resolve "$DOMAINE:443:127.0.0.1" "https://$DOMAINE$u")
  [[ "$code" == "404" ]] && ok "$u non exposé" || ko "$u répond $code (404 attendu)"
done
en_tetes=$(curl -ksI --resolve "$DOMAINE:443:127.0.0.1" "https://$DOMAINE/")
echo "$en_tetes" | grep -qi '^strict-transport-security' && ok "HSTS présent" || ko "HSTS absent"

echo
[[ $echec -eq 0 ]] && echo "→ Déploiement conforme." || { echo "→ Des points sont à corriger (voir ci-dessus)."; exit 1; }
