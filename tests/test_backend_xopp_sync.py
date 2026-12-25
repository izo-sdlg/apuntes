"""Pruebas integrales del backend Windows (F2.6):
- Migración segura de `indice.sqlite3` existente sin pérdida de notas.
- Ingesta de lotes `.xopp` + `.pdf` + `.xopp.bg.pdf` vía `POST /api/subir` y `Apuntes-tableta/`.
- Actualización en sitio por `doc_id` (3 reenvíos + cambio de título y materia = 0 duplicados).
- Endpoint `GET /api/notas/sync`.
- Extracción instantánea de `<preview>` PNG desde `.xopp` sin PowerShell.
- Reconciliación sin duplicar `.xopp` + `.pdf` ni adoptar `.xopp.bg.pdf` / `.conexion.json`.
"""

from __future__ import annotations

import base64
import gzip
import hashlib
import json
import sqlite3
import tempfile
import threading
import unittest
import urllib.parse
import urllib.request
import zlib
import struct
from pathlib import Path

from conexion import miniaturas
from conexion.almacen import Almacen
from conexion.config import cargar
from conexion.ingesta import ingerir, reconciliar
from conexion.servidor import crear_servidor


def _png_valido_bytes() -> bytes:
    """Genera un PNG válido 2x2 usando solo stdlib Python (zlib + struct)."""
    def chunk(tipo: bytes, datos: bytes) -> bytes:
        crc = zlib.crc32(tipo + datos) & 0xFFFFFFFF
        return struct.pack(">I", len(datos)) + tipo + datos + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", 2, 2, 8, 2, 0, 0, 0)
    raw = b"\x00\x00\x7a\xff\x00\x7a\xff" * 2
    idat = zlib.compress(raw)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")


def _xopp_bytes(titulo: str, con_preview: bool = True, con_pdf: bool = True) -> bytes:
    prev = ""
    if con_preview:
        prev = f"<preview>{base64.b64encode(_png_valido_bytes()).decode('ascii')}</preview>\n"
    bg = (
        '<background type="pdf" domain="attach" filename="bg.pdf" pageno="1"/>'
        if con_pdf
        else '<background type="solid" color="#ffffffff" style="graph"/>'
    )
    xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="no"?>\n'
        '<xournal creator="Apuntes-Android (xopp v4)" fileversion="4">\n'
        f"<title>{titulo}</title>\n"
        f"{prev}"
        '<page width="595.2756" height="841.8898">\n'
        f"{bg}\n"
        "<layer>\n"
        '<stroke tool="pen" color="#1d1f24ff" width="0.85" capStyle="round">10 10 80 80</stroke>\n'
        "</layer>\n"
        "</page>\n"
        "</xournal>\n"
    )
    return gzip.compress(xml.encode("utf-8"))


def _pdf_minimo(etiqueta: str) -> bytes:
    return f"%PDF-1.4\n%{etiqueta}\n1 0 obj << /Type /Catalog >> endobj\n%%EOF\n".encode("ascii")


class BackendXoppSyncTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory(prefix="conexion_f26_")
        self.tmp = Path(self._tmp.name)
        self.raiz = self.tmp / "Apuntes"
        self.buzon_drive = self.tmp / "Apuntes-tableta"
        self.raiz.mkdir()
        self.buzon_drive.mkdir()
        toml = self.tmp / "conexion.toml"
        toml.write_text(
            f"""
[rutas]
raiz = "{self.raiz.as_posix()}"
buzon_tableta = "{self.buzon_drive.as_posix()}"
entrada = "Entrada"
apuntes = "Clases"
duplicados = "_Duplicados"

[pc]
archivar = true

[servidor]
puerto = 0
clave = "clave-test-f26"

[portapapeles]
activo = false

[ocr]
motor = "ninguno"

[materias]
"calc" = "Cálculo II"
"discretas" = "Estructuras Discretas"
"arqui" = "Arquitectura de Computadores"
""",
            encoding="utf-8",
        )
        self.cfg = cargar(toml)
        self.cfg.preparar()

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_migracion_segura_bd_legada(self) -> None:
        bd_path = self.tmp / "legada.sqlite3"
        cx = sqlite3.connect(bd_path)
        cx.executescript(
            """
            CREATE TABLE notas (
                id INTEGER PRIMARY KEY,
                ruta TEXT NOT NULL UNIQUE,
                titulo TEXT NOT NULL,
                materia TEXT NOT NULL,
                fecha TEXT NOT NULL,
                tipo TEXT NOT NULL,
                bytes INTEGER NOT NULL,
                huella TEXT NOT NULL,
                etiquetas TEXT NOT NULL DEFAULT '',
                texto TEXT NOT NULL DEFAULT '',
                ocr_estado TEXT NOT NULL DEFAULT 'pendiente',
                creado TEXT NOT NULL,
                actualizado TEXT NOT NULL
            );
            INSERT INTO notas VALUES (
                1, 'Clases/Cálculo II/2026-10/2026-10-01_Viejo.pdf',
                'Viejo', 'Cálculo II', '2026-10-01', 'pdf', 120, 'abcd',
                '', '', 'pendiente', '2026-10-01T00:00:00', '2026-10-01T00:00:00'
            );
            """
        )
        cx.commit()
        cx.close()

        alm = Almacen(bd_path)
        try:
            cols = {r["name"] for r in alm.cx.execute("PRAGMA table_info(notas)").fetchall()}
            self.assertTrue({"doc_id", "rol", "ruta_xopp", "modificado_en"}.issubset(cols))
            fila = alm.obtener(1)
            self.assertIsNotNone(fila)
            self.assertEqual("Viejo", fila["titulo"])
            self.assertEqual("", fila["doc_id"])
        finally:
            alm.cerrar()

    def test_subida_http_actualizacion_3_veces_cambio_materia_y_sync_endpoint(self) -> None:
        alm = Almacen(self.tmp / "indice_test.sqlite3")
        srv = crear_servidor(self.cfg, alm, None)
        self.assertIsNotNone(srv)
        puerto = srv.server_address[1]
        hilo = threading.Thread(target=srv.serve_forever, daemon=True)
        hilo.start()

        def subir(nombre: str, materia: str, doc_id: str, rol: str, mod: str, data: bytes) -> dict:
            req = urllib.request.Request(
                f"http://127.0.0.1:{puerto}/api/subir",
                data=data,
                method="POST",
                headers={
                    "X-Clave": self.cfg.clave,
                    "X-Nombre": urllib.parse.quote(nombre),
                    "X-Materia": urllib.parse.quote(materia),
                    "X-Doc-Id": urllib.parse.quote(doc_id),
                    "X-Rol": urllib.parse.quote(rol),
                    "X-Modificado": urllib.parse.quote(mod),
                },
            )
            with urllib.request.urlopen(req, timeout=5) as resp:
                return json.loads(resp.read().decode("utf-8"))

        try:
            doc_id = "doc_f26_0001"
            # --- Envío 1: bgpdf + xopp + pdf en Cálculo II ---
            subir("Integrales.xopp.bg.pdf", "calc", doc_id, "bgpdf", "2026-12-25T10:00:00Z", _pdf_minimo("bg-v1"))
            subir("Integrales.xopp", "calc", doc_id, "xopp", "2026-12-25T10:00:00Z", _xopp_bytes("Integrales v1"))
            subir("Integrales.pdf", "calc", doc_id, "pdf", "2026-12-25T10:00:00Z", _pdf_minimo("export-v1"))

            res1 = ingerir(self.cfg, alm, verboso=False, espera_estable=0.0)
            self.assertGreaterEqual(res1["archivadas"], 2)
            self.assertEqual(0, res1["duplicadas"])
            self.assertEqual(1, len(alm.todas()))

            fila1 = alm.por_doc_id(doc_id)
            self.assertIsNotNone(fila1)
            self.assertEqual("Cálculo II", fila1["materia"])
            self.assertEqual("pdf", fila1["tipo"])
            self.assertTrue(fila1["ruta"].endswith(".pdf"))
            self.assertTrue(fila1["ruta_xopp"].endswith(".xopp"))
            p_xopp_1 = self.raiz / fila1["ruta_xopp"]
            p_bg_1 = p_xopp_1.parent / f"{p_xopp_1.name}.bg.pdf"
            self.assertTrue(p_xopp_1.is_file())
            self.assertTrue(p_bg_1.is_file())

            # --- Envío 2: edición de contenido y título en la misma materia ---
            xopp_v2 = _xopp_bytes("Integrales impropias")
            subir("Integrales impropias.xopp", "calc", doc_id, "xopp", "2026-12-25T11:00:00Z", xopp_v2)
            subir("Integrales impropias.pdf", "calc", doc_id, "pdf", "2026-12-25T11:00:00Z", _pdf_minimo("export-v2"))
            ingerir(self.cfg, alm, verboso=False, espera_estable=0.0)

            self.assertEqual(1, len(alm.todas()))
            # El archivo antiguo fue reemplazado/renombrado sin dejar residuos
            self.assertFalse(p_xopp_1.exists())
            self.assertFalse(p_bg_1.exists())

            # --- Envío 3: cambio de materia (Cálculo II -> Estructuras Discretas) vía buzón Drive ---
            carpeta_drive = self.buzon_drive / "discretas"
            carpeta_drive.mkdir(parents=True, exist_ok=True)
            xopp_v3 = _xopp_bytes("Grafos y series")
            pdf_v3 = _pdf_minimo("export-v3")
            (carpeta_drive / "Grafos y series.xopp").write_bytes(xopp_v3)
            (carpeta_drive / "Grafos y series.xopp.conexion.json").write_text(
                json.dumps({
                    "doc_id": doc_id, "rol": "xopp", "titulo": "Grafos y series",
                    "materia": "discretas", "modificado": "2026-12-25T12:00:00Z",
                }),
                encoding="utf-8",
            )
            (carpeta_drive / "Grafos y series.pdf").write_bytes(pdf_v3)
            (carpeta_drive / "Grafos y series.pdf.conexion.json").write_text(
                json.dumps({
                    "doc_id": doc_id, "rol": "pdf", "titulo": "Grafos y series",
                    "materia": "discretas", "modificado": "2026-12-25T12:00:00Z",
                }),
                encoding="utf-8",
            )

            ingerir(self.cfg, alm, verboso=False, espera_estable=0.0)

            self.assertEqual(1, len(alm.todas()))
            fila3 = alm.por_doc_id(doc_id)
            self.assertEqual("Estructuras Discretas", fila3["materia"])
            self.assertEqual("Grafos y series", fila3["titulo"])

            # Verificar 0 duplicados en Clases/ y 0 archivos en _Duplicados/
            todos_clases = [p for p in self.cfg.apuntes.rglob("*") if p.is_file()]
            nombres_clases = sorted(p.name for p in todos_clases)
            self.assertEqual(
                [
                    "2026-12-25_Grafos y series.pdf",
                    "2026-12-25_Grafos y series.xopp",
                    "2026-12-25_Grafos y series.xopp.bg.pdf",
                ],
                nombres_clases,
            )
            self.assertEqual([], list(self.cfg.duplicados.rglob("*")))

            # Verificar GET /api/notas/sync
            req_sync = urllib.request.Request(
                f"http://127.0.0.1:{puerto}/api/notas/sync",
                headers={"X-Clave": self.cfg.clave},
            )
            with urllib.request.urlopen(req_sync, timeout=5) as resp_sync:
                lista_sync = json.loads(resp_sync.read().decode("utf-8"))
            self.assertEqual(1, len(lista_sync))
            item = lista_sync[0]
            self.assertEqual(doc_id, item["doc_id"])
            self.assertEqual(hashlib.sha256(xopp_v3).hexdigest(), item["huella_xopp"])
            self.assertGreater(item["mtime_xopp"], 0)
            self.assertEqual("Estructuras Discretas", item["materia"])

            # Reconciliar no debe crear filas duplicadas ni adoptar .xopp.bg.pdf
            rec = reconciliar(self.cfg, alm)
            self.assertEqual(0, rec["adoptadas"])
            self.assertEqual(0, rec["eliminadas"])
            self.assertEqual(1, len(alm.todas()))
        finally:
            srv.shutdown()
            srv.server_close()
            alm.cerrar()

    def test_miniatura_preview_xopp_instantanea_sin_powershell(self) -> None:
        origen = self.tmp / "cuaderno.xopp"
        origen.write_bytes(_xopp_bytes("Nota con preview", con_preview=True, con_pdf=False))
        salida = self.tmp / "cache" / "thumb.png"

        self.assertTrue(miniaturas.se_puede(origen))
        ok = miniaturas.generar(origen, salida)
        self.assertTrue(ok)
        self.assertTrue(salida.is_file())
        self.assertTrue(salida.read_bytes().startswith(b"\x89PNG"))

        # Probar también sobre el .xopp real del usuario si está disponible en el Escritorio
        real = Path.home() / "Desktop" / "2026-12-09-Nota-17-04.xopp"
        if real.is_file():
            salida_real = self.tmp / "cache" / "real_thumb.png"
            self.assertTrue(miniaturas.generar(real, salida_real))
            self.assertTrue(salida_real.read_bytes().startswith(b"\x89PNG"))


if __name__ == "__main__":
    unittest.main()
