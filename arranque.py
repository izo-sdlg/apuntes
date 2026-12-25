"""Punto de entrada del ejecutable de Windows.

PyInstaller necesita un archivo suelto por el que empezar; el paquete conexion
sigue funcionando igual con `python -m conexion`.
"""

import sys

from conexion.escritorio import lanzar

if __name__ == "__main__":
    sys.exit(lanzar())
