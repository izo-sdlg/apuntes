<#
.SYNOPSIS
Empaqueta Apuntes Release: instalador MSI + Portable ZIP con JRE jlink minimo,
apuntes_winink.dll embebida e icono oficial "Papel Calmo", con soporte opcional para
publicar el paquete Windows + Android en Google Drive (`Apuntes/app/actualizaciones.json`)
para el auto-actualizador integrado en PC, Laptop y Tablet (`F3.A9`).

.EXAMPLE
powershell -ExecutionPolicy Bypass -File windows\scripts\empaquetar_release.ps1
powershell -ExecutionPolicy Bypass -File windows\scripts\empaquetar_release.ps1 -InstalarLocal -PublicarDrive -Notas "Mejoras de biblioteca y auto-actualizador"
#>
param(
    [string]$VersionName = "",
    [int]$VersionCode = 0,
    [string]$Notas = "",
    [string]$RutaApkAndroid = "",
    [switch]$RecompilarDll,
    [switch]$RegenerarIcono,
    [switch]$OmitirTests,
    [switch]$InstalarLocal,
    [switch]$PublicarDrive
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$windowsDir = Split-Path -Parent $scriptDir
$repoDir = Split-Path -Parent $windowsDir

# 0. Leer version por defecto desde windows/gradle.properties si no se paso por parametro
$propsPath = Join-Path $windowsDir "gradle.properties"
if (Test-Path $propsPath) {
    foreach ($linea in (Get-Content $propsPath -ErrorAction SilentlyContinue)) {
        if (-not $VersionName -and $linea -match '^\s*apuntes\.versionName\s*=\s*(.+)\s*$') {
            $VersionName = $Matches[1].Trim()
        }
        if ($VersionCode -le 0 -and $linea -match '^\s*apuntes\.versionCode\s*=\s*(\d+)\s*$') {
            $VersionCode = [int]$Matches[1]
        }
    }
}
if (-not $VersionName) { $VersionName = "1.0.2" }
if ($VersionCode -le 0) { $VersionCode = 2 }
Write-Host "Version objetivo: v$VersionName (code $VersionCode)"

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
    & $gradleBat -p $windowsDir :app:test "-Papuntes.versionName=$VersionName" "-Papuntes.versionCode=$VersionCode"
    if ($LASTEXITCODE -ne 0) { throw "Fallaron tests de windows/" }
}

# 6. Generar distribuible portable (jlink minimo) + instalador MSI
Write-Host "Construyendo distribuible jlink y paquete MSI (v$VersionName)..."
& $gradleBat -p $windowsDir :app:createDistributable :app:packageMsi "-Papuntes.versionName=$VersionName" "-Papuntes.versionCode=$VersionCode"
if ($LASTEXITCODE -ne 0) { throw "Fallo :app:createDistributable / :app:packageMsi (codigo $LASTEXITCODE)" }

$distAppDir = Join-Path $windowsDir "app\build\compose\binaries\main\app\Apuntes"
$msiDir = Join-Path $windowsDir "app\build\compose\binaries\main\msi"
$msiFile = Get-ChildItem $msiDir -Filter "Apuntes-$VersionName*.msi" -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $msiFile) {
    $msiFile = Get-ChildItem $msiDir -Filter "*.msi" -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
}
if (-not (Test-Path (Join-Path $distAppDir "Apuntes.exe"))) {
    throw "No se encontro Apuntes.exe en $distAppDir"
}

# 7. Armar carpeta de artefactos release (dentro de windows/app/build/release -> ignorado por git)
$releaseDir = Join-Path $windowsDir "app\build\release"
New-Item -ItemType Directory -Force -Path $releaseDir | Out-Null

# Copiar MSI
$msiOut = $null
if ($msiFile) {
    $msiOut = Join-Path $releaseDir "Apuntes-$VersionName.msi"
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
Apuntes Windows «Papel Calmo» v$VersionName — Paquete Portable
==============================================================

No requiere instalar Java ni Python: incluye su propio runtime minimo (jlink)
y el puente nativo Windows Ink (apuntes_winink.dll).

Como usarlo (ej. en Lenovo IdeaPad 5 2-en-1 o segunda PC):
1. Descomprime esta carpeta en una ruta local FUERA de Google Drive
   (por ejemplo: C:\Users\<TuUsuario>\AppData\Local\Apuntes\app o Documentos\Apuntes).
2. Instala Google Drive para escritorio e inicia sesion con tu cuenta.
3. Abre Apuntes.exe y ajusta en «PC + Drive» el rol del equipo:
     - PC principal (archiva bandejas):   PC principal (Archivador)
     - Laptop / 2-en-1 secundaria:        Laptop / 2-en-1 (Lector/Editor)
4. Las futuras actualizaciones se aplican automaticamente desde la app.
"@
[System.IO.File]::WriteAllText((Join-Path $portableRoot "LEEME_PORTABLE.txt"), $leemePortable, [System.Text.UTF8Encoding]::new($false))

$zipOut = Join-Path $releaseDir "Apuntes-$VersionName-Windows-Portable.zip"
if (Test-Path $zipOut) { Remove-Item -Force $zipOut }
Compress-Archive -Path $portableRoot -DestinationPath $zipOut -CompressionLevel Optimal
Remove-Item -Recurse -Force $stagePortable

# Verificar que el JAR empaquetado contiene apuntes_winink.dll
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
$hMsi = ""
$bytesMsi = 0L
if ($msiOut -and (Test-Path $msiOut)) {
    $hMsi = (Get-FileHash $msiOut -Algorithm SHA256).Hash.ToLowerInvariant()
    $bytesMsi = (Get-Item $msiOut).Length
    $szMb = [math]::Round($bytesMsi / 1MB, 2)
    $sums += "$hMsi  $(Split-Path -Leaf $msiOut)"
    Write-Host "MSI:      $msiOut ($szMb MB)"
}
$hZip = (Get-FileHash $zipOut -Algorithm SHA256).Hash.ToLowerInvariant()
$bytesZip = (Get-Item $zipOut).Length
$szZipMb = [math]::Round($bytesZip / 1MB, 2)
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

# 9. Opcional: publicar actualizacion para PC, Laptop y Tablet en Google Drive (`Apuntes/app/actualizaciones.json`)
if ($PublicarDrive) {
    $driveApuntes = $null
    foreach ($codigo in 65..90) {
        $letra = [char]$codigo
        foreach ($miUnidad in @("Mi unidad", "My Drive")) {
            $cand = "$letra`:\$miUnidad\Apuntes"
            if (Test-Path $cand -PathType Container) {
                $driveApuntes = $cand
                break
            }
        }
        if ($driveApuntes) { break }
    }
    if (-not $driveApuntes) {
        throw "No se detecto Google Drive (Mi unidad\Apuntes) para publicar actualizaciones."
    }

    $driveAppDir = Join-Path $driveApuntes "app"
    New-Item -ItemType Directory -Force -Path $driveAppDir | Out-Null

    $nombreMsi = "Apuntes-$VersionName.msi"
    $nombreZip = "Apuntes-$VersionName-Windows-Portable.zip"
    $nombreApk = "Apuntes-$VersionName-Android.apk"

    # Limpiar instaladores versionados anteriores para no ocupar espacio extra en Drive
    Get-ChildItem $driveAppDir -File -ErrorAction SilentlyContinue | Where-Object {
        ($_.Name -match '^Apuntes-[0-9].*\.(msi|zip|apk)$') -and
        ($_.Name -notin @($nombreMsi, $nombreZip, $nombreApk))
    } | Remove-Item -Force -ErrorAction SilentlyContinue

    if ($msiOut -and (Test-Path $msiOut)) {
        Copy-Item -Force $msiOut (Join-Path $driveAppDir $nombreMsi)
    }
    Copy-Item -Force $zipOut (Join-Path $driveAppDir $nombreZip)

    # Localizar APK release de Android si se paso o existe en tableta/app/build/outputs/apk/release/
    $apkFuente = $RutaApkAndroid
    if (-not $apkFuente) {
        $candApk = Join-Path $repoDir "tableta\app\build\outputs\apk\release\app-release.apk"
        if (Test-Path $candApk) { $apkFuente = $candApk }
    }
    $hApk = ""
    $bytesApk = 0L
    $tieneApk = $false
    if ($apkFuente -and (Test-Path $apkFuente)) {
        $destApk = Join-Path $driveAppDir $nombreApk
        Copy-Item -Force $apkFuente $destApk
        $hApk = (Get-FileHash $destApk -Algorithm SHA256).Hash.ToLowerInvariant()
        $bytesApk = (Get-Item $destApk).Length
        $tieneApk = $true
        Write-Host "ANDROID:  $destApk ($([math]::Round($bytesApk / 1MB, 2)) MB)"
    }

    function Escapar-Json([string]$s) {
        if ($null -eq $s) { return "" }
        return $s.Replace("\", "\\").Replace('"', '\"').Replace("`r", "").Replace("`n", "\n")
    }

    $utcMs = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $notasEsc = Escapar-Json $Notas

    $bloqueWin = @"
  "windows": {
    "versionCode": $VersionCode,
    "versionName": "$(Escapar-Json $VersionName)",
    "archivo": "$(Escapar-Json $nombreMsi)",
    "archivoPortable": "$(Escapar-Json $nombreZip)",
    "sha256": "$hMsi",
    "sha256Portable": "$hZip",
    "bytes": $bytesMsi,
    "bytesPortable": $bytesZip,
    "notas": "$notasEsc",
    "publicadoUtc": $utcMs
  }
"@

    $jsonPartes = @("  `"version`": 1", $bloqueWin)
    if ($tieneApk) {
        $bloqueAnd = @"
  "android": {
    "versionCode": $VersionCode,
    "versionName": "$(Escapar-Json $VersionName)",
    "archivo": "$(Escapar-Json $nombreApk)",
    "sha256": "$hApk",
    "bytes": $bytesApk,
    "notas": "$notasEsc",
    "publicadoUtc": $utcMs
  }
"@
        $jsonPartes += $bloqueAnd
    }
    $manifiestoJson = "{`n" + ($jsonPartes -join ",`n") + "`n}`n"
    $rutaManifiesto = Join-Path $driveAppDir "actualizaciones.json"
    [System.IO.File]::WriteAllText($rutaManifiesto, $manifiestoJson, [System.Text.UTF8Encoding]::new($false))
    Write-Host "DRIVE:    Publicado manifiesto en $rutaManifiesto"
}

Write-Host "OK: Empaquetado Release completado."
