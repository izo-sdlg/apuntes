"""Lectura de conexion.toml con valores por defecto sensatos.

Nada de rutas absolutas cableadas: la carpeta de Drive se busca sola y los
datos viven junto al programa. Así la misma carpeta funciona en otra PC, con
otra letra de unidad, sin tocar un solo archivo de configuración.
"""

from __future__ import annotations

import re
import secrets
import string
import sys
import tomllib
from dataclasses import dataclass, field
from pathlib import Path

# Nombres que Google da a la carpeta raíz según el idioma del sistema.
MI_UNIDAD = ("Mi unidad", "My Drive")
CARPETA_APUNTES = "Apuntes"
BUZON_TABLETA = "Apuntes-tableta"


def carpeta_programa() -> Path:
    """Dónde vive el programa: junto al .exe si está empaquetado, o la raíz
    del proyecto si se ejecuta como código."""
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent.parent


def carpeta_recursos() -> Path:
    """Dónde están web/ y el icono. PyInstaller los descomprime en un temporal."""
    interno = getattr(sys, "_MEIPASS", None)
    return Path(interno) if interno else carpeta_programa()


RAIZ_PROYECTO = carpeta_programa()
ARCHIVO_CONFIG = RAIZ_PROYECTO / "conexion.toml"


def unidades() -> list[Path]:
    return [Path(f"{letra}:/") for letra in string.ascii_uppercase
            if Path(f"{letra}:/").exists()]


def buscar_en_drive(nombre: str) -> Path | None:
    """Busca una carpeta dentro de «Mi unidad», sea cual sea la letra que Drive
    haya cogido en esta PC."""
    for unidad in unidades():
        for etiqueta in MI_UNIDAD:
            candidata = unidad / etiqueta / nombre
            if candidata.is_dir():
                return candidata
    return None


def detectar_raiz() -> Path:
    encontrada = buscar_en_drive(CARPETA_APUNTES)
    if encontrada is not None:
        return encontrada
    # Sin Drive a la vista, se trabaja en local y ya se moverá.
    return RAIZ_PROYECTO / "Notas"


def _resolver(valor: str | None, por_defecto) -> Path:
    if not valor or valor.strip().lower() == "auto":
        return por_defecto() if callable(por_defecto) else por_defecto
    ruta = Path(valor).expanduser()
    return ruta if ruta.is_absolute() else RAIZ_PROYECTO / ruta


@dataclass
class Config:
    raiz: Path
    entrada: Path
    apuntes: Path
    duplicados: Path
    base_datos: Path
    buzon_tableta: Path | None = None
    archivar: bool = True
    puerto: int = 8787
    clave: str = ""
    portapapeles: bool = True
    portapapeles_intervalo: float = 0.7
    portapapeles_limite_kb: int = 100
    ocr_motor: str = "ninguno"
    ocr_tesseract: str = "tesseract"
    ocr_idiomas: str = "spa+eng"
    ocr_idioma: str = "es"
    credenciales: Path = RAIZ_PROYECTO / "credenciales"
    materias: dict[str, str] = field(default_factory=dict)
    materias_cortas: dict[str, str] = field(default_factory=dict)

    @property
    def bandejas(self) -> list[Path]:
        """Todas las carpetas de las que se recogen apuntes: la de siempre y,
        si existe, la que crea la app de la tableta al subir directo a Drive."""
        carpetas = [self.entrada]
        if self.buzon_tableta is not None and self.buzon_tableta.is_dir():
            carpetas.append(self.buzon_tableta)
        return carpetas

    def preparar(self) -> None:
        for carpeta in (self.raiz, self.entrada, self.apuntes, self.duplicados):
            carpeta.mkdir(parents=True, exist_ok=True)
        self.base_datos.parent.mkdir(parents=True, exist_ok=True)


def cargar(ruta: Path | None = None) -> Config:
    ruta = ruta or ARCHIVO_CONFIG
    datos: dict = {}
    if ruta.exists():
        datos = tomllib.loads(ruta.read_text(encoding="utf-8"))

    rutas = datos.get("rutas", {})
    servidor = datos.get("servidor", {})
    papel = datos.get("portapapeles", {})
    ocr = datos.get("ocr", {})
    pc = datos.get("pc", {})

    raiz = _resolver(rutas.get("raiz"), detectar_raiz)
    buzon = rutas.get("buzon_tableta", "auto")
    if buzon and buzon.strip().lower() == "auto":
        carpeta_buzon = buscar_en_drive(BUZON_TABLETA)
    elif buzon:
        carpeta_buzon = _resolver(buzon, None)
    else:
        carpeta_buzon = None

    return Config(
        raiz=raiz,
        entrada=raiz / rutas.get("entrada", "Entrada"),
        apuntes=raiz / rutas.get("apuntes", "Clases"),
        duplicados=raiz / rutas.get("duplicados", "_Duplicados"),
        base_datos=_resolver(rutas.get("base_datos"), RAIZ_PROYECTO / "indice.sqlite3"),
        buzon_tableta=carpeta_buzon,
        archivar=bool(pc.get("archivar", True)),
        puerto=int(servidor.get("puerto", 8787)),
        clave=str(servidor.get("clave", "")),
        portapapeles=bool(papel.get("activo", True)),
        portapapeles_intervalo=float(papel.get("intervalo", 0.7)),
        portapapeles_limite_kb=int(papel.get("limite_kb", 100)),
        ocr_motor=str(ocr.get("motor", "ninguno")),
        ocr_tesseract=str(ocr.get("tesseract", "tesseract")),
        ocr_idiomas=str(ocr.get("idiomas", "spa+eng")),
        ocr_idioma=str(ocr.get("idioma", "es")),
        credenciales=_resolver(rutas.get("credenciales"), RAIZ_PROYECTO / "credenciales"),
        materias={k.lower(): v for k, v in datos.get("materias", {}).items()},
        materias_cortas=dict(datos.get("materias_cortas", {})),
    )


# --- clave del servidor ----------------------------------------------------
# Sin ceros ni oes, ni unos ni eles: hay que teclearla en la tableta y ahí no se
# distinguen.
ALFABETO_CLAVE = "abcdefghjkmnpqrstuvwxyz23456789"


def inventar_clave() -> str:
    letras = [secrets.choice(ALFABETO_CLAVE) for _ in range(10)]
    return "".join(letras[:5]) + "-" + "".join(letras[5:])


def guardar_clave(clave: str, ruta: Path | None = None) -> bool:
    """Escribe la clave en conexion.toml respetando lo demás: los comentarios
    de ese archivo son la documentación que se lee cuando algo falla, y una
    librería de escritura de TOML se los llevaría por delante."""
    ruta = ruta or ARCHIVO_CONFIG
    try:
        texto = ruta.read_text(encoding="utf-8") if ruta.exists() else ""
        lineas = texto.splitlines()
        seccion = ""
        cabecera = -1
        for i, linea in enumerate(lineas):
            desnuda = linea.strip()
            if desnuda.startswith("[") and desnuda.endswith("]"):
                seccion = desnuda[1:-1].strip()
                if seccion == "servidor":
                    cabecera = i
                continue
            if seccion == "servidor" and re.match(r"\s*clave\s*=", linea):
                izquierda = linea.partition("=")[0]
                comentario = linea.partition("#")[2]
                lineas[i] = f'{izquierda}= "{clave}"'
                if comentario:
                    lineas[i] += f"  #{comentario}"
                break
        else:
            nueva = f'clave  = "{clave}"'
            if cabecera >= 0:
                lineas.insert(cabecera + 1, nueva)
            else:
                lineas += ["", "[servidor]", nueva]
        ruta.write_text("\n".join(lineas) + "\n", encoding="utf-8")
        return True
    except OSError:
        return False


def asegurar_clave(cfg: Config, ruta: Path | None = None) -> bool:
    """Si no hay clave, inventa una y la deja escrita. Devuelve si es recién
    hecha, que es cuando hay que enseñársela al dueño para que la copie a la
    tableta.

    El portapapeles no es como los apuntes: por ahí pasan contraseñas y códigos,
    y el servidor escucha en toda la WiFi. Abierto de par en par no vale."""
    if cfg.clave:
        return False
    cfg.clave = inventar_clave()
    guardar_clave(cfg.clave, ruta)
    return True
