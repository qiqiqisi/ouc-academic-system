param([string]$MySqlHome = 'C:\Program Files\MySQL\MySQL Server 9.1')
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
if ((Get-Location).Path -ne $projectRoot) { throw 'Run from the project root.' }
$mysqld = Join-Path $MySqlHome 'bin\mysqld.exe'
$mysql = Join-Path $MySqlHome 'bin\mysql.exe'
if (!(Test-Path -LiteralPath $mysqld)) { throw 'MySQL 9.1 binaries not found.' }
$listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Loopback, 13391)
try { $listener.Start() } finally { $listener.Stop() }
$runId = (Get-Date -Format 'yyyyMMdd_HHmmss_fff')
$runDir = Join-Path $projectRoot ".local\mysql-$runId"
New-Item -ItemType Directory -Path $runDir | Out-Null
$dataDir = Join-Path $runDir 'data'
& $mysqld --no-defaults --initialize-insecure "--basedir=$MySqlHome" "--datadir=$dataDir" "--log-error=$runDir\initialize.log"
if ($LASTEXITCODE -ne 0) { throw 'MySQL initialization failed; inspect ignored local log.' }
$server = $null
try {
    $server = Start-Process -FilePath $mysqld -ArgumentList @('--no-defaults',"--basedir=`"$MySqlHome`"","--datadir=`"$dataDir`"",'--bind-address=127.0.0.1','--port=13391','--mysqlx=OFF','--skip-log-bin',"--log-error=`"$runDir\server.log`"") -WindowStyle Hidden -PassThru
    $ready = $false
    for ($i=0; $i -lt 60; $i++) {
        try { $tcp = New-Object System.Net.Sockets.TcpClient; $tcp.Connect('127.0.0.1',13391); $tcp.Close(); $ready=$true; break } catch { Start-Sleep -Milliseconds 500 }
    }
    if (!$ready) { throw 'Isolated MySQL did not become ready.' }
    # Fresh isolated instance only. Randomize root immediately; never print/persist credentials.
    $rootSecret = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
    $schema = 'ouc_verify_' + $runId
    "ALTER USER 'root'@'localhost' IDENTIFIED BY '$rootSecret'; CREATE DATABASE $schema CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;" | & $mysql --no-defaults --host=127.0.0.1 --port=13391 --user=root --default-character-set=utf8mb4
    if ($LASTEXITCODE -ne 0) { throw 'Isolated schema bootstrap failed.' }
    $env:TEST_DB_URL = "jdbc:mysql://127.0.0.1:13391/${schema}?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
    $env:TEST_DB_USERNAME = 'root'
    $env:TEST_DB_PASSWORD = $rootSecret
    Push-Location (Join-Path $projectRoot 'backend')
    try {
        & .\mvnw.cmd --batch-mode --no-transfer-progress test
        $testExit=$LASTEXITCODE
        if ($testExit -eq 0) {
            $env:FLYWAY_URL=$env:TEST_DB_URL
            $env:FLYWAY_USERNAME=$env:TEST_DB_USERNAME
            $env:FLYWAY_PASSWORD=$rootSecret
            & .\mvnw.cmd --batch-mode --no-transfer-progress flyway:migrate flyway:info flyway:validate flyway:migrate
            $testExit=$LASTEXITCODE
        }
    } finally { Pop-Location }
    if ($testExit -ne 0) { throw 'Database tests failed. See backend/target/surefire-reports.' }
} finally {
    if ($server -and !$server.HasExited) {
        if ($rootSecret) {
            $env:MYSQL_PWD=$rootSecret
            & (Join-Path $MySqlHome 'bin\mysqladmin.exe') --no-defaults --host=127.0.0.1 --port=13391 --user=root shutdown
            Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue
            $server.WaitForExit(10000) | Out-Null
        }
        if (!$server.HasExited) { Stop-Process -Id $server.Id -Force }
    }
    Remove-Item Env:\TEST_DB_PASSWORD,Env:\TEST_DB_USERNAME,Env:\TEST_DB_URL,Env:\FLYWAY_URL,Env:\FLYWAY_USERNAME,Env:\FLYWAY_PASSWORD -ErrorAction SilentlyContinue
    $rootSecret=$null
    Write-Output "Isolated MySQL stopped. Local evidence: $runDir"
}
