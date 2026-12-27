#!/usr/bin/env bash
# =============================================================================
# PRISM — serveur DTSI (154.0.30.233, SSH port 90)
# Pose les accès nécessaires à l'agent (Claude / Autopilot), en LECTURE SEULE.
#
# À exécuter SUR LE SERVEUR, par le compte VPS (celui qui a sudo) :
#     sudo bash dtsi-acces-agent.sh "<ligne publique ssh-ed25519 ...>"
# (le lanceur Windows scripts/poser-acces-serveur.ps1 fait l'envoi et l'appel.)
#
# Ce que le script fait (idempotent : on peut le relancer sans risque) :
#   1. compte système « agentuser » (créé s'il manque, SANS sudo, SANS mot de passe)
#      + ajout de la clé publique de l'agent dans ses authorized_keys ;
#   2. compte MySQL « prism_ro » en LECTURE SEULE sur prism_bd
#      (mot de passe généré ici, sur le serveur, rangé dans ~agentuser/.my.cnf :
#       il ne transite ni par le réseau ni par l'agent) ;
#   3. modules Apache deflate + headers (si Apache est présent), rechargement
#      uniquement si « apache2ctl configtest » est OK ;
#   4. diagnostics en lecture : empreintes SSH, AllowUsers, sortie Internet,
#      Tomcat, version de la base, dernières migrations Flyway.
#
# Ce que le script NE fait PAS : aucune écriture dans prism_bd, aucun droit sudo
# pour agentuser, aucune modification de sshd_config, aucun redémarrage de Tomcat.
# =============================================================================
set -uo pipefail

AGENT_USER="${AGENT_USER:-agentuser}"
DB_NAME="${DB_NAME:-prism_bd}"
DB_RO_USER="${DB_RO_USER:-prism_ro}"
PUBKEY="${1:-}"

vert() { printf '\033[32m%s\033[0m\n' "$*"; }
jaune() { printf '\033[33m%s\033[0m\n' "$*"; }
rouge() { printf '\033[31m%s\033[0m\n' "$*"; }
titre() { printf '\n\033[1m== %s ==\033[0m\n' "$*"; }

BILAN=()
note() { BILAN+=("$1"); }

if [ "$(id -u)" -ne 0 ]; then
	rouge "À lancer avec sudo : sudo bash $0 \"<clé publique>\""
	exit 1
fi
case "$PUBKEY" in
	ssh-ed25519\ *|ssh-rsa\ *|ecdsa-sha2-*) ;;
	*) rouge "Clé publique absente ou invalide (attendu : « ssh-ed25519 AAAA... »)."; exit 1 ;;
esac

# -----------------------------------------------------------------------------
titre "0. Machine"
echo "Hôte : $(hostname)  —  $(. /etc/os-release 2>/dev/null; echo "${PRETTY_NAME:-?}")"
echo "Empreintes des clés d'hôte SSH (l'agent attend SHA256:75QrPGx+bdGMfKRMwa3ySKD4D2k+qtlqUEXJx+dlBWY) :"
for f in /etc/ssh/ssh_host_*_key.pub; do ssh-keygen -lf "$f" 2>/dev/null | sed 's/^/   /'; done
# grep sans -q : il lit tout le flux (avec -q + pipefail, le SIGPIPE de la boucle faisait échouer le test).
if for f in /etc/ssh/ssh_host_*_key.pub; do ssh-keygen -lf "$f" 2>/dev/null; done | grep -F '75QrPGx+bdGMfKRMwa3ySKD4D2k' >/dev/null; then
	vert "Empreinte attendue trouvée : bonne machine."
	note "OK   machine : empreinte SSH conforme"
else
	jaune "Empreinte attendue NON trouvée : vérifier qu'on est bien sur le serveur DTSI de dev (port 90)."
	note "WARN machine : empreinte SSH attendue non trouvée"
fi

# -----------------------------------------------------------------------------
titre "1. Compte système $AGENT_USER + clé de l'agent"
if id "$AGENT_USER" >/dev/null 2>&1; then
	echo "Compte existant : $(id "$AGENT_USER") (mot de passe et groupes inchangés)"
else
	useradd --create-home --shell /bin/bash "$AGENT_USER"
	passwd -l "$AGENT_USER" >/dev/null   # connexion par clé uniquement
	vert "Compte $AGENT_USER créé (sans mot de passe, sans sudo)."
fi
HOME_AGENT="$(getent passwd "$AGENT_USER" | cut -d: -f6)"
install -d -m 700 -o "$AGENT_USER" -g "$(id -gn "$AGENT_USER")" "$HOME_AGENT/.ssh"
AK="$HOME_AGENT/.ssh/authorized_keys"
touch "$AK"
KEYBODY="$(echo "$PUBKEY" | awk '{print $2}')"
if grep -qF "$KEYBODY" "$AK"; then
	echo "Clé déjà présente dans $AK."
else
	printf '%s\n' "$PUBKEY" >> "$AK"
	vert "Clé ajoutée dans $AK."
fi
chown "$AGENT_USER:$(id -gn "$AGENT_USER")" "$AK"
chmod 600 "$AK"
chmod go-w "$HOME_AGENT"
echo "Contrôle : $(ssh-keygen -lf <(printf '%s\n' "$PUBKEY") 2>/dev/null)"
note "OK   $AGENT_USER : clé posée ($AK)"

# sshd : restrictions éventuelles (lecture seule, aucune modification)
SSHD_EFF="$(sshd -T 2>/dev/null)"
for d in allowusers allowgroups denyusers denygroups; do
	v="$(echo "$SSHD_EFF" | grep -i "^$d " | cut -d' ' -f2-)"
	[ -n "$v" ] && echo "sshd $d : $v"
done
ALLOWU="$(echo "$SSHD_EFF" | grep -i '^allowusers ' | cut -d' ' -f2-)"
if [ -n "$ALLOWU" ] && ! echo " $ALLOWU " | grep -qw "$AGENT_USER"; then
	rouge "sshd AllowUsers ne contient pas $AGENT_USER : la connexion sera refusée."
	rouge "  → ajouter $AGENT_USER à AllowUsers dans /etc/ssh/sshd_config, puis : sshd -t && systemctl reload ssh"
	note "KO   sshd : $AGENT_USER absent de AllowUsers (à corriger à la main)"
fi
if echo "$SSHD_EFF" | grep -qi '^pubkeyauthentication no'; then
	rouge "sshd : PubkeyAuthentication no — l'authentification par clé est désactivée."
	note "KO   sshd : PubkeyAuthentication no"
fi

# -----------------------------------------------------------------------------
titre "2. Compte MySQL $DB_RO_USER (lecture seule sur $DB_NAME)"
# MariaDB / MySQL Ubuntu : root par socket unix ; sinon on demande le mot de passe root (une fois).
MYSQL_ROOT_PW=""
if command -v mysql >/dev/null 2>&1 && ! mysql -u root -e 'SELECT 1' >/dev/null 2>&1; then
	read -rsp "Mot de passe MySQL de root (saisi ici, non affiché) : " MYSQL_ROOT_PW </dev/tty; echo
fi
mysql_root() {
	if [ -n "$MYSQL_ROOT_PW" ]; then MYSQL_PWD="$MYSQL_ROOT_PW" mysql -u root "$@"; else mysql -u root "$@"; fi
}
if ! command -v mysql >/dev/null 2>&1; then
	rouge "Client mysql introuvable sur ce serveur."
	note "KO   MySQL : client absent"
elif ! mysql_root -e "SELECT 1" >/dev/null 2>&1; then
	rouge "Connexion root à MySQL impossible : compte $DB_RO_USER non créé."
	note "KO   MySQL : connexion root impossible"
elif [ -z "$(mysql_root -N -e "SHOW DATABASES LIKE '$DB_NAME'")" ]; then
	rouge "Base $DB_NAME introuvable."
	note "KO   MySQL : base $DB_NAME absente"
else
	# Politique validate_password (MySQL) : longueur, majuscule, minuscule, chiffre et caractère spécial.
	PW="Ro9_$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')_Zx"
	if ! mysql_root <<-SQL
		CREATE USER IF NOT EXISTS '$DB_RO_USER'@'localhost' IDENTIFIED BY '$PW';
		ALTER USER '$DB_RO_USER'@'localhost' IDENTIFIED BY '$PW';
		GRANT SELECT, SHOW VIEW, TRIGGER, EVENT ON \`$DB_NAME\`.* TO '$DB_RO_USER'@'localhost';
	SQL
	then
		rouge "Création du compte $DB_RO_USER refusée par MySQL (message ci-dessus)."
		echo "Politique de mot de passe en vigueur :"
		mysql_root -e "SHOW VARIABLES LIKE 'validate_password%'" 2>/dev/null | sed 's/^/   /'
		note "KO   MySQL : création de $DB_RO_USER refusée"
		PW=""
	fi
fi
if [ -n "${PW:-}" ]; then
	# Lecture des procédures (mysqldump --routines) : le nom du droit dépend du moteur.
	mysql_root -e "GRANT SHOW_ROUTINE ON *.* TO '$DB_RO_USER'@'localhost'" 2>/dev/null \
		|| mysql_root -e "GRANT SHOW CREATE ROUTINE ON \`$DB_NAME\`.* TO '$DB_RO_USER'@'localhost'" 2>/dev/null \
		|| mysql_root -e "GRANT SELECT ON mysql.proc TO '$DB_RO_USER'@'localhost'" 2>/dev/null || true
	mysql_root -e "FLUSH PRIVILEGES"
	CNF="$HOME_AGENT/.my.cnf"
	umask 077
	cat > "$CNF" <<-CNF
		[client]
		user=$DB_RO_USER
		password=$PW
		default-character-set=utf8mb4

		[mysql]
		database=$DB_NAME
	CNF
	chown "$AGENT_USER:$(id -gn "$AGENT_USER")" "$CNF"
	chmod 600 "$CNF"
	unset PW
	echo "Droits accordés :"
	mysql_root -N -e "SHOW GRANTS FOR '$DB_RO_USER'@'localhost'" | sed 's/^/   /'
	if sudo -u "$AGENT_USER" -H mysql -N -e "SELECT COUNT(*) FROM centre" >/dev/null 2>&1; then
		vert "Test : $AGENT_USER lit $DB_NAME via ~/.my.cnf (centres : $(sudo -u "$AGENT_USER" -H mysql -N -e 'SELECT COUNT(*) FROM centre'))."
		if sudo -u "$AGENT_USER" -H mysql -e "UPDATE centre SET id_centre=id_centre WHERE 1=0" >/dev/null 2>&1; then
			rouge "ATTENTION : $DB_RO_USER peut écrire (droits hérités ?) — vérifier SHOW GRANTS ci-dessus."
			note "KO   MySQL : $DB_RO_USER n'est pas en lecture seule"
		else
			vert "Test : écriture refusée (lecture seule confirmée)."
		fi
		note "OK   MySQL : $DB_RO_USER (SELECT seulement), identifiants dans $CNF"
	else
		rouge "Test de lecture en tant que $AGENT_USER échoué."
		note "KO   MySQL : test de lecture $AGENT_USER échoué"
	fi
fi

# -----------------------------------------------------------------------------
titre "3. Apache : modules deflate + headers"
if command -v a2enmod >/dev/null 2>&1; then
	a2enmod -q deflate headers
	if apache2ctl configtest 2>&1 | grep -q 'Syntax OK'; then
		systemctl reload apache2 && vert "Apache rechargé (deflate, headers actifs)."
		note "OK   Apache : deflate + headers"
	else
		rouge "apache2ctl configtest en erreur : Apache NON rechargé."
		apache2ctl configtest 2>&1 | sed 's/^/   /'
		note "KO   Apache : configtest en erreur, non rechargé"
	fi
else
	jaune "a2enmod absent (Apache non installé ou autre distribution) : étape ignorée."
	note "--   Apache : non présent"
fi

# -----------------------------------------------------------------------------
titre "4. Diagnostics (lecture seule)"
for url in https://repo.maven.apache.org/maven2/ https://registry.npmjs.org/ https://github.com; do
	if curl -s -o /dev/null -m 8 -I "$url"; then
		vert "Sortie Internet OK : $url"
	else
		jaune "Sortie Internet BLOQUÉE : $url"; SORTIE_KO=1
	fi
done
[ -n "${SORTIE_KO:-}" ] && note "WARN réseau : sortie Internet bloquée (à demander à l'équipe réseau)" || note "OK   réseau : sortie Internet ouverte"

for s in tomcat9 tomcat apache2 mysql mariadb; do
	st="$(systemctl is-active "$s" 2>/dev/null)"
	[ "$st" = "active" ] || [ "$st" = "inactive" ] || [ "$st" = "failed" ] && echo "Service $s : $st"
done
if [ -f "$HOME_AGENT/.my.cnf" ]; then
	echo "Base : $(sudo -u "$AGENT_USER" -H mysql -N -e 'SELECT VERSION()' 2>/dev/null)"
	echo "Dernières migrations Flyway appliquées :"
	sudo -u "$AGENT_USER" -H mysql -e \
		"SELECT version, description, installed_on, success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 5" 2>/dev/null \
		| sed 's/^/   /' || echo "   (table flyway_schema_history absente)"
fi

# -----------------------------------------------------------------------------
titre "BILAN"
for l in "${BILAN[@]}"; do
	case "$l" in OK*) vert "$l" ;; KO*) rouge "$l" ;; *) jaune "$l" ;; esac
done
echo
echo "Test depuis le poste Windows :"
echo "   ssh -p 90 -i ~/.ssh/vps-autopilot -o IdentitiesOnly=yes $AGENT_USER@154.0.30.233 \"mysql -N -e 'SELECT COUNT(*) FROM centre'\""
