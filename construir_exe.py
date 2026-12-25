"""Genera el Apuntes.exe portable para llevar a otra PC.

Uso:  python construir_exe.py            carpeta en dist/Apuntes/
      python construir_exe.py --suelto   un unico dist/Apuntes.exe

La carpeta arranca mas rapido; el archivo suelto es el que conviene para
actualizar por Drive, porque se descarga y se reemplaza de una pieza en vez de
tener que copiar veintitantos archivos encima de los viejos.

En las dos formas funciona sin instalar Python, y la carpeta de Drive la
encuentra sola, sea cual sea la letra de unidad que tenga esa maquina.
"""

from __future__ import annotations

import shutil
import subprocess
import sys
from datetime import date
from pathlib import Path

RAIZ = Path(__file__).resolve().parent
SALIDA = RAIZ / "dist" / "Apuntes"

LEEME = """Apuntes — copia portable
=========================

1. Copia esta carpeta entera a la otra PC (a donde quieras: Escritorio,
   Documentos, un USB).
2. Instala Google Drive para escritorio en esa PC y entra con tu cuenta, para
   que aparezca tu carpeta Apuntes.
3. Doble clic en Apuntes.exe.

No hace falta instalar Python. La carpeta de Drive se busca sola.

Si esta es tu segunda PC y prefieres que NO toque los archivos (que solo lea y
busque), abre conexion.toml y pon:

    [pc]
    archivar = false

Cada PC lleva su propio indice; se reconstruye solo al arrancar.
"""


LEEME_SUELTO = """Apuntes — actualizacion del {fecha}
==========================================

Que es esto
-----------
Apuntes.exe en un solo archivo. Sustituye al que ya tienes: no hay que
desinstalar nada ni volver a configurar.

Como actualizar
---------------
1. Cierra Apuntes si lo tienes abierto.
2. Copia Apuntes.exe y conexion.toml a la carpeta donde ya tenias el programa,
   diciendo que si a reemplazar.
3. Doble clic en Apuntes.exe.

Si antes tenias la version en carpeta, sobra todo lo demas (la carpeta
_internal y compania): este .exe ya lo lleva dentro y puedes borrarla.

Importante
----------
Copialo a la laptop (Escritorio, Documentos, donde quieras) y ejecutalo desde
ahi. NO lo ejecutes desde la carpeta de Drive: el programa crea a su lado el
indice y las vistas previas, y eso dentro de Drive se sincroniza sin parar y
acaba dando conflictos.

Que trae de nuevo
-----------------
- Portada tipo explorador: mosaico de materias y recientes.
- Se navega por carpetas, con miga de pan y flechas.
- Panel de detalle con vista previa de la primera pagina (PDF y fotos), y un
  clic la abre grande.
- Iconos con color y simbolo por materia; nombres cortos configurables en
  conexion.toml, en la seccion [materias_cortas].
- Etiquetas que se guardan en el propio panel, y atajos de teclado
  (Ctrl+F, Esc, flechas, Enter, Alt+izquierda).
"""

def main() -> int:
    try:
        import PyInstaller  # noqa: F401
    except ImportError:
        print("Falta PyInstaller. Instalalo con:\n\n    python -m pip install pyinstaller\n")
        return 1

    suelto = "--suelto" in sys.argv
    orden = [
        sys.executable, "-m", "PyInstaller",
        "--noconfirm", "--clean",
        "--name", "Apuntes",
        "--windowed",                       # sin ventana de consola detras
        "--onefile" if suelto else "--onedir",
        "--icon", str(RAIZ / "web" / "apuntes.ico"),
        "--add-data", f"{RAIZ / 'web'};web",  # visor web e icono
        "--distpath", str(RAIZ / "dist"),
        "--workpath", str(RAIZ / "build"),
        "--specpath", str(RAIZ / "build"),
        str(RAIZ / "arranque.py"),
    ]
    print("  Empaquetando...\n")
    resultado = subprocess.run(orden)
    if resultado.returncode != 0:
        return resultado.returncode

    if suelto:
        exe = RAIZ / "dist" / "Apuntes.exe"
        # El .toml tiene que viajar con el .exe: sin el, los nombres cortos de
        # las materias y los alias de carpeta se pierden y la ventana cae en el
        # recorte automatico.
        shutil.copy2(RAIZ / "conexion.toml", RAIZ / "dist" / "conexion.toml")
        (RAIZ / "dist" / "LEEME.txt").write_text(
            LEEME_SUELTO.format(fecha=date.today().isoformat()), encoding="utf-8")
        print(f"\n  Listo: {exe}")
        print(f"  {exe.stat().st_size / 1048576:.1f} MB en un solo archivo.")
        print(f"  Compilado el {date.today().isoformat()}.")
        print("  Llevate tambien el conexion.toml que queda a su lado.\n")
        return 0

    # La configuracion viaja al lado del .exe, no dentro: asi se puede editar
    # en la otra PC sin volver a empaquetar.
    shutil.copy2(RAIZ / "conexion.toml", SALIDA / "conexion.toml")
    (SALIDA / "LEEME.txt").write_text(LEEME, encoding="utf-8")

    peso = sum(f.stat().st_size for f in SALIDA.rglob("*") if f.is_file())
    print(f"\n  Listo: {SALIDA}")
    print(f"  {peso / 1048576:.1f} MB en total. Copia esa carpeta a la otra PC.\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
