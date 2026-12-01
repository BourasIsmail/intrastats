#!/usr/bin/env bash
# Exporte les données de la base migrée (nouveau schéma) dans un fichier SQL que l'application charge automatiquement
# au premier démarrage (voir backend/src/main/resources/db/donnees/LISEZMOI.md). Les périodes, statistiques et le journal ne sont pas exportés.
#
# À exécuter dans le conteneur MySQL, après importer.sh :
#   docker compose -f docker-compose.local.yml exec db bash /migration/exporter_donnees.sh [base] [fichier]
# Avec --statistiques en 3e argument : exporte à la place les périodes, saisies et statistiques (V<N>_2__statistiques_initiales.sql,
# à placer à côté du premier ; il suppose que V<N>_1 a été chargé avant).
#
# <N> est la dernière version du schéma de la base exportée (lue dans flyway_schema_history, ou imposée par SCHEMA_VERSION).
# Le fichier s'exécute juste après la migration N et avant la N+1 : ses colonnes correspondent donc exactement au schéma N.
set -euo pipefail

NEW="${1:-${NEW_DB:-entraide}}"
MODE="${3:-donnees}"

CRED=(-uroot)
[[ -n "${MYSQL_ROOT_PASSWORD:-}" ]] && CRED+=("-p${MYSQL_ROOT_PASSWORD}")

VERSION="${SCHEMA_VERSION:-$(mysql "${CRED[@]}" -N -e "SELECT MAX(CAST(version AS UNSIGNED)) FROM \`$NEW\`.flyway_schema_history WHERE version REGEXP '^[0-9]+\$' AND CAST(version AS UNSIGNED) < 100" 2>/dev/null || true)}"
if [[ -z "$VERSION" || "$VERSION" == "NULL" ]]; then
  echo "Version du schéma introuvable (pas de flyway_schema_history) : indiquez-la avec SCHEMA_VERSION=7 par exemple." >&2
  exit 1
fi
if [[ "$MODE" == "--statistiques" ]]; then
  OUT="${2:-/tmp/V${VERSION}_2__statistiques_initiales.sql}"
else
  OUT="${2:-/tmp/V${VERSION}_1__donnees_initiales.sql}"
fi

# Ordre imposé par les clés étrangères.
if [[ "$MODE" == "--statistiques" ]]; then
  TABLES=(periode saisie_province statistique)
else
  TABLES=(region province commune centre centre_foncier centre_equipement programme axe activite_categorie activite
          personnel centre_activite salle utilisateur)
fi

{
  echo "-- Données reprises de l'ancienne base (${TABLES[*]}). Généré par migration/exporter_donnees.sh le $(date +%F)."
  echo "-- Fichier contenant des données personnelles : ne pas le publier."
  mysqldump "${CRED[@]}" --no-create-info --skip-triggers --skip-add-locks --skip-disable-keys --skip-comments \
            --complete-insert --no-tablespaces --default-character-set=utf8mb4 --set-gtid-purged=OFF "$NEW" "${TABLES[@]}" 2> >(grep -v "Using a password" >&2)
} > "$OUT"

echo "Fichier créé : $OUT ($(du -h "$OUT" | cut -f1))"
for t in "${TABLES[@]}"; do
  printf '   %-18s %s lignes\n' "$t" "$(mysql "${CRED[@]}" -N -e "SELECT COUNT(*) FROM \`$NEW\`.\`$t\`" 2>/dev/null)"
done
