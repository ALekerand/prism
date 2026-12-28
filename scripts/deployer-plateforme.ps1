<#
.SYNOPSIS
  Déploiement COMPLET de PRISM sur le serveur DTSI depuis ce poste : sauvegarde, build, envoi, installation, contrôles.

.DESCRIPTION
  1. vérifie que les deux dépôts sont propres (rien de non commité) et affiche les versions déployées ;
  2. build backend (mvnw clean package, Java 21) et frontend (ng build --configuration=staging) ;
  3. envoie un paquet unique sur le serveur avec le compte VPS (port 90) ;
  4. sur le serveur, avec sudo (scripts/server/prism-deploiement.sh) :
       - sauvegarde complète (base, WAR, conf, front) — abandon si elle échoue,
       - remplacement du WAR dans /opt/tomcat-prism (service tomcat-prism), attente de l'API, contrôle Flyway,
         RESTAURATION AUTOMATIQUE base + backend si l'API ne démarre pas ou si une migration échoue,
       - installation du frontend dans /var/www/dcspa,
       - contrôles via Apache ;
  5. contrôle depuis ce poste de l'URL publique.

  Vous tapez vous-même le mot de passe SSH (3 fois au plus) et le mot de passe sudo. Rien n'est stocké.
  Tomcat DISMAS (/opt/tomcat) n'est jamais touché.

.EXAMPLE
  .\scripts\deployer-plateforme.ps1                 # backend + frontend
  .\scripts\deployer-plateforme.ps1 -SansFrontend   # backend seul
  .\scripts\deployer-plateforme.ps1 -SansBackend    # frontend seul
#>
param(
  [string]$VpsHost = '154.0.30.233',
  [int]$SshPort = 90,
  [string]$VpsUser = 'vps',
  [string]$IdentityFile = '',
  [string]$UrlPublique = 'http://154.0.30.233:91/dcspa/',
  [switch]$SansBackend,
  [switch]$SansFrontend,
  [switch]$AvecTests
)
$ErrorActionPreference = 'Stop'
if ($SansBackend -and $SansFrontend) { throw 'Rien à déployer.' }

$back = Split-Path $PSScriptRoot -Parent
$front = Join-Path (Split-Path (Split-Path $back -Parent) -Parent) 'prism-frontend'
$ts = Get-Date -Format yyyyMMdd-HHmmss
$work = Join-Path $env:TEMP "prism-deploiement-$ts"
$sshArgs = @('-p', $SshPort); $scpArgs = @('-P', $SshPort)
if ($IdentityFile) {
  $sshArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
  $scpArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
}
$remote = "${VpsUser}@${VpsHost}"

function Test-DepotPropre([string]$dir, [string]$nom) {
  Push-Location $dir
  $eap = $ErrorActionPreference; $ErrorActionPreference = 'Continue'   # PS 5.1 : stderr natif != erreur
  try {
    $sale = git status --porcelain --untracked-files=no
    $head = git log --oneline -1
    $branche = git rev-parse --abbrev-ref HEAD
    $null = git fetch -q origin 2>&1
    $enAvance = git rev-list --count "origin/$branche..HEAD" 2>&1 | Where-Object { $_ -match '^\d+$' }
    $ErrorActionPreference = $eap
    Write-Host ("  {0,-9} {1}  (branche {2})" -f $nom, $head, $branche)
    if ($sale) { throw "$nom : modifications non commitées :`n$($sale -join "`n")`nCommitez-les avant de déployer." }
    if ($enAvance -and [int]$enAvance -gt 0) { Write-Host "  ATTENTION : $enAvance commit(s) de $nom pas encore poussé(s) sur GitHub." -ForegroundColor Yellow }
  } finally { $ErrorActionPreference = $eap; Pop-Location }
}

function Resolve-JavaHome {
  foreach ($c in @($env:JAVA_HOME, 'C:\Program Files\Microsoft\jdk-21*', 'C:\Program Files\Java\jdk-21*', 'C:\Program Files\Eclipse Adoptium\jdk-21*')) {
    if (-not $c) { continue }
    $r = Resolve-Path $c -ErrorAction SilentlyContinue | Select-Object -Last 1
    if ($r -and (Test-Path (Join-Path $r 'bin\java.exe'))) {
      $ErrorActionPreference = 'Continue'
      $v = & (Join-Path $r 'bin\java.exe') -version 2>&1 | Out-String
      $ErrorActionPreference = 'Stop'
      if ($v -match 'version "21') { return $r.Path.TrimEnd('\') }
    }
  }
  throw 'Java 21 introuvable (JAVA_HOME).'
}

Write-Host "=== Déploiement PRISM -> $remote ===" -ForegroundColor Cyan
Write-Host "1/5 Versions à déployer" -ForegroundColor Yellow
if (-not $SansBackend) { Test-DepotPropre $back 'backend' }
if (-not $SansFrontend) { Test-DepotPropre $front 'frontend' }
New-Item -ItemType Directory -Force (Join-Path $work 'paquet\outils') | Out-Null
$paquet = Join-Path $work 'paquet'

Write-Host "2/5 Build" -ForegroundColor Yellow
$flyway = 0
if (-not $SansBackend) {
  $env:JAVA_HOME = Resolve-JavaHome
  Push-Location $back
  try {
    $goal = if ($AvecTests) { @('clean', 'package') } else { @('clean', 'package', '-DskipTests') }
    & .\mvnw.cmd -q -B @goal
    if ($LASTEXITCODE -ne 0) { throw "Build backend en échec (code $LASTEXITCODE)" }
  } finally { Pop-Location }
  Copy-Item (Join-Path $back 'target\prism.war') (Join-Path $paquet 'prism.war')
  $flyway = (Get-ChildItem (Join-Path $back 'src\main\resources\db\migration') -Filter 'V*__*.sql' |
    ForEach-Object { [int]($_.Name -replace '^V(\d+)__.*', '$1') } | Measure-Object -Maximum).Maximum
  Write-Host ("  prism.war : {0:N1} Mo, migrations jusqu'à V{1}" -f ((Get-Item (Join-Path $paquet 'prism.war')).Length / 1MB), $flyway) -ForegroundColor Green
}
if (-not $SansFrontend) {
  Push-Location $front
  try {
    if (-not (Test-Path 'node_modules')) { npm ci; if ($LASTEXITCODE -ne 0) { throw 'npm ci en échec' } }
    npm run build -- --configuration=staging
    if ($LASTEXITCODE -ne 0) { throw "Build frontend en échec (code $LASTEXITCODE)" }
  } finally { Pop-Location }
  $src = Join-Path $front 'dist\prism_front\browser'
  if (-not (Test-Path (Join-Path $src 'index.html'))) { $src = Join-Path $front 'dist\prism_front' }
  Copy-Item $src (Join-Path $paquet 'front') -Recurse
  $main = [regex]::Match((Get-Content (Join-Path $paquet 'front\index.html') -Raw), 'main-[A-Z0-9]+\.js').Value
  Write-Host "  frontend : $main" -ForegroundColor Green
}
foreach ($s in 'prism-sauvegarde.sh', 'prism-restauration.sh', 'prism-deploiement.sh') {
  Copy-Item (Join-Path $PSScriptRoot "server\$s") (Join-Path $paquet "outils\$s")
}
$tar = Join-Path $work "prism-deploiement-$ts.tar"
& tar -cf $tar -C $paquet .
if ($LASTEXITCODE -ne 0) { throw 'Création du paquet en échec' }

Write-Host ("3/5 Envoi du paquet ({0:N1} Mo) — mot de passe SSH" -f ((Get-Item $tar).Length / 1MB)) -ForegroundColor Yellow
$rtar = "/tmp/prism-deploiement-$ts.tar"
& scp @scpArgs $tar "${remote}:$rtar"
if ($LASTEXITCODE -ne 0) { throw "Envoi en échec (code $LASTEXITCODE)" }

Write-Host "4/5 Installation sur le serveur — mot de passe SSH puis sudo" -ForegroundColor Yellow
$rdir = "/tmp/prism-deploiement-$ts"
$opts = @()
if (-not $SansBackend) { $opts += "--war $rdir/prism.war --flyway $flyway" }
if (-not $SansFrontend) { $opts += "--front $rdir/front" }
$cmd = "set -e; rm -f /tmp/prism-plateforme-*.tar; mkdir -m 700 $rdir; tar -xf $rtar -C $rdir; rm -f $rtar; sed -i 's/\r`$//' $rdir/outils/*.sh;" +
       " sudo install -d -m 700 /var/backups/prism/outils;" +
       " sudo install -m 700 $rdir/outils/*.sh /var/backups/prism/outils/;" +
       " set +e; sudo bash /var/backups/prism/outils/prism-deploiement.sh $($opts -join ' '); rc=`$?; rm -rf $rdir; exit `$rc"
& ssh -t @sshArgs $remote $cmd
$rc = $LASTEXITCODE
Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue

Write-Host "5/5 Contrôle de l'URL publique" -ForegroundColor Yellow
try {
  $r = Invoke-WebRequest -Uri $UrlPublique -UseBasicParsing -TimeoutSec 20
  $live = [regex]::Match($r.Content, 'main-[A-Z0-9]+\.js').Value
  Write-Host "  $UrlPublique : HTTP $($r.StatusCode), $live" -ForegroundColor Green
  if ($main -and $live -ne $main) { Write-Host "  ATTENTION : bundle en ligne ($live) différent du build ($main) — cache navigateur/Apache ?" -ForegroundColor Yellow }
} catch { Write-Host "  $UrlPublique injoignable depuis ce poste : $($_.Exception.Message)" -ForegroundColor Yellow }

Write-Host ""
switch ($rc) {
  0 { Write-Host "DÉPLOIEMENT OK." -ForegroundColor Green }
  3 { Write-Host "DÉPLOIEMENT EN ÉCHEC — l'ancienne version a été restaurée automatiquement (voir le journal ci-dessus)." -ForegroundColor Red }
  default { Write-Host "DÉPLOIEMENT EN ÉCHEC (code $rc) — lire le BILAN ci-dessus." -ForegroundColor Red }
}
exit $rc
