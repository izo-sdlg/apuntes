"""Toma lo que la tableta deja en Entrada/ (o Apuntes-tableta/) y lo archiva,
renombra e indexa, actualizando cuadernos `.xopp` + `.pdf` + `.xopp.bg.pdf`
en sitio por `doc_id` sin crear duplicados."""

from __future__ import annotations

import hashlib
import json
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
    "xopp": {".xopp"},
    "imagen": {".jpg", ".jpeg", ".png", ".webp", ".heic", ".gif", ".bmp"},
    "texto": {".txt", ".md", ".html", ".htm", ".rtf"},
    "audio": {".m4a", ".mp3", ".aac", ".wav", ".opus", ".ogg"},
    "documento": {".docx", ".doc", ".odt", ".pptx"},
}
IGNORAR = {".tmp", ".crdownload", ".part", ".partial", ".ds_store", ".driveupload"}
SUFIJO_MANIFIESTO = ".conexion.json"
SUFIJO_BG_PDF = ".xopp.bg.pdf"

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
TIEMPO_SEP = re.compile(
    r"(?:^|(?<=[_\-. ]))([01]\d|2[0-3])([-_.:])([0-5]\d)(?:\2([0-5]\d))?(?=[_\-. ]|$)"
)
TIEMPO_LARGO = re.compile(
    r"(?:^|(?<=[_\-. ]))([01]\d|2[0-3])([0-5]\d)([0-5]\d)(?=[_\-. ]|$)"
)
# Marca de tiempo epoch que algunas apps pegan al final del nombre al compartir.
SELLO_EPOCH = re.compile(r"[\s_-]*\b\d{10,14}\b\s*$")
# "Materia - Titulo" (el separador debe llevar espacio, para no partir "e-mail")
PREFIJO_MATERIA = re.compile(r"^\s*([^-–—_]{2,30}?)\s+[-–—]\s+(\S.*)$")


def es_manifiesto(ruta: Path) -> bool:
    return ruta.name.lower().endswith(SUFIJO_MANIFIESTO)


def es_bg_pdf(ruta: Path) -> bool:
    return ruta.name.lower().endswith(SUFIJO_BG_PDF)


def ruta_manifiesto_de(ruta: Path) -> Path:
    return ruta.parent / f"{ruta.name}{SUFIJO_MANIFIESTO}"


def leer_manifiesto(ruta: Path) -> dict | None:
    """Lee el micro-manifiesto `<archivo>.conexion.json` si acompaña al archivo."""
    m = ruta_manifiesto_de(ruta)
    if not m.is_file():
        return None
    try:
        datos = json.loads(m.read_text(encoding="utf-8"))
        if isinstance(datos, dict) and str(datos.get("doc_id", "")).strip():
            return datos
    except (OSError, ValueError):
        return None
    return None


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
        if espera > 0:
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
    bruta = bruta.strip()
    return bruta.title() if bruta.islower() else bruta


def _titulo_de_reserva(ruta: Path, stem_limpio: str) -> str:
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


def destino(cfg: Config, materia: str, fecha: str, titulo: str, ext: str,
            permitir_reemplazo: bool = False) -> Path:
    carpeta = cfg.apuntes / _seguro(materia) / fecha[:7]
    carpeta.mkdir(parents=True, exist_ok=True)
    base = f"{fecha}_{_seguro(titulo)}"
    candidato = carpeta / f"{base}{ext}"
    if permitir_reemplazo:
        return candidato
    n = 2
    while candidato.exists():
        candidato = carpeta / f"{base}-{n}{ext}"
        n += 1
    return candidato


def _mover_reemplazando(origen: Path, destino_path: Path) -> None:
    destino_path.parent.mkdir(parents=True, exist_ok=True)
    if origen.resolve() == destino_path.resolve():
        return
    if destino_path.exists():
        destino_path.unlink()
    shutil.move(str(origen), str(destino_path))


def _bg_pdf_de_xopp(ruta_xopp: Path) -> Path:
    return ruta_xopp.parent / f"{ruta_xopp.name}.bg.pdf"


def candidatos(cfg: Config) -> list[tuple[Path, Path]]:
    """Pares (bandeja, archivo) de todas las bandejas configuradas.

    Ignora archivos temporales y micro-manifiestos `.conexion.json`. Ordena los
    `.xopp` antes que `.pdf` y `.xopp.bg.pdf` para emparejarlos en una sola vuelta.
    """
    encontrados = []
    for bandeja in cfg.bandejas:
        if not bandeja.exists():
            continue
        for ruta in bandeja.rglob("*"):
            if not ruta.is_file():
                continue
            if ruta.name.startswith(("~", ".")) or ruta.suffix.lower() in IGNORAR:
                continue
            if es_manifiesto(ruta):
                continue
            encontrados.append((bandeja, ruta))

    def prioridad_ext(ruta: Path) -> int:
        if ruta.suffix.lower() == ".xopp":
            return 0
        if es_bg_pdf(ruta):
            return 2
        return 1

    def orden(par):
        bandeja, ruta = par
        return (-len(ruta.relative_to(bandeja).parts), prioridad_ext(ruta), ruta.name.lower())

    return sorted(encontrados, key=orden)


def _fecha_desde_modificado(modificado: str, respaldo: str) -> str:
    if modificado and len(modificado) >= 10 and re.match(r"^\d{4}-\d{2}-\d{2}", modificado):
        return modificado[:10]
    return respaldo


def _ingerir_con_doc_id(
    cfg: Config,
    almacen: Almacen,
    bandeja: Path,
    ruta: Path,
    meta: dict,
    verboso: bool,
) -> str:
    """Archiva o actualiza en sitio un artefacto etiquetado con `doc_id` (0 duplicados).

    Devuelve `'archivada'` o `'omitida'`.
    """
    doc_id = str(meta.get("doc_id", "")).strip()
    rol = str(meta.get("rol", "")).strip().lower()
    if not rol:
        if es_bg_pdf(ruta):
            rol = "bgpdf"
        elif ruta.suffix.lower() == ".xopp":
            rol = "xopp"
        elif ruta.suffix.lower() == ".pdf":
            rol = "pdf"

    modificado = str(meta.get("modificado", "")).strip()
    mat_analizada, fecha_analizada, tit_analizado = analizar(ruta, bandeja, cfg.materias)

    mat_meta = str(meta.get("materia", "")).strip()
    materia = _canonica(mat_meta, cfg.materias) if mat_meta else mat_analizada
    if not materia:
        materia = "Sin clasificar"

    tit_meta = str(meta.get("titulo", "")).strip()
    titulo = _pulir(tit_meta) if tit_meta else tit_analizado
    if not titulo:
        titulo = tit_analizado

    previa = almacen.por_doc_id(doc_id)
    fecha = previa["fecha"] if previa is not None else _fecha_desde_modificado(modificado, fecha_analizada)

    carpeta_dest = cfg.apuntes / _seguro(materia) / fecha[:7]
    carpeta_dest.mkdir(parents=True, exist_ok=True)
    stem_dest = f"{fecha}_{_seguro(titulo)}"

    # Si es un bgpdf suelto y todavia no existe registro del cuaderno ni .xopp hermano,
    # esperar a la siguiente vuelta a que llegue el .xopp (o si ya existe previa, emparejarlo).
    if rol == "bgpdf" and previa is None:
        xopp_hermano = ruta.parent / ruta.name[:-7]  # quita ".bg.pdf" -> ".xopp"
        if xopp_hermano.exists():
            # El .xopp se encarga de moverlo (o ya se movera si aun no era estable)
            return "omitida"
        # Si llego bgpdf solo (sin .xopp todavia), esperar una vuelta si es muy reciente
        try:
            if time.time() - ruta.stat().st_mtime < 3.0:
                return "omitida"
        except OSError:
            return "omitida"

    manifiesto_archivo = ruta_manifiesto_de(ruta)

    # 1. Caso: ya existe una nota con este doc_id -> actualizar en sitio (0 duplicados!)
    if previa is not None:
        id_nota = previa["id"]
        ruta_prev = cfg.raiz / previa["ruta"] if previa["ruta"] else None
        ruta_xopp_prev = cfg.raiz / previa["ruta_xopp"] if previa["ruta_xopp"] else None

        nuevo_pdf_path = carpeta_dest / f"{stem_dest}.pdf"
        nuevo_xopp_path = carpeta_dest / f"{stem_dest}.xopp"
        nuevo_bg_path = _bg_pdf_de_xopp(nuevo_xopp_path)

        # Si cambió la materia o el título, migrar primero los artefactos existentes
        nueva_ruta_rel = previa["ruta"]
        nueva_xopp_rel = previa["ruta_xopp"]

        if ruta_xopp_prev is not None and ruta_xopp_prev.exists():
            bg_prev = _bg_pdf_de_xopp(ruta_xopp_prev)
            if ruta_xopp_prev.resolve() != nuevo_xopp_path.resolve():
                _mover_reemplazando(ruta_xopp_prev, nuevo_xopp_path)
                nueva_xopp_rel = nuevo_xopp_path.relative_to(cfg.raiz).as_posix()
                if previa["ruta"] == previa["ruta_xopp"]:
                    nueva_ruta_rel = nueva_xopp_rel
            if bg_prev.exists() and bg_prev.resolve() != nuevo_bg_path.resolve():
                _mover_reemplazando(bg_prev, nuevo_bg_path)

        if (
            ruta_prev is not None
            and ruta_prev.exists()
            and previa["ruta"] != previa["ruta_xopp"]
            and ruta_prev.suffix.lower() == ".pdf"
            and ruta_prev.resolve() != nuevo_pdf_path.resolve()
        ):
            _mover_reemplazando(ruta_prev, nuevo_pdf_path)
            nueva_ruta_rel = nuevo_pdf_path.relative_to(cfg.raiz).as_posix()

        # Ahora aplicar el archivo entrante según su rol
        if rol == "bgpdf":
            _mover_reemplazando(ruta, nuevo_bg_path)
            manifiesto_archivo.unlink(missing_ok=True)
            almacen.actualizar(
                id_nota,
                titulo=titulo,
                materia=materia,
                ruta=nueva_ruta_rel,
                ruta_xopp=nueva_xopp_rel,
                modificado_en=modificado or previa["modificado_en"],
            )
            if verboso:
                print(f"  ~ {materia} · {titulo} (actualizado fondo .bg.pdf)")
            return "archivada"

        if rol == "xopp":
            # Emparejar bg.pdf hermano si llegó en la misma bandeja
            bg_bandeja = _bg_pdf_de_xopp(ruta)
            bg_bandeja_meta = ruta_manifiesto_de(bg_bandeja)
            _mover_reemplazando(ruta, nuevo_xopp_path)
            manifiesto_archivo.unlink(missing_ok=True)
            if bg_bandeja.is_file():
                _mover_reemplazando(bg_bandeja, nuevo_bg_path)
                bg_bandeja_meta.unlink(missing_ok=True)

            rel_xopp = nuevo_xopp_path.relative_to(cfg.raiz).as_posix()
            campos = {
                "titulo": titulo,
                "materia": materia,
                "ruta_xopp": rel_xopp,
                "modificado_en": modificado or previa["modificado_en"],
            }
            # Si todavía no hay PDF principal, el .xopp sigue siendo la ruta principal
            if not nueva_ruta_rel or previa["tipo"] == "xopp" or previa["ruta"] == previa["ruta_xopp"]:
                campos["ruta"] = rel_xopp
                campos["tipo"] = "xopp"
                campos["bytes"] = nuevo_xopp_path.stat().st_size
                campos["huella"] = huella(nuevo_xopp_path)
            else:
                campos["ruta"] = nueva_ruta_rel
            almacen.actualizar(id_nota, **campos)
            if verboso:
                print(f"  ~ {materia} · {titulo} (actualizado .xopp)")
            return "archivada"

        # rol == "pdf" (u otro formato principal)
        ext = ruta.suffix.lower() or ".pdf"
        destino_principal = carpeta_dest / f"{stem_dest}{ext}"
        _mover_reemplazando(ruta, destino_principal)
        manifiesto_archivo.unlink(missing_ok=True)
        rel_principal = destino_principal.relative_to(cfg.raiz).as_posix()
        almacen.actualizar(
            id_nota,
            ruta=rel_principal,
            titulo=titulo,
            materia=materia,
            tipo=tipo_de(destino_principal),
            bytes=destino_principal.stat().st_size,
            huella=huella(destino_principal),
            ruta_xopp=nueva_xopp_rel,
            rol=rol or tipo_de(destino_principal),
            modificado_en=modificado or previa["modificado_en"],
            ocr_estado="pendiente",
        )
        if verboso:
            print(f"  ~ {materia} · {titulo} (actualizado {ext})")
        return "archivada"

    # 2. Caso: primera vez que vemos este doc_id -> crear registro único
    if rol == "bgpdf":
        # Llegó bg.pdf sin .xopp previo; archivarlo en sitio sin fila propia
        final_bg = carpeta_dest / f"{stem_dest}.xopp.bg.pdf"
        _mover_reemplazando(ruta, final_bg)
        manifiesto_archivo.unlink(missing_ok=True)
        return "archivada"

    ext = ruta.suffix.lower()
    final = destino(cfg, materia, fecha, titulo, ext, permitir_reemplazo=True)
    bg_bandeja = _bg_pdf_de_xopp(ruta) if rol == "xopp" else None
    bg_bandeja_meta = ruta_manifiesto_de(bg_bandeja) if bg_bandeja is not None else None

    _mover_reemplazando(ruta, final)
    manifiesto_archivo.unlink(missing_ok=True)

    if bg_bandeja is not None and bg_bandeja.is_file():
        _mover_reemplazando(bg_bandeja, _bg_pdf_de_xopp(final))
        if bg_bandeja_meta is not None:
            bg_bandeja_meta.unlink(missing_ok=True)

    rel = final.relative_to(cfg.raiz).as_posix()
    tipo = tipo_de(final)
    almacen.registrar(
        {
            "ruta": rel,
            "titulo": titulo,
            "materia": materia,
            "fecha": fecha,
            "tipo": tipo,
            "bytes": final.stat().st_size,
            "huella": huella(final),
            "etiquetas": "",
            "texto": "",
            "ocr_estado": "hecho" if tipo == "xopp" else "pendiente",
            "doc_id": doc_id,
            "rol": rol or tipo,
            "ruta_xopp": rel if tipo == "xopp" else "",
            "modificado_en": modificado,
        }
    )
    if verboso:
        print(f"  + {materia} · {fecha} · {titulo} ({tipo})")
    return "archivada"


def ingerir(cfg: Config, almacen: Almacen, verboso: bool = True,
            espera_estable: float = 0.8) -> dict[str, int]:
    """Procesa las bandejas de entrada. Devuelve un resumen."""
    resumen = {"archivadas": 0, "duplicadas": 0, "omitidas": 0}
    if not cfg.archivar:
        return resumen

    for bandeja, ruta in candidatos(cfg):
        if not ruta.exists():
            # Pudo haber sido movido como .xopp.bg.pdf hermano del .xopp recién procesado.
            continue
        try:
            if not estable(ruta, espera=espera_estable):
                resumen["omitidas"] += 1
                if verboso:
                    print(f"  ... {ruta.name}: aun sincronizando, queda para la proxima")
                continue

            meta = leer_manifiesto(ruta)
            if meta is not None:
                estado = _ingerir_con_doc_id(cfg, almacen, bandeja, ruta, meta, verboso)
                if estado == "archivada":
                    resumen["archivadas"] += 1
                else:
                    resumen["omitidas"] += 1
                continue

            # Ignorar .xopp.bg.pdf sueltos sin manifiesto si su .xopp está en la carpeta
            if es_bg_pdf(ruta):
                xopp_hermano = ruta.parent / ruta.name[:-7]
                if xopp_hermano.exists():
                    continue
                resumen["omitidas"] += 1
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
            bg_hermano = _bg_pdf_de_xopp(ruta) if ruta.suffix.lower() == ".xopp" else None
            shutil.move(str(ruta), str(final))
            if bg_hermano is not None and bg_hermano.is_file():
                _mover_reemplazando(bg_hermano, _bg_pdf_de_xopp(final))
        except (FileNotFoundError, PermissionError):
            resumen["omitidas"] += 1
            continue

        tipo = tipo_de(final)
        rel = final.relative_to(cfg.raiz).as_posix()
        almacen.registrar(
            {
                "ruta": rel,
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
                "ocr_estado": "hecho" if tipo in ("texto", "xopp") else "pendiente",
                "ruta_xopp": rel if tipo == "xopp" else "",
            }
        )
        resumen["archivadas"] += 1
        if verboso:
            print(f"  + {materia} · {fecha} · {titulo}")

    # Limpiar posibles manifiestos huérfanos en bandejas
    for bandeja in cfg.bandejas:
        if not bandeja.exists():
            continue
        for m in bandeja.rglob(f"*{SUFIJO_MANIFIESTO}"):
            objetivo = m.parent / m.name[: -len(SUFIJO_MANIFIESTO)]
            if not objetivo.exists():
                m.unlink(missing_ok=True)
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
    haya aparecido en Apuntes/ por otra via (sin duplicar `.xopp` + `.pdf` hermanos)."""
    resumen = {"eliminadas": 0, "adoptadas": 0}

    huerfanas = []
    for f in almacen.todas():
        existe_principal = bool(f["ruta"]) and (cfg.raiz / f["ruta"]).exists()
        existe_xopp = bool(f["ruta_xopp"]) and (cfg.raiz / f["ruta_xopp"]).exists()
        if not existe_principal and not existe_xopp:
            huerfanas.append(f["id"])
        elif not existe_principal and existe_xopp:
            # Quedó vivo solo el .xopp: promoverlo como ruta principal
            p_xopp = cfg.raiz / f["ruta_xopp"]
            almacen.actualizar(
                f["id"],
                ruta=f["ruta_xopp"],
                tipo="xopp",
                bytes=p_xopp.stat().st_size,
                huella=huella(p_xopp),
            )
    resumen["eliminadas"] = almacen.olvidar(huerfanas)

    conocidas = set()
    por_ruta_pdf: dict[str, int] = {}
    for f in almacen.todas():
        conocidas.add(f["ruta"])
        if f["ruta_xopp"]:
            conocidas.add(f["ruta_xopp"])
        if f["ruta"].lower().endswith(".pdf"):
            por_ruta_pdf[f["ruta"][:-4]] = f["id"]

    if not cfg.apuntes.exists():
        return resumen

    # Primero PDFs e imágenes, luego .xopp para que un .xopp hermano se vincule a su PDF
    archivos_ordenados = sorted(
        (
            r for r in cfg.apuntes.rglob("*")
            if r.is_file()
            and r.suffix.lower() not in IGNORAR
            and not es_manifiesto(r)
            and not es_bg_pdf(r)
        ),
        key=lambda r: (1 if r.suffix.lower() == ".xopp" else 0, r.as_posix()),
    )

    for ruta in archivos_ordenados:
        relativa = ruta.relative_to(cfg.raiz).as_posix()
        if relativa in conocidas:
            continue

        # Si es un .xopp cuyo PDF hermano ya está indexado, vincularlos en una sola fila
        if ruta.suffix.lower() == ".xopp":
            base_rel = relativa[:-5]
            id_pdf = por_ruta_pdf.get(base_rel)
            if id_pdf is not None:
                almacen.actualizar(id_pdf, ruta_xopp=relativa)
                conocidas.add(relativa)
                continue

        partes = ruta.relative_to(cfg.apuntes).parts
        _, fecha, titulo = analizar(ruta, ruta.parent, cfg.materias)
        tipo = tipo_de(ruta)
        nuevo_id = almacen.registrar(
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
                "ocr_estado": "hecho" if tipo in ("texto", "xopp") else "pendiente",
                "ruta_xopp": relativa if tipo == "xopp" else "",
            }
        )
        conocidas.add(relativa)
        if relativa.lower().endswith(".pdf"):
            por_ruta_pdf[relativa[:-4]] = nuevo_id
        resumen["adoptadas"] += 1
    return resumen
