#!/usr/bin/env bash
# Déploiement PRISM sur le serveur DTSI (à lancer en root) — utilisé par scripts/deployer-plateforme.ps1 et par la CI.
#
#   sudo bash prism-deploiement.sh [--war FICHIER.war] [--front DOSSIER] [--flyway N]
#     --war     nouveau prism.war -> /opt/tomcat-prism/webapps (service tomcat-prism, port 8081)
#     --front   build Angular staging (dossier contenant index.html) -> /var/www/dcspa
#     --flyway  version Flyway attendue après démarrage (ex. 25)
#
# Étapes : 1. sauvegarde complète (prism-sauvegarde.sh) — abandon si elle échoue
#          2. backend : arrêt tomcat-prism, remplacement du WAR, démarrage, attente de l'API, contrôle Flyway
#             -> si l'API ne démarre pas ou Flyway est en échec : RESTAURATION AUTOMATIQUE base + backend
#          3. frontend : rsync --delete (propriétaire conservé)
#          4. contrôles via Apache (/dcspa/ et /dcspa/api/)
# Ne touche jamais à Tomcat DISMAS (/opt/tomcat, service tomcat) ni à /etc/prism.
set -uo pipefail

[ "$(id -u)" -eq 0 ] || { echo "À lancer avec sudo." >&2; exit 1; }

TOMCAT=/opt/tomcat-prism
SERVICE=tomcat-prism
FRONT=/var/www/dcspa
DB=prism_bd
ICI="$(cd "$(dirname "$0")" && pwd)"
WAR=""; NEWFRONT=""; FLYWAY=""
while [ $# -gt 0 ]; do
  case "$1" in
    --war) WAR="$2"; shift 2 ;;
    --front) NEWFRONT="$2"; shift 2 ;;
    --flyway) FLYWAY="$2"; shift 2 ;;
    *) sed -n '2,14p' "$0"; exit 1 ;;
  esac
done
[ -n "$WAR$NEWFRONT" ] || { echo "Rien à déployer (--war et/ou --front)." >&2; exit 1; }

# Un seul déploiement à la fois (poste + CI) : on attend au plus 15 min que l'autre se termine.
exec 9>"${PRISM_VERROU:-/var/lock/prism-deploiement.lock}"
flock -w 900 9 || { echo "Un autre déploiement PRISM est en cours : abandon." >&2; exit 1; }

# ---------- Contrôles préalables (rien n'est modifié si l'un échoue)
if [ -n "$WAR" ]; then
  [ -f "$WAR" ] || { echo "WAR introuvable : $WAR" >&2; exit 1; }
  [ "$(stat -c %s "$WAR")" -gt 10000000 ] || { echo "$WAR trop petit : build incomplet ?" >&2; exit 1; }
  if command -v unzip >/dev/null; then
    unzip -l "$WAR" 2>/dev/null | grep -c 'WEB-INF/classes/com/dcspa/prism/' >/dev/null \
      || { echo "$WAR n'est pas un WAR PRISM valide." >&2; exit 1; }
  fi
  [ -d "$TOMCAT/webapps" ] || { echo "$TOMCAT/webapps introuvable." >&2; exit 1; }
fi
if [ -n "$NEWFRONT" ]; then
  [ -f "$NEWFRONT/index.html" ] || { echo "index.html absent de $NEWFRONT" >&2; exit 1; }
  grep -c 'main-[A-Z0-9]*\.js' "$NEWFRONT/index.html" >/dev/null || { echo "Build Angular incomplet (main-*.js)." >&2; exit 1; }
fi
for s in prism-sauvegarde.sh prism-restauration.sh; do
  [ -f "$ICI/$s" ] || { echo "$s introuvable à côté de ce script." >&2; exit 1; }
done

MYSQL_AUTH=()
if ! mysql -N -e 'SELECT 1' >/dev/null 2>&1 && [ -r /etc/mysql/debian.cnf ]; then MYSQL_AUTH=(--defaults-file=/etc/mysql/debian.cnf); fi
q() { mysql "${MYSQL_AUTH[@]}" -N "$DB" -e "$1" 2>/dev/null; }
api() { curl -s -o /dev/null -m 10 -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{}' "$1"; }

echo "== Déploiement PRISM — $(date '+%F %T')"
echo "   avant : flyway V$(q "SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1"), WAR $(ls -l --time-style=+%F_%T "$TOMCAT/webapps/prism.war" 2>/dev/null | awk '{print $6, $5" octets"}'), front $(grep -o 'main-[A-Z0-9]*\.js' "$FRONT/index.html" | head -1)"

# ---------- 1. Sauvegarde
echo "-- 1/4 Sauvegarde complète avant déploiement"
SAUV_LOG=$(bash "$ICI/prism-sauvegarde.sh" - 2>&1); RC=$?
echo "$SAUV_LOG" | grep -E '\[(OK|KO)\]|BILAN'
[ "$RC" -eq 0 ] || { echo "Sauvegarde en échec : DÉPLOIEMENT ANNULÉ (rien n'a été modifié)." >&2; exit 1; }
SAUV=$(echo "$SAUV_LOG" | sed -n 's#^BILAN : sauvegarde COMPLÈTE OK -> ##p')
echo "   sauvegarde : $SAUV"

restaurer() {
  echo "!! $1"
  echo "!! RESTAURATION AUTOMATIQUE (base + backend) depuis $SAUV"
  journalctl -u "$SERVICE" -n 5 --no-pager 2>/dev/null
  ls -t "$TOMCAT"/logs/catalina.*.log 2>/dev/null | head -1 | xargs -r tail -n 40
  PRISM_RESTAURATION_CONFIRMEE=1 bash "$ICI/prism-restauration.sh" "$SAUV" base,backend
  echo "BILAN : DÉPLOIEMENT EN ÉCHEC — ancienne version restaurée. Rien d'autre n'a été modifié."
  exit 3
}

# ---------- 2. Backend
if [ -n "$WAR" ]; then
  echo "-- 2/4 Backend"
  systemctl stop "$SERVICE"
  rm -rf "$TOMCAT/webapps/prism" "$TOMCAT/work/Catalina/localhost/prism"
  install -o tomcat -g tomcat -m 640 "$WAR" "$TOMCAT/webapps/prism.war"
  systemctl start "$SERVICE"
  echo -n "   démarrage "
  CODE=000
  for i in $(seq 1 60); do
    sleep 5; CODE=$(api http://127.0.0.1:8081/prism/api/auth/login); echo -n "."
    case "$CODE" in 000|404|502|503) ;; *) break ;; esac
  done
  echo " HTTP $CODE"
  case "$CODE" in 000|404|502|503) restaurer "L'API ne répond pas après 5 minutes (HTTP $CODE)." ;; esac
  ECHECS=$(q "SELECT COUNT(*) FROM flyway_schema_history WHERE success=0")
  V=$(q "SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1")
  [ "${ECHECS:-1}" = "0" ] || restaurer "Migration Flyway en échec."
  if [ -n "$FLYWAY" ] && [ "${V:-0}" -lt "$FLYWAY" ]; then restaurer "Flyway V$V au lieu de V$FLYWAY attendue."; fi
  echo "   OK : API HTTP $CODE, flyway V$V, $(q "SELECT COUNT(*) FROM centre") centres, $(q "SELECT COUNT(*) FROM app_user") utilisateurs"
else
  echo "-- 2/4 Backend : non demandé"
fi

# ---------- 3. Frontend
if [ -n "$NEWFRONT" ]; then
  echo "-- 3/4 Frontend"
  PROPRIO=$(stat -c '%U:%G' "$FRONT/index.html" 2>/dev/null || echo root:root)
  rsync -a --delete --chown="$PROPRIO" "$NEWFRONT/" "$FRONT/" || { echo "   ÉCHEC rsync — restaurer avec : prism-restauration.sh $SAUV frontend" >&2; exit 4; }
  echo "   OK : $(grep -o 'main-[A-Z0-9]*\.js' "$FRONT/index.html" | head -1)"
else
  echo "-- 3/4 Frontend : non demandé"
fi

# ---------- 4. Contrôles via Apache
echo "-- 4/4 Contrôles via Apache"
P=$(curl -s -o /dev/null -m 10 -w '%{http_code}' http://127.0.0.1/dcspa/)
A=$(api http://127.0.0.1/dcspa/api/auth/login)
echo "   /dcspa/ : HTTP $P    /dcspa/api/auth/login : HTTP $A"
echo
echo "BILAN : DÉPLOIEMENT OK — sauvegarde de retour arrière : $SAUV"
echo "        (retour arrière : sudo bash $ICI/prism-restauration.sh $(basename "$SAUV") tout)"
