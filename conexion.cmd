@echo off
rem Doble clic = ventana de Apuntes. Con argumento = orden de terminal.
cd /d "%~dp0"
if "%~1"=="" (
  start "" pythonw -m conexion app
) else (
  python -m conexion %*
  if errorlevel 1 pause
)
