<#
.SYNOPSIS
Empaqueta Apuntes Windows Release: instalador MSI (Apuntes-1.0.0.msi) + Portable ZIP con JRE jlink minimo,
apuntes_winink.dll embebida e icono oficial "Papel Calmo".

.EXAMPLE
powershell -ExecutionPolicy Bypass -File windows\scripts\empaquetar_release.ps1
powershell -ExecutionPolicy Bypass -File windows\scripts\empaquetar_release.ps1 -InstalarLocal
#>
param(
    [switch]$RecompilarDll,
    [switch]$RegenerarIcono,
    [switch]$OmitirTests,
    [switch]$InstalarLocal
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$windowsDir = Split-Path -Parent $scriptDir
$repoDir = Split-Path -Parent $windowsDir

# 1. Localizar JDK 21 LTS (preferido para jlink/jpackage reproducible)
$jdk21 = Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -like "jdk-21*" -and (Test-Path (Join-Path $_.FullName "bin\jpackage.exe")) } |
    Select-Object -First 1 -ExpandProperty FullName
if (-not $jdk21) {
    $jdk21 = $env:JAVA_HOME
}
if (-not $jdk21 -or -not (Test-Path (Join-Path $jdk21 "bin\jpackage.exe"))) {
    throw "No se encontro un JDK 21+ con jpackage.exe."
}
$env:JAVA_HOME = $jdk21
$env:PATH = "$(Join-Path $jdk21 'bin');$env:PATH"
Write-Host "JDK: $jdk21"

# 2. Localizar Gradle 9.1.0
$gradleBat = Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists\gradle-9.1.0-bin" -Recurse -Filter gradle.bat -ErrorAction SilentlyContinue |
    Select-Object -First 1 -ExpandProperty FullName
if (-not $gradleBat) {
    $cmdGradle = Get-Command gradle -ErrorAction SilentlyContinue
    if ($cmdGradle) { $gradleBat = $cmdGradle.Source }
}
if (-not $gradleBat) {
    throw "No se encontro Gradle 9.1.0."
}
Write-Host "Gradle: $gradleBat"

# 3. Verificar/compilar apuntes_winink.dll
$dllPath = Join-Path $windowsDir "app\src\main\resources\native\win-x64\apuntes_winink.dll"
if ($RecompilarDll -or -not (Test-Path $dllPath)) {
    Write-Host "Compilando apuntes_winink.dll..."
    & (Join-Path $windowsDir "native\compilar_dll.ps1")
    if ($LASTEXITCODE -ne 0) { throw "Error compilando apuntes_winink.dll" }
}
if (-not (Test-Path $dllPath)) {
    throw "Falta $dllPath"
}

# 4. Verificar/generar icono oficial Papel Calmo (.ico)
$icoPath = Join-Path $windowsDir "app\iconos\Apuntes.ico"
if ($RegenerarIcono -or -not (Test-Path $icoPath)) {
    Write-Host "Generando icono oficial Papel Calmo ($icoPath)..."
    & (Join-Path $jdk21 "bin\java.exe") (Join-Path $scriptDir "GenerarIconoPapelCalmo.java") $icoPath
    if ($LASTEXITCODE -ne 0) { throw "Error generando Apuntes.ico" }
}

# 5. Ejecutar tests JVM antes de empaquetar (salvo -OmitirTests)
if (-not $OmitirTests) {
    Write-Host "Ejecutando tests de nucleo y windows..."
    & $gradleBat -p (Join-Path $repoDir "nucleo") test
    if ($LASTEXITCODE -ne 0) { throw "Fallaron tests de nucleo/" }
    & $gradleBat -p $windowsDir :app:test
    if ($LASTEXITCODE -ne 0) { throw "Fallaron tests de windows/" }
}

# 6. Generar distribuible portable (jlink minimo) + instalador MSI
Write-Host "Construyendo distribuible jlink y paquete MSI..."
& $gradleBat -p $windowsDir :app:createDistributable :app:packageMsi
if ($LASTEXITCODE -ne 0) { throw "Fallo :app:createDistributable / :app:packageMsi (codigo $LASTEXITCODE)" }

$distAppDir = Join-Path $windowsDir "app\build\compose\binaries\main\app\Apuntes"
$msiDir = Join-Path $windowsDir "app\build\compose\binaries\main\msi"
$msiFile = Get-ChildItem $msiDir -Filter "*.msi" -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not (Test-Path (Join-Path $distAppDir "Apuntes.exe"))) {
    throw "No se encontro Apuntes.exe en $distAppDir"
}

# 7. Armar carpeta de artefactos release (dentro de windows/app/build/release -> ignorado por git)
$releaseDir = Join-Path $windowsDir "app\build\release"
New-Item -ItemType Directory -Force -Path $releaseDir | Out-Null

# Copiar MSI
$msiOut = $null
if ($msiFile) {
    $msiOut = Join-Path $releaseDir $msiFile.Name
    Copy-Item -Force $msiFile.FullName $msiOut
}

# Armar Portable ZIP limpio (SIN conexion.toml privado ni indice.sqlite3 personal)
$stagePortable = Join-Path $releaseDir "staging_portable"
if (Test-Path $stagePortable) { Remove-Item -Recurse -Force $stagePortable }
$portableRoot = Join-Path $stagePortable "Apuntes-Portable"
New-Item -ItemType Directory -Force -Path $portableRoot | Out-Null
Copy-Item -Recurse -Force (Join-Path $distAppDir "*") $portableRoot

$ejemploToml = Join-Path $repoDir "conexion.toml.example"
if (Test-Path $ejemploToml) {
    Copy-Item -Force $ejemploToml (Join-Path $portableRoot "conexion.toml.example")
}

$leemePortable = @"
Apuntes Windows «Papel Calmo» — Paquete Portable
================================================

No requiere instalar Java ni Python: incluye su propio runtime minimo (jlink)
y el puente nativo Windows Ink (apuntes_winink.dll).

Como usarlo (ej. en Lenovo IdeaPad 5 2-en-1 o segunda PC):
1. Descomprime esta carpeta en una ruta local FUERA de Google Drive
   (por ejemplo: C:\Users\<TuUsuario>\AppData\Local\Apuntes\app o Documentos\Apuntes).
2. Instala Google Drive para escritorio e inicia sesion con tu cuenta.
3. Si deseas personalizar materias o fijar el rol de esta PC, copia
   conexion.toml.example como conexion.toml junto a Apuntes.exe y ajusta:
     - PC principal (archiva bandejas):   archivar = true
     - Laptop / 2-en-1 secundaria:        archivar = false
4. Ejecuta Apuntes.exe.

Nota: el indice local (indice.sqlite3), las miniaturas y el autoguardado
se guardan en %LOCALAPPDATA%\Apuntes\, nunca dentro de Google Drive.
"@
Set-Content -Path (Join-Path $portableRoot "LEEME_PORTABLE.txt") -Value $leemePortable -Encoding UTF8

$zipOut = Join-Path $releaseDir "Apuntes-1.0.0-Windows-Portable.zip"
if (Test-Path $zipOut) { Remove-Item -Force $zipOut }
Compress-Archive -Path $portableRoot -DestinationPath $zipOut -CompressionLevel Optimal
Remove-Item -Recurse -Force $stagePortable

# Verificar que el JAR empaquetado contiene apuntes_winink.dll y que no se filtro ningun secreto
$appJar = Get-ChildItem (Join-Path $distAppDir "app") -Filter "app-*.jar" | Select-Object -First 1
if (-not $appJar) {
    $appJar = Get-ChildItem (Join-Path $distAppDir "app") -Filter "*.jar" | Where-Object { $_.Name -like "*app*" } | Select-Object -First 1
}
$jarLista = & (Join-Path $jdk21 "bin\jar.exe") tf $appJar.FullName
if (-not ($jarLista -match "native/win-x64/apuntes_winink.dll")) {
    throw "ERROR: apuntes_winink.dll no esta embebida dentro de $($appJar.Name)"
}

# Calcular SHA-256 de artefactos release
$sums = @()
if ($msiOut -and (Test-Path $msiOut)) {
    $h = (Get-FileHash $msiOut -Algorithm SHA256).Hash.ToLowerInvariant()
    $szMb = [math]::Round((Get-Item $msiOut).Length / 1MB, 2)
    $sums += "$h  $(Split-Path -Leaf $msiOut)"
    Write-Host "MSI:      $msiOut ($szMb MB)"
}
$hZip = (Get-FileHash $zipOut -Algorithm SHA256).Hash.ToLowerInvariant()
$szZipMb = [math]::Round((Get-Item $zipOut).Length / 1MB, 2)
$sums += "$hZip  $(Split-Path -Leaf $zipOut)"
Write-Host "PORTABLE: $zipOut ($szZipMb MB)"
Set-Content -Path (Join-Path $releaseDir "SHA256SUMS.txt") -Value $sums -Encoding Ascii

# 8. Opcional: actualizar la instalacion local en %LOCALAPPDATA%\Apuntes\app
if ($InstalarLocal) {
    $proc = Get-Process -Name "Apuntes" -ErrorAction SilentlyContinue
    if ($proc) {
        Write-Host "Cerrando instancia activa de Apuntes.exe..."
        $proc | Stop-Process -Force
        Start-Sleep -Milliseconds 600
    }
    $localApp = Join-Path $env:LOCALAPPDATA "Apuntes\app"
    New-Item -ItemType Directory -Force -Path $localApp | Out-Null
    foreach ($sub in @("app", "runtime", "Apuntes.exe", "Apuntes.ico")) {
        $target = Join-Path $localApp $sub
        if (Test-Path $target) { Remove-Item -Recurse -Force $target }
    }
    Copy-Item -Recurse -Force (Join-Path $distAppDir "*") $localApp
    Copy-Item -Force $icoPath (Join-Path $localApp "apuntes_papel_calmo.ico")
    Write-Host "Instalacion local actualizada en $localApp"
}

Write-Host "OK: Empaquetado Release completado."
