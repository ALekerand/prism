<#
.SYNOPSIS
  Pose sur le serveur DTSI les accès de l'agent (lecture seule), en une commande depuis ce poste.

.DESCRIPTION
  1. envoie scripts/server/dtsi-acces-agent.sh sur le serveur avec VOTRE compte VPS (scp, port 90) ;
  2. l'exécute avec sudo (vous tapez vous-même le mot de passe SSH puis le mot de passe sudo) ;
  3. teste depuis ce poste la connexion de l'agent : ssh agentuser + lecture de prism_bd.

  Aucun mot de passe n'est stocké ni affiché. La clé posée est la clé PUBLIQUE ~/.ssh/vps-autopilot.pub.

.EXAMPLE
  .\scripts\poser-acces-serveur.ps1
  .\scripts\poser-acces-serveur.ps1 -VpsUser vps -IdentityFile $HOME\.ssh\id_ed25519
#>
param(
  [string]$VpsHost = '154.0.30.233',
  [int]$SshPort = 90,
  [string]$VpsUser = 'vps',
  [string]$IdentityFile = '',
  [string]$AgentKey = "$HOME\.ssh\vps-autopilot"
)
$ErrorActionPreference = 'Stop'

if ($SshPort -eq 22) { throw "Port 22 = autre machine (empreinte EXFNX...). Le serveur DTSI de dev est sur le port 90." }
$pubFile = "$AgentKey.pub"
if (-not (Test-Path $pubFile)) { throw "Clé publique introuvable : $pubFile" }
$pub = (Get-Content $pubFile -Raw).Trim()
if ($pub -notmatch '^(ssh-ed25519|ssh-rsa|ecdsa-sha2-\S+) [A-Za-z0-9+/=]+( \S+)?$') { throw "Contenu inattendu dans $pubFile" }

$script = Join-Path $PSScriptRoot 'server\dtsi-acces-agent.sh'
$remoteSh = "/tmp/dtsi-acces-agent-$(Get-Date -Format yyyyMMddHHmmss).sh"
$sshArgs = @('-p', $SshPort); $scpArgs = @('-P', $SshPort)
if ($IdentityFile) {
  $sshArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
  $scpArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
}
$remote = "${VpsUser}@${VpsHost}"

Write-Host "1/3 Envoi du script sur $remote (port $SshPort)..." -ForegroundColor Yellow
& scp @scpArgs $script "${remote}:$remoteSh"
if ($LASTEXITCODE -ne 0) { throw "scp échoué (code $LASTEXITCODE)" }

Write-Host "2/3 Exécution avec sudo (tapez votre mot de passe sudo quand il est demandé)..." -ForegroundColor Yellow
# sed : retire d'éventuels retours chariot Windows ; le script est supprimé après exécution.
$cmd = "sed -i 's/\r`$//' $remoteSh && sudo bash $remoteSh '$pub'; rc=`$?; rm -f $remoteSh; exit `$rc"
& ssh -t @sshArgs $remote $cmd
if ($LASTEXITCODE -ne 0) { Write-Host "Le script serveur a signalé une erreur (code $LASTEXITCODE) : lire le BILAN ci-dessus." -ForegroundColor Red }

Write-Host "3/3 Test de connexion de l'agent (agentuser, clé vps-autopilot, sans mot de passe)..." -ForegroundColor Yellow
$out = & ssh -p $SshPort -i $AgentKey -o IdentitiesOnly=yes -o BatchMode=yes -o ConnectTimeout=15 "agentuser@$VpsHost" "mysql -N -e 'SELECT COUNT(*) FROM centre'" 2>&1
if ($LASTEXITCODE -eq 0) {
  Write-Host "OK : l'agent se connecte et lit prism_bd ($out centres)." -ForegroundColor Green
} else {
  Write-Host "KO : $out" -ForegroundColor Red
}
