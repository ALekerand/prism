#!/usr/bin/env bash
# Sauvegarde COMPLÈTE de la plateforme PRISM sur le serveur DTSI (à lancer en root : sudo bash prism-sauvegarde.sh).
#
# Contenu (dans /var/backups/prism/plateforme-AAAAMMJJ-HHMMSS/, accès root uniquement) :
#   prism_bd.sql.gz            base prism_bd complète (tables, données, triggers, events, procédures)
#   backend-webapps.tar.gz     /opt/tomcat-prism/webapps (prism.war + application dépliée) — API en service (port 8081)
#   backend-tomcat-conf.tar.gz /opt/tomcat-prism/conf + bin/setenv.sh éventuel
#   backend-opt-prism.tar.gz   /opt/prism (service « prism » autonome, inactif) s'il existe
#   secrets-etc-prism.tar.gz   /etc/prism (variables d'environnement, mots de passe) — NE PAS DIFFUSER
#   frontend-dcspa.tar.gz      /var/www/dcspa (Angular servi par Apache)
#   systeme.tar.gz             vhost Apache + unités systemd PRISM / Tomcat
#   MANIFEST.txt               état (version Flyway, comptages, versions) + empreintes SHA-256
#
# Le script ne modifie rien sur la plateforme (pas d'arrêt de service, dump en --single-transaction).
# Il ne supprime aucune ancienne sauvegarde.
# Option : $1 = utilisateur à qui remettre une archive de téléchargement dans /tmp (ex. vps) ; « - » = aucune.
set -uo pipefail

[ "$(id -u)" -eq 0 ] || { echo "À lancer avec sudo." >&2; exit 1; }

DB=prism_bd
TOMCAT=/opt/tomcat-prism
FRONT=/var/www/dcspa
TS=$(date +%Y%m%d-%H%M%S)
NOM="plateforme-$TS"
RACINE=/var/backups/prism
DEST="$RACINE/$NOM"
POUR="${1:-${SUDO_USER:-}}"
ERREURS=0
ok()  { echo "  [OK] $*"; }
ko()  { echo "  [KO] $*"; ERREURS=$((ERREURS + 1)); }

umask 077
mkdir -p "$DEST" || { echo "Impossible de créer $DEST" >&2; exit 1; }
chmod 700 "$RACINE" "$DEST"
echo "== Sauvegarde PRISM -> $DEST"
df -h "$RACINE" | tail -1 | awk '{print "   Espace disque libre : "$4" ("$5" utilisé)"}'

# ---------- 1. Base de données
echo "-- 1/6 Base $DB"
MYSQL_AUTH=()
if ! mysql -N -e 'SELECT 1' >/dev/null 2>&1; then
  if [ -r /etc/mysql/debian.cnf ] && mysql --defaults-file=/etc/mysql/debian.cnf -N -e 'SELECT 1' >/dev/null 2>&1; then
    MYSQL_AUTH=(--defaults-file=/etc/mysql/debian.cnf)
  else
    echo "   Connexion MySQL root par socket impossible : saisissez le mot de passe root MySQL."
    read -rsp "   Mot de passe root MySQL : " MYSQL_PWD; echo; export MYSQL_PWD
    MYSQL_AUTH=(-u root)
  fi
fi
mysqldump "${MYSQL_AUTH[@]}" --single-transaction --quick --no-tablespaces \
  --routines --triggers --events --set-gtid-purged=OFF --default-character-set=utf8mb4 \
  --databases "$DB" 2>"$DEST/.dump.err" | gzip -c > "$DEST/prism_bd.sql.gz"
RC=${PIPESTATUS[0]}
# grep -c lit tout le flux (grep -q couperait zcat -> SIGPIPE -> faux échec avec pipefail)
contient() { zcat "$1" | grep -c -- "$2" >/dev/null; }
if [ "$RC" -eq 0 ] && gzip -t "$DEST/prism_bd.sql.gz" \
   && zcat "$DEST/prism_bd.sql.gz" | tail -3 | grep -c 'Dump completed' >/dev/null \
   && contient "$DEST/prism_bd.sql.gz" 'CREATE TABLE `centre`'; then
  ok "base : $(zcat "$DEST/prism_bd.sql.gz" | grep -c '^CREATE TABLE') tables, $(zcat "$DEST/prism_bd.sql.gz" | grep -c 'CREATE DEFINER.*PROCEDURE') procédure(s)"
else
  ko "dump de la base en échec (code $RC) : $(cat "$DEST/.dump.err")"
fi
rm -f "$DEST/.dump.err"

# ---------- 2. Backend (Tomcat PRISM)
echo "-- 2/6 Backend $TOMCAT"
if [ -d "$TOMCAT/webapps" ]; then
  tar -C "$TOMCAT" -czf "$DEST/backend-webapps.tar.gz" webapps && ok "webapps : $(tar -tzf "$DEST/backend-webapps.tar.gz" | grep -E '\.war$' | tr '\n' ' ')" || ko "archive webapps"
  tar -tzf "$DEST/backend-webapps.tar.gz" | grep -c 'webapps/prism.war$' >/dev/null || ko "prism.war absent de $TOMCAT/webapps"
  EXTRA=(); [ -f "$TOMCAT/bin/setenv.sh" ] && EXTRA=(bin/setenv.sh)
  tar -C "$TOMCAT" -czf "$DEST/backend-tomcat-conf.tar.gz" conf "${EXTRA[@]}" && ok "conf Tomcat" || ko "archive conf Tomcat"
else
  ko "$TOMCAT/webapps introuvable"
fi
if [ -d /opt/prism ]; then
  tar -C /opt -czf "$DEST/backend-opt-prism.tar.gz" prism && ok "/opt/prism" || ko "archive /opt/prism"
fi

# ---------- 3. Secrets / environnement
echo "-- 3/6 /etc/prism"
if [ -d /etc/prism ]; then
  tar -C /etc -czf "$DEST/secrets-etc-prism.tar.gz" prism && ok "/etc/prism (contient des secrets)" || ko "archive /etc/prism"
else
  echo "  [--] /etc/prism absent"
fi

# ---------- 4. Frontend
echo "-- 4/6 Frontend $FRONT"
if [ -f "$FRONT/index.html" ]; then
  tar -C "$(dirname "$FRONT")" -czf "$DEST/frontend-dcspa.tar.gz" "$(basename "$FRONT")" && ok "frontend : $(tar -tzf "$DEST/frontend-dcspa.tar.gz" | wc -l) entrées" || ko "archive frontend"
else
  ko "$FRONT/index.html introuvable"
fi

# ---------- 5. Configuration système
echo "-- 5/6 Configuration système"
SYS=()
for f in /etc/apache2/sites-available /etc/apache2/sites-enabled \
         /etc/systemd/system/tomcat-prism.service /etc/systemd/system/prism.service /etc/systemd/system/tomcat.service; do
  [ -e "$f" ] && SYS+=("${f#/}")
done
tar -C / -czf "$DEST/systeme.tar.gz" "${SYS[@]}" && ok "Apache + systemd" || ko "archive configuration système"

# ---------- 6. Manifeste
echo "-- 6/6 Manifeste"
{
  echo "Sauvegarde PRISM — $NOM — $(hostname) — $(date '+%F %T %Z')"
  echo
  echo "## Base"
  mysql "${MYSQL_AUTH[@]}" -N "$DB" -e "SELECT CONCAT('flyway V', version, ' — ', description, ' — ', installed_on) FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1;
    SELECT CONCAT('centres=', (SELECT COUNT(*) FROM centre), ' utilisateurs=', (SELECT COUNT(*) FROM app_user), ' saisies=', (SELECT COUNT(*) FROM saisie_workflow));" 2>&1
  echo
  echo "## Services"
  for s in tomcat-prism prism tomcat apache2 mysql; do echo "$s : $(systemctl is-active "$s" 2>/dev/null)"; done
  echo "API 8081 : HTTP $(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{}' http://127.0.0.1:8081/prism/api/auth/login)"
  echo
  echo "## Fichiers déployés"
  ls -l --time-style=+%F_%T "$TOMCAT"/webapps/*.war 2>/dev/null
  ls -l --time-style=+%F_%T "$FRONT"/index.html "$FRONT"/main-*.js 2>/dev/null
  echo
  echo "## SHA-256"
  (cd "$DEST" && sha256sum -- *.gz)
} > "$DEST/MANIFEST.txt"
chmod 600 "$DEST"/*
cat "$DEST/MANIFEST.txt"

# ---------- Archive de téléchargement (supprimée par le script local après rapatriement)
if [ -n "$POUR" ] && [ "$POUR" != "-" ] && id "$POUR" >/dev/null 2>&1; then
  OUT="/tmp/prism-$NOM.tar"
  tar -C "$RACINE" -cf "$OUT" "$NOM" && chown "$POUR" "$OUT" && chmod 600 "$OUT" && echo "TELECHARGEMENT=$OUT"
fi

echo
du -sh "$DEST" | awk '{print "Taille : "$1}'
if [ "$ERREURS" -eq 0 ]; then
  echo "BILAN : sauvegarde COMPLÈTE OK -> $DEST"
else
  echo "BILAN : $ERREURS ERREUR(S) — sauvegarde INCOMPLÈTE, voir [KO] ci-dessus -> $DEST"
  exit 2
fi
