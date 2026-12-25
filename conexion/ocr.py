"""Motores de OCR intercambiables. Sin OCR el sistema funciona igual, solo busca
por título, materia, fecha y etiquetas."""

from __future__ import annotations

import shutil
import subprocess
from pathlib import Path

from . import googledrive
from .almacen import Almacen
from .config import Config


class MotorOCR:
    nombre = "ninguno"
    tipos = frozenset()

    def disponible(self) -> tuple[bool, str]:
        return False, "OCR desactivado (motor = 'ninguno' en conexion.toml)"

    def preparar(self) -> None:
        """Se llama una vez por tanda, antes de leer nada."""

    def leer(self, ruta: Path) -> str:
        return ""


class SinOCR(MotorOCR):
    pass


class Tesseract(MotorOCR):
    nombre = "tesseract"
    tipos = frozenset({"imagen"})

    def __init__(self, binario: str, idiomas: str):
        self.binario = binario
        self.idiomas = idiomas

    def disponible(self) -> tuple[bool, str]:
        if shutil.which(self.binario) is None:
            return False, f"no encuentro '{self.binario}' en el PATH"
        return True, "listo"

    def leer(self, ruta: Path) -> str:
        salida = subprocess.run(
            [self.binario, str(ruta), "stdout", "-l", self.idiomas],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="ignore",
            timeout=180,
        )
        if salida.returncode != 0:
            raise RuntimeError(salida.stderr.strip()[:300] or "tesseract falló")
        return salida.stdout.strip()


class DriveOCR(MotorOCR):
    """OCR de Google Drive: se sube el apunte como Documento y se lee el texto.

    Es el unico motor que entiende PDF directamente, sin convertirlo antes a
    imagenes, y es gratis con la cuenta que ya tiene el usuario."""

    nombre = "drive"
    tipos = frozenset({"pdf", "imagen"})

    def __init__(self, carpeta_credenciales: Path, idioma: str):
        self.cred = googledrive.Credenciales(carpeta_credenciales)
        self.idioma = idioma
        self.api = googledrive.Api(self.cred)

    def disponible(self) -> tuple[bool, str]:
        if not self.cred.hay_cliente():
            return False, (
                f"falta {self.cred.archivo_cliente} "
                "(mira el apartado de OCR del README)")
        if not self.cred.autorizado():
            return False, "sin autorizar todavia: ejecuta  conexion google"
        return True, "listo"

    def preparar(self) -> None:
        # Recoge documentos temporales de una tanda anterior interrumpida.
        self.api.limpiar_restos()

    def leer(self, ruta: Path) -> str:
        return self.api.leer(ruta, self.idioma)


def motor(cfg: Config) -> MotorOCR:
    if cfg.ocr_motor == "tesseract":
        return Tesseract(cfg.ocr_tesseract, cfg.ocr_idiomas)
    if cfg.ocr_motor == "drive":
        return DriveOCR(cfg.credenciales, cfg.ocr_idioma)
    return SinOCR()


def procesar(cfg: Config, almacen: Almacen, limite: int = 50, verboso: bool = True) -> dict[str, int]:
    m = motor(cfg)
    ok, detalle = m.disponible()
    if not ok:
        if verboso:
            print(f"  OCR no disponible: {detalle}")
        return {"leidas": 0, "omitidas": 0, "errores": 0}

    m.preparar()
    resumen = {"leidas": 0, "omitidas": 0, "errores": 0}
    for fila in almacen.pendientes_ocr(limite):
        if fila["tipo"] not in m.tipos:
            almacen.actualizar(fila["id"], ocr_estado="omitido")
            resumen["omitidas"] += 1
            continue
        ruta = cfg.raiz / fila["ruta"]
        try:
            texto = m.leer(ruta)
            almacen.actualizar(fila["id"], texto=texto, ocr_estado="hecho")
            resumen["leidas"] += 1
            if verboso:
                print(f"  ✓ {fila['titulo']} ({len(texto)} caracteres)")
        except Exception as e:  # noqa: BLE001 — un archivo malo no debe parar el lote
            almacen.actualizar(fila["id"], ocr_estado="error")
            resumen["errores"] += 1
            if verboso:
                print(f"  ✗ {fila['titulo']}: {e}")
    return resumen
