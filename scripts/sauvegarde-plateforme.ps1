<#
.SYNOPSIS
  Sauvegarde COMPLÈTE de la plateforme PRISM en service sur le serveur DTSI, avec une copie rapatriée sur ce poste.

.DESCRIPTION
  1. envoie scripts/server/prism-sauvegarde.sh et prism-restauration.sh sur le serveur (compte VPS, port 90)
     et les installe dans /var/backups/prism/outils (root) ;
  2. lance la sauvegarde avec sudo -> /var/backups/prism/plateforme-AAAAMMJJ-HHMMSS/ sur le serveur :
     base complète (avec procédures), WAR + conf Tomcat PRISM, /etc/prism, frontend, Apache/systemd, MANIFEST ;
  3. rapatrie une copie dans backups/ (ignoré par git) et vérifie les empreintes SHA-256 ;
  4. supprime l'archive temporaire de /tmp sur le serveur (la sauvegarde serveur est conservée).

  Rien n'est arrêté ni modifié sur la plateforme. Vous tapez vous-même les mots de passe SSH / sudo.

  RESTAURATION (sur le serveur, en cas de problème) :
    sudo bash /var/backups/prism/outils/prism-restauration.sh plateforme-AAAAMMJJ-HHMMSS tout
    (ou base | backend | frontend ; une sauvegarde de l'état courant est faite avant)

.EXAMPLE
  .\scripts\sauvegarde-plateforme.ps1
#>
param(
  [string]$VpsHost = '154.0.30.233',
  [int]$SshPort = 90,
  [string]$VpsUser = 'vps',
  [string]$IdentityFile = '',
  [string]$LocalDir = (Join-Path (Split-Path $PSScriptRoot -Parent) 'backups')
)
$ErrorActionPreference = 'Stop'

$sshArgs = @('-p', $SshPort); $scpArgs = @('-P', $SshPort)
if ($IdentityFile) {
  $sshArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
  $scpArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
}
$remote = "${VpsUser}@${VpsHost}"
$tmp = "/tmp/prism-outils-$(Get-Date -Format yyyyMMddHHmmss)"
$scripts = @('prism-sauvegarde.sh', 'prism-restauration.sh') | ForEach-Object { Join-Path $PSScriptRoot "server\$_" }

Write-Host "1/4 Envoi des scripts sur $remote (port $SshPort)..." -ForegroundColor Yellow
& ssh @sshArgs $remote "mkdir -m 700 $tmp"
if ($LASTEXITCODE -ne 0) { throw "ssh échoué (code $LASTEXITCODE)" }
& scp @scpArgs @scripts "${remote}:$tmp/"
if ($LASTEXITCODE -ne 0) { throw "scp échoué (code $LASTEXITCODE)" }

Write-Host "2/4 Sauvegarde sur le serveur (tapez votre mot de passe sudo quand il est demandé)..." -ForegroundColor Yellow
$cmd = "rm -f /tmp/prism-plateforme-*.tar; sed -i 's/\r`$//' $tmp/*.sh" +
       " && sudo install -d -m 700 /var/backups/prism/outils" +
       " && sudo install -m 700 $tmp/prism-sauvegarde.sh $tmp/prism-restauration.sh /var/backups/prism/outils/" +
       " && sudo bash /var/backups/prism/outils/prism-sauvegarde.sh $VpsUser; rc=`$?; rm -rf $tmp; exit `$rc"
& ssh -t @sshArgs $remote $cmd
$rc = $LASTEXITCODE
if ($rc -ne 0) {
  Write-Host "La sauvegarde serveur signale un problème (code $rc) : lire le BILAN ci-dessus." -ForegroundColor Red
  if ($rc -ne 2) { exit $rc }   # 2 = sauvegarde incomplète mais présente : on la rapatrie quand même
}

Write-Host "3/4 Rapatriement de la copie dans $LocalDir ..." -ForegroundColor Yellow
New-Item -ItemType Directory -Force $LocalDir | Out-Null
$dl = Join-Path $LocalDir "_telechargement-$(Get-Date -Format yyyyMMddHHmmss)"
New-Item -ItemType Directory -Force $dl | Out-Null
& scp @scpArgs "${remote}:/tmp/prism-plateforme-*.tar" "$dl/"
if ($LASTEXITCODE -ne 0) { throw "Rapatriement échoué (code $LASTEXITCODE) : la sauvegarde reste sur le serveur dans /var/backups/prism." }
$tar = Get-ChildItem $dl -Filter 'prism-plateforme-*.tar' | Select-Object -First 1
& tar -xf $tar.FullName -C $LocalDir
if ($LASTEXITCODE -ne 0) { throw "Extraction échouée : archive conservée dans $dl" }
$nom = $tar.BaseName -replace '^prism-', ''
$dest = Join-Path $LocalDir $nom

$manifest = Get-Content (Join-Path $dest 'MANIFEST.txt')
$erreurs = 0
foreach ($l in $manifest) {
  if ($l -match '^([0-9a-f]{64})\s+\*?(.+)$') {
    $h = (Get-FileHash (Join-Path $dest $Matches[2]) -Algorithm SHA256).Hash.ToLower()
    if ($h -eq $Matches[1]) { Write-Host "  [OK] $($Matches[2])" } else { Write-Host "  [KO] $($Matches[2]) empreinte différente" -ForegroundColor Red; $erreurs++ }
  }
}
Remove-Item -Recurse -Force $dl

Write-Host "4/4 Suppression de l'archive temporaire sur le serveur..." -ForegroundColor Yellow
& ssh @sshArgs $remote "rm -f /tmp/prism-plateforme-*.tar"

Write-Host ""
if ($erreurs -eq 0 -and $rc -eq 0) {
  Write-Host "OK : sauvegarde complète sur le serveur (/var/backups/prism/$nom) et sur ce poste ($dest)." -ForegroundColor Green
} else {
  Write-Host "ATTENTION : sauvegarde incomplète ou altérée ($erreurs erreur(s) d'empreinte, code serveur $rc)." -ForegroundColor Red
}
Write-Host "Restauration sur le serveur : sudo bash /var/backups/prism/outils/prism-restauration.sh $nom tout"
