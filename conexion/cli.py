"""Interfaz de linea de comandos:  python -m conexion <orden>"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
import threading
import time
from pathlib import Path

from . import __version__, ocr
from .almacen import Almacen
from .config import asegurar_clave, cargar
from .ingesta import ingerir, reconciliar
from .servidor import arrancar_portapapeles, servir


def _abrir():
    cfg = cargar()
    cfg.preparar()
    return cfg, Almacen(cfg.base_datos)


def orden_inicializar(_args) -> int:
    cfg, almacen = _abrir()
    print("\n  Carpetas listas:\n")
    print(f"    Bandeja de entrada   {cfg.entrada}")
    print(f"    Archivo de apuntes   {cfg.apuntes}")
    print(f"    Duplicados           {cfg.duplicados}")
    print(f"    Indice               {cfg.base_datos}\n")
    print("  Siguiente paso: haz que la tableta suelte los PDF/fotos en la")
    print("  bandeja de entrada (via Google Drive) y ejecuta:  conexion arrancar\n")
    almacen.cerrar()
    return 0


def orden_ingerir(args) -> int:
    cfg, almacen = _abrir()
    print("\n  Revisando la bandeja de entrada...")
    r = ingerir(cfg, almacen)
    print(
        f"\n  {r['archivadas']} archivadas · {r['duplicadas']} duplicadas · "
        f"{r['omitidas']} en espera"
    )
    if not args.sin_ocr:
        o = ocr.procesar(cfg, almacen)
        if o["leidas"]:
            print(f"  {o['leidas']} paginas leidas por OCR")
    almacen.cerrar()
    return 0


def orden_reconciliar(_args) -> int:
    cfg, almacen = _abrir()
    r = reconciliar(cfg, almacen)
    print(
        f"\n  Indice al dia: {r['adoptadas']} añadidas, {r['eliminadas']} descartadas\n"
    )
    almacen.cerrar()
    return 0


INSTRUCCIONES_GOOGLE = """
  Falta el cliente OAuth. Es un archivo que genera Google y que solo hay que
  conseguir una vez. Pasos, todos en el navegador:

    1. Entra en  https://console.cloud.google.com/projectcreate
       y crea un proyecto (el nombre da igual, por ejemplo "apuntes").

    2. Con ese proyecto elegido arriba, ve a
       https://console.cloud.google.com/apis/library/drive.googleapis.com
       y pulsa HABILITAR.

    3. En  https://console.cloud.google.com/auth/overview
       configura la pantalla de consentimiento: tipo Externo, pon tu correo
       donde lo pida y guarda. Luego, en Audiencia, anadete a ti mismo como
       usuario de prueba.

    4. En  https://console.cloud.google.com/auth/clients
       crea un cliente de tipo "Aplicacion de escritorio" y descarga su JSON.

    5. Guarda ese archivo como:
       {ruta}

  Cuando lo tengas, vuelve a ejecutar:  conexion google
"""


def orden_google(_args) -> int:
    """Autoriza el acceso a Drive para el OCR."""
    from . import googledrive

    cfg = cargar()
    cred = googledrive.Credenciales(cfg.credenciales)

    if not cred.hay_cliente():
        print(INSTRUCCIONES_GOOGLE.format(ruta=cred.archivo_cliente))
        return 1

    try:
        print(googledrive.autorizar(cred))
    except googledrive.ErrorGoogle as e:
        print(f"\n  No se pudo autorizar: {e}\n")
        return 1

    print("\n  Ya puedes pasar OCR a lo pendiente con:  conexion ocr\n")
    return 0


def orden_ocr(_args) -> int:
    cfg, almacen = _abrir()
    print(f"\n  Motor de OCR: {cfg.ocr_motor}")
    r = ocr.procesar(cfg, almacen, limite=500)
    print(
        f"\n  {r['leidas']} leidas · {r['omitidas']} omitidas · {r['errores']} errores\n"
    )
    almacen.cerrar()
    return 0


def orden_buscar(args) -> int:
    cfg, almacen = _abrir()
    consulta = " ".join(args.texto)
    filas = almacen.buscar(consulta, args.materia, limite=args.limite)
    if not filas:
        print("\n  Sin resultados.\n")
    else:
        print(f"\n  {len(filas)} resultado(s):\n")
        for f in filas:
            print(f"  [{f['id']:>4}] {f['fecha']}  {f['materia']:<18} {f['titulo']}")
            extracto = (f["extracto"] or "").replace("\n", " ").strip()
            if extracto:
                limpio = extracto.replace("<b>", "«").replace("</b>", "»")
                print(f"         {limpio[:120]}")
        print(f"\n  Los archivos estan en {cfg.apuntes}\n")
    almacen.cerrar()
    return 0


def orden_estado(_args) -> int:
    cfg, almacen = _abrir()
    filas = almacen.todas()
    pendientes = sum(1 for f in filas if f["ocr_estado"] == "pendiente")
    en_bandeja = sum(1 for b in cfg.bandejas
                     for p in b.rglob("*") if p.is_file())
    print(f"\n  conexion {__version__}\n")
    print(f"    Raiz            {cfg.raiz}")
    print(f"    Bandejas        {', '.join(str(b) for b in cfg.bandejas)}")
    print(f"    Papel de la PC  {'archiva' if cfg.archivar else 'solo lectura'}")
    print(f"    Notas indexadas {len(filas)}")
    print(f"    En la bandeja   {en_bandeja}")
    print(f"    Sin OCR         {pendientes}  (motor: {cfg.ocr_motor})")
    print("\n    Materias:")
    for nombre, n in almacen.materias():
        print(f"      {n:>4}  {nombre}")
    print()
    almacen.cerrar()
    return 0


def _bucle_vigilancia(cfg, almacen, intervalo: int, silencioso: bool = False) -> None:
    while True:
        try:
            r = ingerir(cfg, almacen, verboso=not silencioso)
            if r["archivadas"]:
                ocr.procesar(cfg, almacen, verboso=not silencioso)
        except Exception as e:  # noqa: BLE001 — el vigilante nunca debe morir
            print(f"  ! error en la ingesta: {e}")
        time.sleep(intervalo)


def orden_vigilar(args) -> int:
    cfg, almacen = _abrir()
    print(f"\n  Vigilando {cfg.entrada} cada {args.intervalo}s. Ctrl+C para parar.\n")
    try:
        _bucle_vigilancia(cfg, almacen, args.intervalo)
    except KeyboardInterrupt:
        print("\n  Vigilancia detenida.")
    almacen.cerrar()
    return 0


def _localizar_apuntes_exe() -> Path | None:
    """Busca el ejecutable nativo de Apuntes Windows («Papel Calmo»)."""
    candidatos: list[Path] = []
    local_app = os.environ.get("LOCALAPPDATA")
    if local_app:
        candidatos.append(Path(local_app) / "Apuntes" / "app" / "Apuntes.exe")
        candidatos.append(Path(local_app) / "Programs" / "Apuntes" / "Apuntes.exe")
    prog_files = os.environ.get("ProgramFiles")
    if prog_files:
        candidatos.append(Path(prog_files) / "Apuntes" / "Apuntes.exe")
    raiz_repo = Path(__file__).resolve().parent.parent
    candidatos.append(
        raiz_repo / "windows" / "app" / "build" / "compose" / "binaries" / "main" / "app" / "Apuntes" / "Apuntes.exe"
    )
    for ruta in candidatos:
        if ruta.is_file():
            return ruta
    return None


def orden_app(_args) -> int:
    """Lanza la aplicación nativa Windows de Apuntes «Papel Calmo» (reemplazo de Tkinter)."""
    exe = _localizar_apuntes_exe()
    if exe is not None:
        subprocess.Popen([str(exe)], cwd=str(exe.parent))
        return 0
    print(
        "\n  La interfaz legada Tkinter fue sustituida por la app nativa Apuntes Windows («Papel Calmo»).\n"
        "  No se encontró Apuntes.exe instalado en %LOCALAPPDATA%\\Apuntes\\app\\.\n"
        "  Instala Apuntes-1.0.0.msi o compílalo con:\n"
        "    powershell -ExecutionPolicy Bypass -File windows\\scripts\\empaquetar_release.ps1 -InstalarLocal\n"
    )
    return 1


def _preparar_portapapeles(cfg):
    """El portapapeles lleva contrasenas y codigos, y el servidor escucha en
    toda la WiFi: aqui no se sirve sin clave. Si no habia, se inventa una y se
    deja escrita en conexion.toml."""
    if not cfg.portapapeles:
        return None
    if asegurar_clave(cfg):
        print(f"\n  Clave nueva para esta PC: {cfg.clave}")
        print("  Anotada en conexion.toml. Ponla tambien en la tableta.")
    return arrancar_portapapeles(cfg)


def orden_servir(_args) -> int:
    cfg, almacen = _abrir()
    papel = _preparar_portapapeles(cfg)
    servir(cfg, almacen, papel=papel)
    almacen.cerrar()
    return 0


def orden_arrancar(args) -> int:
    """Vigilante + visor web, todo junto. Es la orden de uso diario."""
    cfg, almacen = _abrir()
    reconciliar(cfg, almacen)
    hilo = threading.Thread(
        target=_bucle_vigilancia,
        args=(cfg, almacen, args.intervalo, True),
        daemon=True,
    )
    hilo.start()
    print(f"\n  Vigilando la bandeja cada {args.intervalo}s.")
    servir(cfg, almacen, papel=_preparar_portapapeles(cfg))
    almacen.cerrar()
    return 0


def construir_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(
        prog="conexion",
        description="Puente entre la Honor Pad 9 y el resto de tus dispositivos.",
    )
    p.add_argument("--version", action="version", version=f"conexion {__version__}")
    sub = p.add_subparsers(dest="orden", required=True)

    s = sub.add_parser("inicializar", help="crea las carpetas y el indice")
    s.set_defaults(func=orden_inicializar)

    s = sub.add_parser("ingerir", help="archiva lo que haya en la bandeja de entrada")
    s.add_argument("--sin-ocr", action="store_true")
    s.set_defaults(func=orden_ingerir)

    s = sub.add_parser("vigilar", help="ingiere en bucle")
    s.add_argument("--intervalo", type=int, default=20)
    s.set_defaults(func=orden_vigilar)

    s = sub.add_parser("ocr", help="pasa OCR a lo pendiente")
    s.set_defaults(func=orden_ocr)

    s = sub.add_parser("buscar", help="busca en todos tus apuntes")
    s.add_argument("texto", nargs="*")
    s.add_argument("--materia", default="")
    s.add_argument("--limite", type=int, default=25)
    s.set_defaults(func=orden_buscar)

    s = sub.add_parser("app", help="abre la ventana de Apuntes (uso diario)")
    s.set_defaults(func=orden_app)

    s = sub.add_parser("servir", help="abre el visor web en la red local")
    s.set_defaults(func=orden_servir)

    s = sub.add_parser("arrancar", help="vigilante + visor web (uso diario)")
    s.add_argument("--intervalo", type=int, default=20)
    s.set_defaults(func=orden_arrancar)

    s = sub.add_parser("google", help="autoriza el OCR de Google Drive")
    s.set_defaults(func=orden_google)

    s = sub.add_parser("estado", help="resumen de lo que hay guardado")
    s.set_defaults(func=orden_estado)

    s = sub.add_parser("reconciliar", help="pone el indice al dia con el disco")
    s.set_defaults(func=orden_reconciliar)

    return p


def main(argv: list[str] | None = None) -> int:
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except (AttributeError, ValueError):
        pass
    args = construir_parser().parse_args(argv)
    return args.func(args)
