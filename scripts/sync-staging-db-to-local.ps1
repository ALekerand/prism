<#
.SYNOPSIS
  Copie la base du staging (VPS) dans la base MySQL locale, pour travailler sur les données réelles.

.DESCRIPTION
  1. Sauvegarde la base locale (backups\prism_bd-local-AAAAMMJJ-HHmm.sql) : retour arrière possible.
  2. Export distant en LECTURE SEULE (mysqldump --single-transaction : aucun verrou, aucune écriture sur le serveur)
     vers un fichier temporaire du VPS (droits 600), rapatrié par scp puis effacé du VPS.
  3. Remplace la base locale par cet export.

  Les mots de passe (SSH et MySQL du serveur) sont saisis ici, au clavier : ils ne sont ni affichés,
  ni écrits dans un fichier, ni passés en ligne de commande (le mot de passe MySQL transite par l'entrée standard SSH).

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\sync-staging-db-to-local.ps1
  powershell -ExecutionPolicy Bypass -File scripts\sync-staging-db-to-local.ps1 -IdentityFile $HOME\.ssh\id_ed25519
#>
param(
  [string]$VpsHost = '154.0.30.233',
  [int]$SshPort = 90,
  # Par défaut : compte de l'agent (clé, sans mot de passe) + compte MySQL en lecture seule posé par
  # scripts/poser-acces-serveur.ps1. Ancien mode : -VpsUser vps -IdentityFile '' -RemoteDbUser prism_user.
  [string]$VpsUser = 'agentuser',
  [string]$IdentityFile = "$HOME\.ssh\vps-autopilot",
  [string]$RemoteDb = 'prism_bd',
  [string]$RemoteDbUser = 'prism_ro',
  [string]$LocalDb = 'prism_bd',
  [string]$LocalDbUser = 'root',
  [string]$MysqlBin = 'C:\laragon\bin\mysql\mysql-8.0.30-winx64\bin',
  [switch]$SkipLocalBackup
)
$ErrorActionPreference = 'Stop'
$mysql = Join-Path $MysqlBin 'mysql.exe'
$mysqldump = Join-Path $MysqlBin 'mysqldump.exe'
foreach ($exe in @($mysql, $mysqldump)) { if (-not (Test-Path $exe)) { throw "Introuvable : $exe (paramètre -MysqlBin)" } }

$root = Split-Path -Parent $PSScriptRoot
$backupDir = Join-Path $root 'backups'
New-Item -ItemType Directory -Force $backupDir | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmm'

$sshArgs = @('-p', $SshPort)
$scpArgs = @('-P', $SshPort)
if ($IdentityFile) {
  $sshArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
  $scpArgs += @('-i', $IdentityFile, '-o', 'IdentitiesOnly=yes')
}
$remote = "${VpsUser}@${VpsHost}"

# 1. Sauvegarde locale
if (-not $SkipLocalBackup) {
  $localBackup = Join-Path $backupDir "prism_bd-local-$stamp.sql"
  Write-Host "1/3 Sauvegarde de la base locale -> $localBackup" -ForegroundColor Yellow
  & cmd /c "`"$mysqldump`" -u$LocalDbUser --column-statistics=0 --single-transaction --routines --triggers --default-character-set=utf8mb4 $LocalDb > `"$localBackup`""
  if ($LASTEXITCODE -ne 0) { throw "Sauvegarde locale échouée (code $LASTEXITCODE)" }
}

# 2. Export distant (lecture seule)
if ($RemoteDbUser -eq 'prism_ro') {
  $plain = ''  # identifiants dans ~agentuser/.my.cnf sur le serveur
} else {
  $sec = Read-Host -AsSecureString "Mot de passe MySQL de '$RemoteDbUser' sur le serveur (vide si ~/.my.cnf)"
  $plain = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
}
$remoteSql = "/tmp/prism_bd-export-$stamp.sql"
$remoteTmp = "$remoteSql.gz"
# Mot de passe vide : on n'exporte pas MYSQL_PWD, mysqldump lit ~/.my.cnf (compte prism_ro posé par scripts/server/dtsi-acces-agent.sh).
# Pas de « mysqldump | gzip » : dans un tube, l'échec de mysqldump serait masqué par le succès de gzip.
$remoteCmd = "umask 077; IFS= read -r P; if [ -n `"`$P`" ]; then export MYSQL_PWD=`"`$P`"; fi; " +
  "mysqldump -u $RemoteDbUser --single-transaction --quick --routines --triggers --no-tablespaces " +
  "--default-character-set=utf8mb4 $RemoteDb > $remoteSql && gzip -f $remoteSql && echo EXPORT_OK || { rm -f $remoteSql; exit 1; }"
Write-Host "2/3 Export de $RemoteDb sur $remote (port $SshPort), en lecture seule..." -ForegroundColor Yellow
$out = $plain | & ssh @sshArgs $remote $remoteCmd
$plain = $null
if ($LASTEXITCODE -ne 0 -or ($out -notcontains 'EXPORT_OK')) { throw "Export distant échoué (code $LASTEXITCODE) : $out" }

$localGz = Join-Path $backupDir "prism_bd-staging-$stamp.sql.gz"
& scp @scpArgs "${remote}:${remoteTmp}" $localGz
$scpCode = $LASTEXITCODE
& ssh @sshArgs $remote "rm -f $remoteTmp" | Out-Null
if ($scpCode -ne 0) { throw "Téléchargement scp échoué (code $scpCode)" }

$localSql = $localGz -replace '\.gz$', ''
$in = [IO.File]::OpenRead($localGz)
$gz = New-Object IO.Compression.GZipStream($in, [IO.Compression.CompressionMode]::Decompress)
$outFile = [IO.File]::Create($localSql)
$gz.CopyTo($outFile); $outFile.Close(); $gz.Close(); $in.Close()
Write-Host ("   Export reçu : {0:N1} Mo" -f ((Get-Item $localSql).Length / 1MB))

# Garde-fou : on ne touche pas à la base locale si l'export n'est pas un dump complet de PRISM.
$len = (Get-Item $localSql).Length
$tail = if ($len -gt 0) { $fs = [IO.File]::OpenRead($localSql); $n = [Math]::Min(4096, $len); $fs.Seek(-$n, 'End') | Out-Null; $buf = New-Object byte[] $n; $fs.Read($buf, 0, $n) | Out-Null; $fs.Close(); [Text.Encoding]::UTF8.GetString($buf) } else { '' }
$hasCentre = $len -gt 0 -and (Select-String -Path $localSql -Pattern 'CREATE TABLE `centre`' -SimpleMatch -Quiet)
if ($len -lt 100KB -or $tail -notmatch 'Dump completed' -or -not $hasCentre) {
  throw "Export incomplet ou vide ($len octets) : base locale NON modifiée. Fichier : $localSql"
}

# 3. Import local
Write-Host "3/3 Remplacement de la base locale $LocalDb..." -ForegroundColor Yellow
function Restore-LocalBackup {
  if ($localBackup -and (Test-Path $localBackup)) {
    Write-Host "Restauration de la sauvegarde locale $localBackup..." -ForegroundColor Red
    & $mysql "-u$LocalDbUser" -e "DROP DATABASE IF EXISTS ``$LocalDb``; CREATE DATABASE ``$LocalDb`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
    & cmd /c "`"$mysql`" -u$LocalDbUser --default-character-set=utf8mb4 $LocalDb < `"$localBackup`""
  }
}
& $mysql "-u$LocalDbUser" -e "DROP DATABASE IF EXISTS ``$LocalDb``; CREATE DATABASE ``$LocalDb`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
if ($LASTEXITCODE -ne 0) { throw "Recréation de la base locale échouée" }
& cmd /c "`"$mysql`" -u$LocalDbUser --default-character-set=utf8mb4 $LocalDb < `"$localSql`""
if ($LASTEXITCODE -ne 0) { Restore-LocalBackup; throw "Import local échoué (code $LASTEXITCODE) : base locale restaurée depuis $localBackup" }

# Procédures utilitaires des migrations (V1) : absentes du dump si le compte distant ne peut pas lire les routines.
$helpers = Join-Path $root 'src\main\resources\db\migration\V1__prism_sql_helpers.sql'
& cmd /c "`"$mysql`" -u$LocalDbUser $LocalDb < `"$helpers`""
if ($LASTEXITCODE -ne 0) { Write-Host "Attention : procédures V1 non recréées (code $LASTEXITCODE)" -ForegroundColor Red }

& $mysql "-u$LocalDbUser" $LocalDb -N -e "SELECT CONCAT('centres=', (SELECT COUNT(*) FROM centre), ' utilisateurs=', (SELECT COUNT(*) FROM app_user), ' promoteurs=', (SELECT COUNT(*) FROM promoteur))"
Write-Host "Terminé. Base locale = copie du staging ($stamp). Redémarrez le backend local." -ForegroundColor Green
if (-not $SkipLocalBackup) { Write-Host "Retour arrière : mysql -uroot $LocalDb < `"$localBackup`"" }
