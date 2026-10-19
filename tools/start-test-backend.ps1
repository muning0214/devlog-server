$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$taskDatabase = (Get-Content (Join-Path $taskRoot '.artifacts/database.json') | ConvertFrom-Json).database
if ($taskDatabase -notmatch '^devlog_refactor_test_\d+$') { throw 'Refusing to use a non-test database' }
if (-not $env:JAVA_HOME) { throw 'Set JAVA_HOME to a Java 17 installation' }
$env:DB_URL = "jdbc:mysql://127.0.0.1:3306/${taskDatabase}?useUnicode=true&characterEncoding=utf-8&useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true"
$env:SERVER_PORT = '18180'
$env:DEVLOG_UPLOAD_DIR = Join-Path $taskRoot '.artifacts/test-uploads'
Set-Location (Join-Path $taskRoot 'blog-backend')
$taskMaven = if ($env:MAVEN_EXE) { $env:MAVEN_EXE } elseif (Get-Command mvn -ErrorAction SilentlyContinue) { (Get-Command mvn).Source } else { (Get-ChildItem (Join-Path $env:USERPROFILE '.m2/wrapper/dists') -Filter mvn.cmd -Recurse | Select-Object -First 1).FullName }
if (-not $taskMaven) { throw 'Install Maven or set MAVEN_EXE' }
& $taskMaven spring-boot:run
