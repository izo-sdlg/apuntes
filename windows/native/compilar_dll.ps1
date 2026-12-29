# Compila apuntes_winink.dll (x64) de forma reproducible con MSYS2 UCRT64 g++.
# Salida copiada a windows/app/src/main/resources/native/win-x64/apuntes_winink.dll
# para empaquetarse dentro del JAR y la distribución portable de Apuntes Windows.

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$windowsDir = Split-Path -Parent $scriptDir
$srcCpp = Join-Path $scriptDir "apuntes_winink.cpp"
$outDir = Join-Path $windowsDir "app\src\main\resources\native\win-x64"
$outDll = Join-Path $outDir "apuntes_winink.dll"

# Localizar g++ (MSYS2 UCRT64)
$gpp = "C:\msys64\ucrt64\bin\g++.exe"
if (-not (Test-Path $gpp)) {
    $cmd = Get-Command g++ -ErrorAction SilentlyContinue
    if ($cmd) { $gpp = $cmd.Source }
}
if (-not (Test-Path $gpp)) {
    throw "No se encontró g++.exe (esperado en C:\msys64\ucrt64\bin\g++.exe)."
}

# Localizar JDK headers (jni.h, jawt.h)
$jdkHome = $env:JAVA_HOME
if (-not $jdkHome -or -not (Test-Path (Join-Path $jdkHome "include\jni.h"))) {
    $candidato = Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue |
        Where-Object { Test-Path (Join-Path $_.FullName "include\jni.h") } |
        Select-Object -First 1
    if ($candidato) { $jdkHome = $candidato.FullName }
}
if (-not $jdkHome -or -not (Test-Path (Join-Path $jdkHome "include\jni.h"))) {
    throw "No se encontraron cabeceras JNI (jni.h) en JAVA_HOME."
}

$incCommon = Join-Path $jdkHome "include"
$incWin32  = Join-Path $jdkHome "include\win32"

New-Item -ItemType Directory -Force -Path $outDir | Out-Null

# Asegurar que las DLLs auxiliares del compilador estén en PATH durante la compilación
$mingwBin = Split-Path -Parent $gpp
$env:PATH = "$mingwBin;$env:PATH"

$args = @(
    "-shared",
    "-O2",
    "-std=c++17",
    "-Wall",
    "-Wextra",
    "-Wpedantic",
    "-I$incCommon",
    "-I$incWin32",
    "-static",
    "-static-libgcc",
    "-static-libstdc++",
    "-Wl,--kill-at",
    $srcCpp,
    "-o", $outDll,
    "-luser32",
    "-lcomctl32",
    "-lgdi32",
    "-lole32",
    "-luuid",
    "-lshell32"
)

Write-Host "Compilando $srcCpp -> $outDll"
& $gpp @args
if ($LASTEXITCODE -ne 0) {
    throw "Falló la compilación de apuntes_winink.dll (código $LASTEXITCODE)."
}

$info = Get-Item $outDll
Write-Host "OK: $($info.FullName) ($($info.Length) bytes)"

# Verificar dependencias DLL (solo DLLs estándar de Windows)
$objdump = Join-Path $mingwBin "objdump.exe"
if (Test-Path $objdump) {
    Write-Host "Dependencias DLL:"
    & $objdump -p $outDll | Select-String "DLL Name:"
}
