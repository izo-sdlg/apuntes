"""Toma lo que la tableta deja en Entrada/ y lo archiva, renombra e indexa."""

from __future__ import annotations

import hashlib
import re
import shutil
import time
import unicodedata
from datetime import date, datetime
from pathlib import Path

from .almacen import Almacen
from .config import Config

TIPOS = {
    "pdf": {".pdf"},
    "imagen": {".jpg", ".jpeg", ".png", ".webp", ".heic", ".gif", ".bmp"},
    "texto": {".txt", ".md", ".html", ".htm", ".rtf"},
    "audio": {".m4a", ".mp3", ".aac", ".wav", ".opus", ".ogg"},
    "documento": {".docx", ".doc", ".odt", ".pptx"},
}
IGNORAR = {".tmp", ".crdownload", ".part", ".partial", ".ds_store", ".driveupload"}

# Fechas dentro del nombre: 2026-09-03, 03-09-2026, 20260903, 2026_09_03
PATRONES_FECHA = [
    (re.compile(r"(20\d{2})[-_. ](\d{1,2})[-_. ](\d{1,2})"), (0, 1, 2)),
    (re.compile(r"(\d{1,2})[-_. ](\d{1,2})[-_. ](20\d{2})"), (2, 1, 0)),
    (re.compile(r"(20\d{2})(\d{2})(\d{2})"), (0, 1, 2)),
]
# Ruido que anteponen las apps de notas y las camaras.
RUIDO = re.compile(
    r"^(nota|notas|note|documento|doc|scan|escaneo|escaner|img|image|imagen|foto|pxl|"
    r"screenshot|captura)[\s_-]*\d*[\s_-]*",
    re.IGNORECASE,
)
# Marcas de hora que dejan las capturas y la camara: 08-12-44, 10.15, 101500.
# Se exige separador o los seis digitos completos: si no, un "Ejercicio 2024"
# se leeria como las 20:24 y el titulo perderia el numero.
TIEMPO_SEP = re.compile(
    r"(?:^|(?<=[_\-. ]))([01]\d|2[0-3])([-_.:])([0-5]\d)(?:\2([0-5]\d))?(?=[_\-. ]|$)"
)
TIEMPO_LARGO = re.compile(
    r"(?:^|(?<=[_\-. ]))([01]\d|2[0-3])([0-5]\d)([0-5]\d)(?=[_\-. ]|$)"
)
# Marca de tiempo epoch que algunas apps (Notas de Honor entre ellas) pegan al
# final del nombre al compartir: "organizacion 1788497271365.pdf".
SELLO_EPOCH = re.compile(r"[\s_-]*\b\d{10,14}\b\s*$")
# "Materia - Titulo" (el separador debe llevar espacio, para no partir "e-mail")
PREFIJO_MATERIA = re.compile(r"^\s*([^-–—_]{2,30}?)\s+[-–—]\s+(\S.*)$")


def tipo_de(ruta: Path) -> str:
    ext = ruta.suffix.lower()
    for nombre, extensiones in TIPOS.items():
        if ext in extensiones:
            return nombre
    return "otro"


def huella(ruta: Path) -> str:
    h = hashlib.sha256()
    with ruta.open("rb") as f:
        for bloque in iter(lambda: f.read(1 << 20), b""):
            h.update(bloque)
    return h.hexdigest()


def estable(ruta: Path, espera: float = 0.8) -> bool:
    """Evita tocar archivos que Drive todavia esta descargando."""
    try:
        antes = ruta.stat().st_size
        time.sleep(espera)
        return antes == ruta.stat().st_size and antes > 0
    except OSError:
        return False


def _sin_acentos(texto: str) -> str:
    return "".join(
        c for c in unicodedata.normalize("NFD", texto) if unicodedata.category(c) != "Mn"
    )


def _fecha_del_nombre(stem: str) -> str | None:
    for patron, (i_a, i_m, i_d) in PATRONES_FECHA:
        m = patron.search(stem)
        if m:
            p = m.groups()
            try:
                return date(int(p[i_a]), int(p[i_m]), int(p[i_d])).isoformat()
            except ValueError:
                continue
    return None


def _sin_fecha(stem: str) -> str:
    for patron, _ in PATRONES_FECHA:
        stem = patron.sub(" ", stem)
    return stem


def _pulir(texto: str) -> str:
    texto = SELLO_EPOCH.sub("", texto)
    texto = re.sub(r"[_]+", " ", texto)
    texto = re.sub(r"\(\d+\)\s*$", "", texto)  # copias "(1)" de Drive
    texto = re.sub(r"\s{2,}", " ", texto)
    return texto.strip(" -–—.")


def _canonica(bruta: str, alias: dict[str, str]) -> str:
    clave = _sin_acentos(bruta).strip().lower()
    if clave in alias:
        return alias[clave]
    for k, v in alias.items():
        if _sin_acentos(k).lower() == clave:
            return v
    # Solo capitaliza lo que venga todo en minusculas: asi "Calculo II" no
    # acaba como "Calculo Ii" ni se destroza una sigla que ya venia bien.
    bruta = bruta.strip()
    return bruta.title() if bruta.islower() else bruta


def _titulo_de_reserva(ruta: Path, stem_limpio: str) -> str:
    """Para fotos de camara tipo IMG_20260902_101500, donde no queda titulo:
    usa la hora, que al menos distingue una foto de la pizarra de la siguiente."""
    m = TIEMPO_SEP.search(stem_limpio) or TIEMPO_LARGO.search(stem_limpio)
    if m:
        hora = f"{m.group(1)}:{m.group(3) if m.re is TIEMPO_SEP else m.group(2)}"
    else:
        hora = datetime.fromtimestamp(ruta.stat().st_mtime).strftime("%H:%M")
    etiqueta = "Foto" if tipo_de(ruta) == "imagen" else "Nota"
    return f"{etiqueta} {hora}"


def analizar(ruta: Path, entrada: Path, alias: dict[str, str]) -> tuple[str, str, str]:
    """Deduce (materia, fecha ISO, titulo) del nombre y la ubicacion del archivo."""
    stem = ruta.stem
    fecha = _fecha_del_nombre(stem) or datetime.fromtimestamp(
        ruta.stat().st_mtime
    ).date().isoformat()

    # La fecha se quita ANTES de buscar la materia: "2026-09-01" tiene guiones
    # y si no se limpia el detector de prefijos la confunde con "Materia - Titulo".
    sin_fecha = _pulir(_sin_fecha(stem))
    sin_ruido = _pulir(RUIDO.sub("", sin_fecha))
    limpio = _pulir(TIEMPO_LARGO.sub(" ", TIEMPO_SEP.sub(" ", sin_ruido)))

    relativa = ruta.relative_to(entrada)
    materia = ""
    if len(relativa.parts) > 1:  # Entrada/<materia>/archivo
        materia = _canonica(relativa.parts[0], alias)
        titulo = limpio
    else:
        m = PREFIJO_MATERIA.match(limpio)
        if m and re.search(r"[A-Za-zÁÉÍÓÚÜÑáéíóúüñ]{2}", m.group(1)):
            materia = _canonica(m.group(1), alias)
            titulo = _pulir(m.group(2))
        else:
            titulo = limpio

    if not titulo:
        titulo = _titulo_de_reserva(ruta, sin_fecha)
    return materia or "Sin clasificar", fecha, titulo


def _seguro(nombre: str) -> str:
    nombre = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "", nombre).strip(" .")
    return (nombre or "sin-nombre")[:90]


def destino(cfg: Config, materia: str, fecha: str, titulo: str, ext: str) -> Path:
    carpeta = cfg.apuntes / _seguro(materia) / fecha[:7]
    carpeta.mkdir(parents=True, exist_ok=True)
    base = f"{fecha}_{_seguro(titulo)}"
    candidato = carpeta / f"{base}{ext}"
    n = 2
    while candidato.exists():
        candidato = carpeta / f"{base}-{n}{ext}"
        n += 1
    return candidato


def candidatos(cfg: Config) -> list[tuple[Path, Path]]:
    """Pares (bandeja, archivo) de todas las bandejas configuradas."""
    encontrados = []
    for bandeja in cfg.bandejas:
        for ruta in bandeja.rglob("*"):
            if not ruta.is_file():
                continue
            if ruta.name.startswith(("~", ".")) or ruta.suffix.lower() in IGNORAR:
                continue
            encontrados.append((bandeja, ruta))
    # Primero los que estan dentro de una carpeta de materia: si el mismo
    # contenido llega dos veces, el que se queda es el mejor clasificado.
    def orden(par):
        bandeja, ruta = par
        return (-len(ruta.relative_to(bandeja).parts), ruta.name.lower())

    return sorted(encontrados, key=orden)


def ingerir(cfg: Config, almacen: Almacen, verboso: bool = True) -> dict[str, int]:
    """Procesa las bandejas de entrada. Devuelve un resumen."""
    resumen = {"archivadas": 0, "duplicadas": 0, "omitidas": 0}
    if not cfg.archivar:
        return resumen

    for bandeja, ruta in candidatos(cfg):
        try:
            if not estable(ruta):
                resumen["omitidas"] += 1
                if verboso:
                    print(f"  ... {ruta.name}: aun sincronizando, queda para la proxima")
                continue

            hh = huella(ruta)
            previa = almacen.existe_huella(hh)
            if previa is not None and (cfg.raiz / previa["ruta"]).exists():
                cfg.duplicados.mkdir(parents=True, exist_ok=True)
                shutil.move(str(ruta), str(cfg.duplicados / ruta.name))
                resumen["duplicadas"] += 1
                if verboso:
                    print(f"  = {ruta.name}: repetido de {previa['ruta']}")
                continue

            materia, fecha, titulo = analizar(ruta, bandeja, cfg.materias)
            final = destino(cfg, materia, fecha, titulo, ruta.suffix.lower())
            shutil.move(str(ruta), str(final))
        except (FileNotFoundError, PermissionError):
            # Otra PC con la misma carpeta de Drive se nos adelanto, o Drive
            # estaba moviendo el archivo. No es un error: en la proxima vuelta
            # aparecera ya archivado.
            resumen["omitidas"] += 1
            continue

        tipo = tipo_de(final)
        almacen.registrar(
            {
                "ruta": final.relative_to(cfg.raiz).as_posix(),
                "titulo": titulo,
                "materia": materia,
                "fecha": fecha,
                "tipo": tipo,
                "bytes": final.stat().st_size,
                "huella": hh,
                "etiquetas": "",
                "texto": final.read_text(encoding="utf-8", errors="ignore")[:200_000]
                if tipo == "texto"
                else "",
                "ocr_estado": "hecho" if tipo == "texto" else "pendiente",
            }
        )
        resumen["archivadas"] += 1
        if verboso:
            print(f"  + {materia} · {fecha} · {titulo}")

    for bandeja in cfg.bandejas:
        limpiar_vacias(bandeja)
    return resumen


def limpiar_vacias(raiz: Path) -> None:
    """Quita las carpetas que deja el movil al vaciarse, pero NUNCA las de
    primer nivel: esas son los buzones por materia y deben seguir ahi para
    poder soltar cosas en ellos desde la app de Drive."""
    for carpeta in sorted(raiz.rglob("*"), reverse=True):
        if not carpeta.is_dir() or len(carpeta.relative_to(raiz).parts) < 2:
            continue
        if not any(carpeta.iterdir()):
            carpeta.rmdir()


def reconciliar(cfg: Config, almacen: Almacen) -> dict[str, int]:
    """Sincroniza el indice con el disco: descarta lo borrado y adopta lo que
    haya aparecido en Apuntes/ por otra via (por ejemplo, sincronizado de Drive)."""
    resumen = {"eliminadas": 0, "adoptadas": 0}

    huerfanas = [f["id"] for f in almacen.todas() if not (cfg.raiz / f["ruta"]).exists()]
    resumen["eliminadas"] = almacen.olvidar(huerfanas)

    conocidas = {f["ruta"] for f in almacen.todas()}
    for ruta in sorted(cfg.apuntes.rglob("*")):
        if not ruta.is_file() or ruta.suffix.lower() in IGNORAR:
            continue
        relativa = ruta.relative_to(cfg.raiz).as_posix()
        if relativa in conocidas:
            continue
        partes = ruta.relative_to(cfg.apuntes).parts
        _, fecha, titulo = analizar(ruta, ruta.parent, cfg.materias)
        tipo = tipo_de(ruta)
        almacen.registrar(
            {
                "ruta": relativa,
                "titulo": titulo,
                "materia": partes[0] if len(partes) > 1 else "Sin clasificar",
                "fecha": fecha,
                "tipo": tipo,
                "bytes": ruta.stat().st_size,
                "huella": huella(ruta),
                "etiquetas": "",
                "texto": ruta.read_text(encoding="utf-8", errors="ignore")[:200_000]
                if tipo == "texto"
                else "",
                "ocr_estado": "hecho" if tipo == "texto" else "pendiente",
            }
        )
        resumen["adoptadas"] += 1
    return resumen
