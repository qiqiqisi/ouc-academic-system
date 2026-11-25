param(
    [string]$MySqlHome = 'C:\Program Files\MySQL\MySQL Server 9.1',
    [int]$FrontPort = 5173,
    [int]$ApiPort = 8080,
    [int]$MySqlPort = 13392,
    [switch]$Verify,
    [switch]$Demo
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$frontend = Join-Path $root 'ouc-academic-system'
$backend = Join-Path $root 'backend'
$mysql = Join-Path $MySqlHome 'bin/mysql.exe'
$mysqld = Join-Path $MySqlHome 'bin/mysqld.exe'
$mysqladmin = Join-Path $MySqlHome 'bin/mysqladmin.exe'
foreach ($path in @($mysqld, $mysql, $mysqladmin)) {
    if (!(Test-Path -LiteralPath $path)) { throw "MySQL 9.1 binary missing. Pass -MySqlHome with the installation directory." }
}
$javaHome = $env:JAVA_HOME
if (!$javaHome) {
    $javaOnPath = (Get-Command java.exe -ErrorAction Stop).Source
    # Resolve the JVM itself. The Oracle javapath launcher can spawn another process.
    $javaHome = & {
        $ErrorActionPreference = 'Continue'
        & $javaOnPath '-XshowSettings:properties' '-version' 2>&1 | ForEach-Object {
            if ([string]$_ -match '^\s*java\.home\s*=\s*(.+)$') { $Matches[1].Trim() }
        } | Select-Object -First 1
    }
}
if (!$javaHome) { throw 'Could not find JDK. Set JAVA_HOME to your JDK 19 directory.' }
$java = Join-Path $javaHome 'bin/java.exe'
if (!(Test-Path -LiteralPath (Join-Path $javaHome 'bin/javac.exe'))) { throw 'Set JAVA_HOME to the JDK 19 directory.' }
$node = (Get-Command node.exe -ErrorAction Stop).Source
$npm = (Get-Command npm.cmd -ErrorAction Stop).Source
$verifyPython = Join-Path $root '.local/venv/Scripts/python.exe'
if ($Verify -and !(Test-Path -LiteralPath $verifyPython)) { throw 'Install the Playwright environment as described in README.md.' }
$instance = if ($Verify) { 'app-verify-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff') } elseif ($Demo) { 'app-demo' } else { 'app-local' }
$runDir = Join-Path $root ".local/$instance"
$dataDir = Join-Path $runDir 'mysql-data'
$credentialsPath = Join-Path $runDir 'settings.clixml'
$provisionMark = Join-Path $runDir 'mysql-configured'
$nodeScript = Join-Path $frontend 'node_modules/vite/bin/vite.js'
$jar = Join-Path $backend 'target/academic-system-0.2.0.jar'
$owned = [System.Collections.Generic.List[System.Diagnostics.Process]]::new()
$envNames = @('DB_URL','DB_USERNAME','DB_PASSWORD','APP_ENCRYPTION_KEY','SERVER_PORT','SERVER_ADDRESS',
    'COOKIE_SECURE','FRONTEND_ORIGIN','OUC_LOCAL_API_TARGET','VITE_API_BASE_URL','FLYWAY_URL','FLYWAY_USERNAME',
    'FLYWAY_PASSWORD','OUC_BOOTSTRAP_USERNAME','OUC_BOOTSTRAP_PASSWORD','OUC_TEST_BASE','OUC_TEST_EVIDENCE',
    'OUC_TEST_API_BASE','OUC_DEMO_PASSWORD','MYSQL_PWD','JAVA_HOME')
$previous = @{}
foreach ($name in $envNames) { $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }

function New-RandomHex {
    $bytes = New-Object byte[] 32
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes); return [BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant() }
    finally { $generator.Dispose(); [Array]::Clear($bytes, 0, $bytes.Length) }
}
function ClearText([Security.SecureString]$secret) {
    $buffer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
    try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($buffer) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($buffer) }
}
function Assert-FreePort([int]$port) {
    $socket = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $port)
    try { $socket.Start() }
    catch { throw "Port $port is in use. Stop its owner or pass another port to this script." }
    finally { $socket.Stop() }
}
function Wait-LocalPort([int]$port, [System.Diagnostics.Process]$process, [string]$name) {
    foreach ($attempt in 1..90) {
        if ($process.HasExited) { throw "$name exited. Check .local/$instance logs." }
        $connection = [Net.Sockets.TcpClient]::new()
        try { $connection.Connect('127.0.0.1', $port); return }
        catch { Start-Sleep -Milliseconds 500 }
        finally { $connection.Dispose() }
    }
    throw "$name did not start. Check .local/$instance logs."
}
function Invoke-MySql([string]$statement, [string]$rootPassword, [switch]$AllowFailure) {
    $env:MYSQL_PWD = $rootPassword
    try {
        if ($AllowFailure) {
            $ErrorActionPreference = 'Continue'
            $null = $statement | & $mysql --no-defaults --protocol=TCP --host=127.0.0.1 "--port=$MySqlPort" --user=root --default-character-set=utf8mb4 --batch --skip-column-names 2>$null
            return ($LASTEXITCODE -eq 0)
        }
        $statement | & $mysql --no-defaults --protocol=TCP --host=127.0.0.1 "--port=$MySqlPort" --user=root --default-character-set=utf8mb4 --batch --skip-column-names
        if ($LASTEXITCODE -ne 0) { throw 'Local database setup failed.' }
    } finally { Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue }
}
function Start-Owned([string]$file, [string[]]$arguments, [string]$name, [string]$directory) {
    $stdout = Join-Path $runDir "$name.stdout.log"
    $stderr = Join-Path $runDir "$name.stderr.log"
    $process = Start-Process -FilePath $file -ArgumentList $arguments -WorkingDirectory $directory -PassThru -WindowStyle Hidden -RedirectStandardOutput $stdout -RedirectStandardError $stderr
    $owned.Add($process)
    return $process
}

$server = $null
$rootPassword = $null
try {
    $env:JAVA_HOME = $javaHome
    if (@($FrontPort, $ApiPort, $MySqlPort | Sort-Object -Unique).Count -ne 3) { throw 'Ports must differ.' }
    foreach ($port in @($FrontPort, $ApiPort, $MySqlPort)) { Assert-FreePort $port }
    New-Item -ItemType Directory -Path $runDir -Force | Out-Null
    Push-Location $backend
    try {
        & .\mvnw.cmd -B -ntp '-Dmaven.test.skip=true' package
        if ($LASTEXITCODE -ne 0) { throw 'Backend build failed.' }
    } finally { Pop-Location }
    if (!(Test-Path -LiteralPath $nodeScript)) {
        Push-Location $frontend
        try {
            & $npm ci
            if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
        } finally { Pop-Location }
    }
    if (!(Test-Path -LiteralPath $credentialsPath)) {
        if (Test-Path -LiteralPath $dataDir) { throw 'Database exists but local credential file is missing. Keep the data and recover settings.clixml.' }
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        $key = New-Object byte[] 32
        try {
            $rng.GetBytes($key)
            [pscustomobject]@{
                Root = (ConvertTo-SecureString (New-RandomHex) -AsPlainText -Force)
                Migrator = (ConvertTo-SecureString (New-RandomHex) -AsPlainText -Force)
                Runtime = (ConvertTo-SecureString (New-RandomHex) -AsPlainText -Force)
                Encryption = (ConvertTo-SecureString ([Convert]::ToBase64String($key)) -AsPlainText -Force)
            } | Export-Clixml -LiteralPath "$credentialsPath.new"
            Move-Item -LiteralPath "$credentialsPath.new" -Destination $credentialsPath
        } finally { $rng.Dispose(); [Array]::Clear($key, 0, $key.Length) }
    }
    $settings = Import-Clixml -LiteralPath $credentialsPath
    $rootPassword = ClearText $settings.Root
    if (!(Test-Path -LiteralPath $dataDir)) {
        & $mysqld --no-defaults --initialize-insecure "--basedir=$MySqlHome" "--datadir=$dataDir" "--log-error=$runDir\mysql-init.log"
        if ($LASTEXITCODE -ne 0) { throw 'MySQL initialization failed. See mysql-init.log.' }
    }
    $server = Start-Owned $mysqld @('--no-defaults',"--basedir=`"$MySqlHome`"","--datadir=`"$dataDir`"",
        '--bind-address=127.0.0.1',"--port=$MySqlPort",'--mysqlx=OFF','--skip-log-bin',"--log-error=`"$runDir\mysql.log`"") mysql $root
    Wait-LocalPort $MySqlPort $server 'MySQL'
    if (!(Test-Path -LiteralPath $provisionMark)) {
        if (!(Invoke-MySql 'SELECT 1' $rootPassword -AllowFailure)) {
            Invoke-MySql "ALTER USER 'root'@'localhost' IDENTIFIED BY '$rootPassword';" ''
        }
        $migrator = ClearText $settings.Migrator
        $runtime = ClearText $settings.Runtime
        Invoke-MySql @"
CREATE DATABASE IF NOT EXISTS ouc_academic CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'ouc_migrator'@'localhost' IDENTIFIED BY '$migrator';
CREATE USER IF NOT EXISTS 'ouc_app'@'localhost' IDENTIFIED BY '$runtime';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON ouc_academic.* TO 'ouc_migrator'@'localhost';
"@ $rootPassword
        $migrator = $null
        $runtime = $null
    }

    $env:DB_URL = "jdbc:mysql://127.0.0.1:${MySqlPort}/ouc_academic?sslMode=REQUIRED&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
    $env:FLYWAY_URL = $env:DB_URL
    $env:FLYWAY_USERNAME = 'ouc_migrator'
    $env:FLYWAY_PASSWORD = ClearText $settings.Migrator
    Push-Location $backend
    try {
        & .\mvnw.cmd -B -ntp flyway:migrate
        if ($LASTEXITCODE -ne 0) { throw 'Database migration failed.' }
    } finally { Pop-Location }
    Remove-Item Env:\FLYWAY_PASSWORD
    # Reapply grants after migration so existing local instances receive new table permissions.
    Invoke-MySql (Get-Content -LiteralPath (Join-Path $root 'database/runtime-grants.sql') -Raw -Encoding UTF8) $rootPassword
    if (!(Test-Path -LiteralPath $provisionMark)) {
        New-Item -ItemType File -Path $provisionMark | Out-Null
    }

    $env:DB_USERNAME = 'ouc_app'
    $env:DB_PASSWORD = ClearText $settings.Runtime
    $env:APP_ENCRYPTION_KEY = ClearText $settings.Encryption
    $env:SERVER_PORT = [string]$ApiPort
    $env:SERVER_ADDRESS = '127.0.0.1'
    $env:COOKIE_SECURE = 'false'
    $env:FRONTEND_ORIGIN = "http://localhost:$FrontPort"
    $env:OUC_LOCAL_API_TARGET = "http://127.0.0.1:$ApiPort"
    $env:VITE_API_BASE_URL = '/api'
    $adminCount = Invoke-MySql "SELECT COUNT(*) FROM ouc_academic.sys_account_role ar JOIN ouc_academic.sys_role r USING(role_id) WHERE r.role_code='ADMIN';" $rootPassword
    if ([int]$adminCount -eq 0) {
        if ($Verify) {
            $env:OUC_BOOTSTRAP_USERNAME = 'verify_' + (New-RandomHex).Substring(0, 12)
            $env:OUC_BOOTSTRAP_PASSWORD = New-RandomHex
        } else {
            $env:OUC_BOOTSTRAP_USERNAME = Read-Host 'First administrator username'
            $hidden = Read-Host 'Temporary password (at least 16 characters)' -AsSecureString
            $env:OUC_BOOTSTRAP_PASSWORD = ClearText $hidden
            $hidden.Dispose()
        }
        & $java -jar $jar --bootstrap-admin --spring.main.banner-mode=off
        if ($LASTEXITCODE -ne 0) { throw 'Administrator setup failed. Run the script again to retry.' }
    }
    $testUser = $env:OUC_BOOTSTRAP_USERNAME
    $testPassword = $env:OUC_BOOTSTRAP_PASSWORD
    Remove-Item Env:\OUC_BOOTSTRAP_USERNAME, Env:\OUC_BOOTSTRAP_PASSWORD -ErrorAction SilentlyContinue
    if ($Demo -and !$Verify) {
        $demoCount = Invoke-MySql "SELECT COUNT(*) FROM ouc_academic.sys_account WHERE username='demo.teacher01';" $rootPassword
        if ([int]$demoCount -eq 0) {
            $hidden = Read-Host 'Temporary password for demo students and teachers (at least 15 characters)' -AsSecureString
            try {
                $env:OUC_DEMO_PASSWORD = ClearText $hidden
                & $java -jar $jar --seed-demo --spring.main.banner-mode=off
                if ($LASTEXITCODE -ne 0) { throw 'Demo setup failed. Run the script again to retry.' }
            } finally {
                $hidden.Dispose()
                Remove-Item Env:\OUC_DEMO_PASSWORD -ErrorAction SilentlyContinue
            }
        }
    }
    $api = Start-Owned $java @('-jar',"`"$jar`"") backend $backend
    Wait-LocalPort $ApiPort $api 'Backend'
    $web = Start-Owned $node @("`"$nodeScript`"",'--host','127.0.0.1','--port',"$FrontPort",'--strictPort') frontend $frontend
    Wait-LocalPort $FrontPort $web 'Frontend'
    Write-Host "Open http://localhost:$FrontPort (Ctrl+C to stop)."
    if ($Verify) {
        $env:OUC_BOOTSTRAP_USERNAME = $testUser
        $env:OUC_BOOTSTRAP_PASSWORD = $testPassword
        $env:OUC_TEST_BASE = "http://localhost:$FrontPort"
        $env:OUC_TEST_API_BASE = "http://127.0.0.1:$ApiPort"
        $env:OUC_TEST_EVIDENCE = $runDir
        & $verifyPython (Join-Path $root 'scripts/test-live-app.py')
        if ($LASTEXITCODE -ne 0) { throw 'Live verification failed.' }
        if ($Demo) {
            $env:OUC_DEMO_PASSWORD = New-RandomHex
            try {
                & $java -jar $jar --seed-demo --spring.main.banner-mode=off
                if ($LASTEXITCODE -ne 0) { throw 'Demo data validation failed.' }
                & $java -jar $jar --seed-demo --spring.main.banner-mode=off
                if ($LASTEXITCODE -ne 0) { throw 'Demo data idempotency validation failed.' }
                Invoke-MySql "SELECT COUNT(*) AS demo_accounts FROM ouc_academic.sys_account WHERE username LIKE 'demo.%';" $rootPassword
            } finally { Remove-Item Env:\OUC_DEMO_PASSWORD -ErrorAction SilentlyContinue }
        }
    } else {
        while (!$api.HasExited -and !$web.HasExited -and !$server.HasExited) { Start-Sleep -Seconds 1 }
        throw "A local service exited. Check .local/$instance logs."
    }
} finally {
    foreach ($process in $owned) {
        if ((!$server -or $process.Id -ne $server.Id) -and !$process.HasExited) {
            try {
                $process.Kill()
                if (!$process.WaitForExit(6000)) { Write-Warning "Owned process $($process.Id) has not exited." }
            } catch { Write-Warning "Could not stop owned process $($process.Id): $($_.Exception.Message)" }
        }
    }
    if ($server -and !$server.HasExited) {
        $env:MYSQL_PWD = $rootPassword
        if ($rootPassword) {
            & $mysqladmin --no-defaults --protocol=TCP --host=127.0.0.1 "--port=$MySqlPort" --user=root shutdown 2>$null
            $null = $server.WaitForExit(6000)
        }
        if (!$server.HasExited) {
            try { $server.Kill(); $null = $server.WaitForExit(6000) }
            catch { Write-Warning "Could not stop owned MySQL process $($server.Id): $($_.Exception.Message)" }
        }
    }
    foreach ($name in $envNames) { [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process') }
    Write-Host "Local logs: $runDir"
}
