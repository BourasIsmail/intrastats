#!/usr/bin/env bash
# Produit un fichier de COMPLÉMENT (V<N>_<k>__...sql) : seulement les centres, activités, statistiques... que la base « après »
# contient en plus de la base « avant ». Sert quand la migration a été corrigée alors que les données initiales sont déjà chargées
# sur le serveur (Flyway ne rejoue pas un fichier déjà appliqué, et ne tolère pas qu'on le modifie).
#
#   bash exporter_complement.sh BASE_AVANT BASE_APRES FICHIER_SORTIE
#
#   BASE_AVANT : le schéma chargé avec les fichiers de données déjà déployés (V7_1 + V7_2) ;
#   BASE_APRES : la base obtenue avec la migration corrigée (importer.sh --avec-statistiques).
#
# Le fichier ne contient que des ajouts (INSERT IGNORE), jamais de suppression ni de modification de l'existant, hormis le rattachement
# au centre du personnel qui n'en avait pas. Les identifiants des activités de centre et des statistiques sont retrouvés par leur
# clé naturelle (centre + activité, période), pas par leur numéro : le fichier s'applique donc sur n'importe quel état de la base.
# Il peut être rejoué sans doublon. Contient des données personnelles : à ne pas publier.
set -euo pipefail

if [[ $# -ne 3 ]]; then sed -n '2,15p' "$0"; exit 1; fi
AVANT="$1"; APRES="$2"; OUT="$3"
TMPDB="complement_tmp"
for n in "$AVANT" "$APRES"; do [[ "$n" =~ ^[A-Za-z0-9_]+$ ]] || { echo "Nom de base invalide : $n" >&2; exit 1; }; done

CRED=(-uroot)
[[ -n "${MYSQL_ROOT_PASSWORD:-}" ]] && CRED+=("-p${MYSQL_ROOT_PASSWORD}")
M=(mysql "${CRED[@]}" --default-character-set=utf8mb4)
Q() { "${M[@]}" -N -e "$1" 2> >(grep -v "Using a password" >&2); }

colonnes() { # colonnes d'une table de la base APRES, sans les identifiants listés en 2e argument (séparés par |)
  Q "SELECT GROUP_CONCAT(CONCAT('\`', COLUMN_NAME, '\`') ORDER BY ORDINAL_POSITION) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='$APRES' AND TABLE_NAME='$1' AND COLUMN_NAME NOT REGEXP '^($2)\$'"
}

Q "DROP DATABASE IF EXISTS $TMPDB; CREATE DATABASE $TMPDB CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"
NOUVEAUX="SELECT a.id FROM $APRES.centre a WHERE NOT EXISTS (SELECT 1 FROM $AVANT.centre b WHERE b.id = a.id)"
Q "CREATE TABLE $TMPDB.centre LIKE $APRES.centre;
   INSERT INTO $TMPDB.centre SELECT * FROM $APRES.centre WHERE id IN ($NOUVEAUX);
   -- un code déjà pris par un centre existant reçoit le suffixe -<id> (le centre existant, lui, ne change pas)
   UPDATE $TMPDB.centre c SET c.code = CONCAT(c.code, '-', c.id) WHERE EXISTS (SELECT 1 FROM $AVANT.centre b WHERE b.code = c.code);
   CREATE TABLE $TMPDB.centre_foncier LIKE $APRES.centre_foncier;
   INSERT INTO $TMPDB.centre_foncier SELECT * FROM $APRES.centre_foncier WHERE centre_id IN (SELECT id FROM $TMPDB.centre);
   CREATE TABLE $TMPDB.centre_equipement LIKE $APRES.centre_equipement;
   INSERT INTO $TMPDB.centre_equipement SELECT * FROM $APRES.centre_equipement WHERE centre_id IN (SELECT id FROM $TMPDB.centre);"

CA_COLS=$(colonnes centre_activite "id")
Q "CREATE TABLE $TMPDB.centre_activite AS SELECT $CA_COLS FROM $APRES.centre_activite a
   WHERE NOT EXISTS (SELECT 1 FROM $AVANT.centre_activite b WHERE b.centre_id = a.centre_id AND b.activite_id = a.activite_id)"

ST_COLS=$(colonnes statistique "id|centre_activite_id")
Q "CREATE TABLE $TMPDB.tmp_complement_statistique AS SELECT ca.centre_id, ca.activite_id, $(echo "$ST_COLS" | sed 's/`\([a-z_]*\)`/s.`\1`/g') FROM $APRES.statistique s
   JOIN $APRES.centre_activite ca ON ca.id = s.centre_activite_id
   WHERE NOT EXISTS (SELECT 1 FROM $AVANT.centre_activite b WHERE b.centre_id = ca.centre_id AND b.activite_id = ca.activite_id)"

DUMP=(mysqldump "${CRED[@]}" --no-tablespaces --skip-triggers --skip-add-locks --skip-disable-keys --skip-comments
      --complete-insert --default-character-set=utf8mb4 --set-gtid-purged=OFF)
{
  echo "-- Complément de données : centres (et leurs activités, statistiques) absents du premier chargement."
  echo "-- Généré par migration/exporter_complement.sh le $(date +%F). Ajouts seulement. Contient des données personnelles : ne pas le publier."
  "${DUMP[@]}" --no-create-info --insert-ignore "$TMPDB" centre centre_foncier centre_equipement centre_activite 2> >(grep -v "Using a password" >&2)

  echo "-- Statistiques des activités ajoutées : l'identifiant de l'activité de centre est retrouvé par centre + activité."
  "${DUMP[@]}" --skip-add-drop-table "$TMPDB" tmp_complement_statistique 2> >(grep -v "Using a password" >&2) | sed 's/^CREATE TABLE /CREATE TEMPORARY TABLE /'
  echo "INSERT IGNORE INTO statistique (centre_activite_id, ${ST_COLS})"
  echo "SELECT ca.id, $(echo "$ST_COLS" | sed 's/`\([a-z_]*\)`/t.`\1`/g')"
  echo "FROM tmp_complement_statistique t JOIN centre_activite ca ON ca.centre_id = t.centre_id AND ca.activite_id = t.activite_id;"
  echo "-- Etat de la saisie des provinces concernées (même règle que la migration : période clôturée = VALIDE, sinon BROUILLON)."
  echo "INSERT IGNORE INTO saisie_province (province_id, periode_id, statut)"
  echo "SELECT DISTINCT ce.province_id, t.periode_id, CASE WHEN p.statut = 'CLOTUREE' THEN 'VALIDE' ELSE 'BROUILLON' END"
  echo "FROM tmp_complement_statistique t JOIN centre ce ON ce.id = t.centre_id JOIN periode p ON p.id = t.periode_id;"
  echo "DROP TEMPORARY TABLE tmp_complement_statistique;"

  echo "-- Personnel de ces centres qui n'était rattaché à aucun centre."
  Q "SELECT CONCAT('UPDATE personnel SET centre_id = ', a.centre_id, ', province_id = ', a.province_id, ' WHERE id = ', a.id, ' AND centre_id IS NULL;')
     FROM $APRES.personnel a JOIN $AVANT.personnel b ON b.id = a.id
     WHERE a.centre_id IS NOT NULL AND b.centre_id IS NULL AND a.centre_id IN (SELECT id FROM $TMPDB.centre) ORDER BY a.id"
} > "$OUT"

echo "Fichier créé : $OUT ($(du -h "$OUT" | cut -f1))"
for t in centre centre_foncier centre_equipement centre_activite tmp_complement_statistique; do
  printf '   %-28s %s lignes\n' "$t" "$(Q "SELECT COUNT(*) FROM $TMPDB.$t")"
done
Q "DROP DATABASE $TMPDB"
