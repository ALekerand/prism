#!/usr/bin/env bash
# Restauration de la plateforme PRISM à partir d'une sauvegarde faite par prism-sauvegarde.sh.
#
#   sudo bash prism-restauration.sh <dossier-sauvegarde> <composants>
#     dossier    : /var/backups/prism/plateforme-AAAAMMJJ-HHMMSS (ou son seul nom)
#     composants : tout | base | backend | frontend   (plusieurs possibles : "base,backend")
#
# Sécurités :
#   - vérifie les empreintes SHA-256 du MANIFEST avant de toucher à quoi que ce soit ;
#   - fait D'ABORD une sauvegarde complète de l'état actuel (pour pouvoir revenir en arrière) ;
#   - demande de taper RESTAURER ;
#   - ne restaure jamais /etc/prism ni la configuration système automatiquement (voir fin du script).
set -uo pipefail

[ "$(id -u)" -eq 0 ] || { echo "À lancer avec sudo." >&2; exit 1; }
[ $# -ge 2 ] || { sed -n '2,13p' "$0"; exit 1; }

RACINE=/var/backups/prism
SRC="$1"; [ -d "$SRC" ] || SRC="$RACINE/$1"
COMPOSANTS=",$2,"
[ "$COMPOSANTS" = ",tout," ] && COMPOSANTS=",base,backend,frontend,"
DB=prism_bd
TOMCAT=/opt/tomcat-prism
FRONT=/var/www/dcspa
ICI="$(cd "$(dirname "$0")" && pwd)"
veut() { [[ "$COMPOSANTS" == *",$1,"* ]]; }

[ -f "$SRC/MANIFEST.txt" ] || { echo "Sauvegarde introuvable ou incomplète : $SRC" >&2; exit 1; }
echo "== Restauration depuis $SRC — composants : ${COMPOSANTS//,/ }"
sed -n '1,/## SHA-256/p' "$SRC/MANIFEST.txt" | sed '$d'

# 1. Intégrité
echo "-- Vérification des empreintes"
(cd "$SRC" && sed -n '/## SHA-256/,$p' MANIFEST.txt | grep -E '^[0-9a-f]{64} ' | sha256sum -c --quiet) \
  || { echo "Empreintes incorrectes : sauvegarde altérée, abandon." >&2; exit 1; }
for c in base:prism_bd.sql.gz backend:backend-webapps.tar.gz frontend:frontend-dcspa.tar.gz; do
  veut "${c%%:*}" && { [ -f "$SRC/${c#*:}" ] || { echo "Fichier manquant : ${c#*:}" >&2; exit 1; }; }
done
echo "   OK"

# 2. Confirmation
echo
echo "ATTENTION : l'état actuel de [${COMPOSANTS//,/ }] va être REMPLACÉ par celui de la sauvegarde."
veut base && echo "            La base $DB sera supprimée puis recréée : les saisies faites depuis la sauvegarde seront perdues."
# PRISM_RESTAURATION_CONFIRMEE=1 : retour arrière automatique lancé par prism-deploiement.sh après un échec.
if [ "${PRISM_RESTAURATION_CONFIRMEE:-}" = "1" ]; then REP=RESTAURER; else read -rp "Tapez RESTAURER pour continuer : " REP; fi
[ "$REP" = "RESTAURER" ] || { echo "Abandon, rien n'a été modifié."; exit 1; }

# 3. Sauvegarde de l'état actuel
echo "-- Sauvegarde de l'état actuel avant restauration"
if [ -f "$ICI/prism-sauvegarde.sh" ]; then
  bash "$ICI/prism-sauvegarde.sh" - | tail -3 || { echo "Sauvegarde préalable en échec : abandon (rien n'a été modifié)." >&2; exit 1; }
else
  echo "prism-sauvegarde.sh introuvable à côté de ce script : abandon." >&2; exit 1
fi

TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
ARRET=0
if veut base || veut backend; then
  echo "-- Arrêt de tomcat-prism"
  systemctl stop tomcat-prism && ARRET=1
fi

# 4. Base
if veut base; then
  echo "-- Restauration de la base $DB"
  MYSQL_AUTH=()
  if ! mysql -N -e 'SELECT 1' >/dev/null 2>&1; then
    if [ -r /etc/mysql/debian.cnf ]; then MYSQL_AUTH=(--defaults-file=/etc/mysql/debian.cnf)
    else read -rsp "   Mot de passe root MySQL : " MYSQL_PWD; echo; export MYSQL_PWD; MYSQL_AUTH=(-u root); fi
  fi
  # Les droits (prism_ro, compte applicatif) sont conservés : ils sont stockés dans mysql.db, pas dans la base.
  mysql "${MYSQL_AUTH[@]}" -e "DROP DATABASE IF EXISTS \`$DB\`" \
    && zcat "$SRC/prism_bd.sql.gz" | mysql "${MYSQL_AUTH[@]}" \
    && echo "   OK : $(mysql "${MYSQL_AUTH[@]}" -N "$DB" -e "SELECT CONCAT('flyway V', MAX(CAST(version AS UNSIGNED)), ', ', (SELECT COUNT(*) FROM centre), ' centres') FROM flyway_schema_history WHERE success=1")" \
    || { echo "   ÉCHEC de la restauration de la base. L'état d'avant est dans la sauvegarde qui vient d'être faite." >&2; exit 3; }
fi

# 5. Backend
if veut backend; then
  echo "-- Restauration du backend"
  tar -C "$TMP" -xzf "$SRC/backend-webapps.tar.gz"
  rm -rf "$TOMCAT/webapps"
  mv "$TMP/webapps" "$TOMCAT/webapps"
  chown -R tomcat:tomcat "$TOMCAT/webapps"
  rm -rf "$TOMCAT/work/Catalina"
  echo "   OK : $(ls "$TOMCAT/webapps" | tr '\n' ' ')"
fi

if [ "$ARRET" -eq 1 ]; then
  echo "-- Démarrage de tomcat-prism"
  systemctl start tomcat-prism
  for i in $(seq 1 36); do
    CODE=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{}' http://127.0.0.1:8081/prism/api/auth/login)
    [ "$CODE" != "000" ] && [ "$CODE" != "404" ] && [ "$CODE" != "503" ] && break
    sleep 5
  done
  echo "   API 8081 : HTTP $CODE (400/401/500 sur un login vide = application démarrée)"
fi

# 6. Frontend
if veut frontend; then
  echo "-- Restauration du frontend"
  tar -C "$TMP" -xzf "$SRC/frontend-dcspa.tar.gz"
  rsync -a --delete "$TMP/dcspa/" "$FRONT/"
  echo "   OK : $(ls "$FRONT" | wc -l) éléments dans $FRONT"
fi

echo
echo "BILAN : restauration terminée (${COMPOSANTS//,/ })."
echo "Non restaurés automatiquement (à faire à la main si besoin) :"
echo "  - $SRC/secrets-etc-prism.tar.gz   -> tar -C /etc -xzf ...  puis systemctl restart tomcat-prism"
echo "  - $SRC/backend-tomcat-conf.tar.gz -> tar -C $TOMCAT -xzf ..."
echo "  - $SRC/systeme.tar.gz             -> tar -C / -xzf ...  puis systemctl daemon-reload / apache2ctl configtest"
