# Copie le build Angular staging vers /var/www/dcspa sur le VPS DTSI.
# Prérequis : OpenSSH client, accès SSH nebdev@154.0.30.233 port 90 (clé dans authorized_keys).
param(
  [string]$VpsHost = '154.0.30.233',
  [int]$SshPort = 90,
  [string]$VpsUser = 'nebdev',
  [string]$FrontSource = '',
  [string]$IdentityFile = ''
)

$ErrorActionPreference = 'Stop'
$aenf = Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $PSScriptRoot))
if (-not $FrontSource) {
  $browser = Join-Path $aenf 'prism-frontend\dist\prism_front\browser'
  $fallback = Join-Path $aenf 'prism-frontend\dist\prism_front'
  $FrontSource = if (Test-Path $browser) { $browser } else { $fallback }
}
if (-not (Test-Path (Join-Path $FrontSource 'index.html'))) {
  throw "Build introuvable. Lancez: cd prism-frontend; npm ci; npm run build -- --configuration=staging`nAttendu: $FrontSource\index.html"
}

$index = Get-Content (Join-Path $FrontSource 'index.html') -Raw
if ($index -notmatch 'main-([A-Z0-9]+)\.js') {
  Write-Warning 'index.html sans main-*.js — vérifiez le build.'
} else {
  Write-Host "Bundle local : main-$($matches[1]).js" -ForegroundColor Cyan
}

$sshArgs = @('-p', $SshPort)
$scpArgs = @('-P', $SshPort)
if ($IdentityFile -and (Test-Path $IdentityFile)) {
  $sshArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
  $scpArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
}

$remote = "${VpsUser}@${VpsHost}"
$remoteTmp = '/tmp/prism-front-upload'

Write-Host "Transfert vers ${remote}:${remoteTmp} (port $SshPort)..." -ForegroundColor Yellow
& scp @scpArgs -r "$FrontSource\*" "${remote}:${remoteTmp}/"
if ($LASTEXITCODE -ne 0) {
  throw "scp a échoué (code $LASTEXITCODE). Vérifiez clé SSH, utilisateur $VpsUser, port $SshPort."
}

$installScript = @'
set -euo pipefail
sudo mkdir -p /var/www/dcspa
sudo rsync -a --delete /tmp/prism-front-upload/ /var/www/dcspa/
rm -rf /tmp/prism-front-upload
grep -o 'main-[A-Z0-9]*\.js' /var/www/dcspa/index.html | head -1
echo "PRISM front installé dans /var/www/dcspa"
'@

Write-Host 'Installation sur le serveur (rsync vers /var/www/dcspa)...' -ForegroundColor Yellow
& ssh @sshArgs $remote $installScript
if ($LASTEXITCODE -ne 0) {
  throw "ssh install a échoué (code $LASTEXITCODE). Droits sudo ou chemin /var/www/dcspa ?"
}

Write-Host "`nVérifiez: http://${VpsHost}:91/dcspa/" -ForegroundColor Green
Write-Host "Le fichier main-*.js dans index.html doit correspondre au build local." -ForegroundColor Green
