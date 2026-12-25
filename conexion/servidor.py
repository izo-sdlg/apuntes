"""Visor web local: abre tus apuntes desde el movil, la tableta o cualquier
navegador de la misma red WiFi."""

from __future__ import annotations

import hashlib
import json
import mimetypes
import os
import socket
import threading
import webbrowser
from datetime import datetime, timezone
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, unquote, urlparse

from .almacen import Almacen
from .config import Config, carpeta_recursos
from .portapapeles import ESPERA_LARGA, Portapapeles

WEB = carpeta_recursos() / "web"
LIMITE_SUBIDA = 512 * 1024 * 1024  # 512 MB por archivo
SUFIJO_MANIFIESTO = ".conexion.json"


def _sha256_archivo(ruta: Path) -> str:
    h = hashlib.sha256()
    with ruta.open("rb") as f:
        for bloque in iter(lambda: f.read(1 << 20), b""):
            h.update(bloque)
    return h.hexdigest()


def _quitar_extensiones_cuaderno(nombre: str) -> str:
    bajo = nombre.lower()
    if bajo.endswith(".xopp.bg.pdf"):
        return nombre[:-12]
    if bajo.endswith(".xopp"):
        return nombre[:-5]
    if bajo.endswith(".pdf"):
        return nombre[:-4]
    return Path(nombre).stem


def _nombre_seguro(bruto: str) -> str:
    """Impide que la tableta escriba fuera de la bandeja."""
    bruto = bruto.replace("\\", "/").split("/")[-1]
    limpio = "".join(c for c in bruto if c.isprintable() and c not in '<>:"|?*')
    limpio = limpio.strip(" .")
    return limpio[:120]


def ip_local() -> str:
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("8.8.8.8", 80))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def _fila_a_dict(fila) -> dict:
    d = dict(fila)
    d["extracto"] = d.get("extracto") or (d.get("texto") or "")[:180]
    d.pop("texto", None)
    d["kb"] = round(d["bytes"] / 1024)
    d["etiquetas"] = [e for e in d["etiquetas"].split(",") if e]
    return d


class ServidorExclusivo(ThreadingHTTPServer):
    """En Windows, SO_REUSEADDR no reserva el puerto: se lo quita a quien ya lo
    tenia, y el visor anterior queda mudo sin avisar. Desactivarlo hace que un
    segundo arranque falle limpiamente, que es lo que queremos."""

    allow_reuse_address = os.name != "nt"


def crear_manejador(cfg: Config, almacen: Almacen, papel: Portapapeles | None = None):
    class Manejador(BaseHTTPRequestHandler):
        server_version = "conexion"

        # --- utilidades ---------------------------------------------------
        def log_message(self, formato, *args):
            codigo = str(args[1]) if len(args) > 1 else ""
            if not codigo.startswith("2"):
                super().log_message(formato, *args)

        def _autorizado(self, consulta: dict) -> bool:
            if not cfg.clave:
                return True
            if consulta.get("k", [""])[0] == cfg.clave:
                return True
            # La app de la tableta la manda en cabecera: no ensucia el registro
            # ni se queda escrita en ninguna dirección.
            if self.headers.get("X-Clave", "") == cfg.clave:
                return True
            return f"conexion_k={cfg.clave}" in self.headers.get("Cookie", "")

        def _json(self, datos, estado=HTTPStatus.OK):
            cuerpo = json.dumps(datos, ensure_ascii=False).encode("utf-8")
            self.send_response(estado)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(cuerpo)))
            self.end_headers()
            self.wfile.write(cuerpo)

        def _sin_novedad(self):
            """204: la tableta preguntó, no había nada nuevo. Sin cuerpo."""
            self.send_response(HTTPStatus.NO_CONTENT)
            self.send_header("Content-Length", "0")
            self.end_headers()

        def _texto(self, mensaje: str, estado=HTTPStatus.NOT_FOUND):
            cuerpo = mensaje.encode("utf-8")
            self.send_response(estado)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.send_header("Content-Length", str(len(cuerpo)))
            self.end_headers()
            self.wfile.write(cuerpo)

        def _estatico(self, ruta: Path, clave: str = ""):
            if not ruta.is_file():
                return self._texto("No encontrado")
            tipo = mimetypes.guess_type(ruta.name)[0] or "application/octet-stream"
            if tipo.startswith("text/"):
                tipo += "; charset=utf-8"
            datos = ruta.read_bytes()
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", tipo)
            self.send_header("Content-Length", str(len(datos)))
            if clave:
                self.send_header(
                    "Set-Cookie", f"conexion_k={clave}; Path=/; SameSite=Lax"
                )
            self.end_headers()
            self.wfile.write(datos)

        def _servir_nota(self, id_nota: int, descargar: bool):
            fila = almacen.obtener(id_nota)
            if fila is None:
                return self._texto("Nota no encontrada")
            ruta = (cfg.raiz / fila["ruta"]).resolve()
            if not ruta.is_file() or cfg.raiz.resolve() not in ruta.parents:
                return self._texto("Archivo no disponible")

            tipo = mimetypes.guess_type(ruta.name)[0] or "application/octet-stream"
            total = ruta.stat().st_size
            rango = self.headers.get("Range", "")
            inicio, fin, parcial = 0, total - 1, False
            if rango.startswith("bytes="):
                try:
                    a, _, b = rango[6:].partition("-")
                    inicio = int(a) if a else 0
                    fin = min(int(b), total - 1) if b else total - 1
                    parcial = inicio <= fin
                except ValueError:
                    parcial = False

            longitud = (fin - inicio + 1) if parcial else total
            self.send_response(
                HTTPStatus.PARTIAL_CONTENT if parcial else HTTPStatus.OK
            )
            self.send_header("Content-Type", tipo)
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(longitud))
            if parcial:
                self.send_header("Content-Range", f"bytes {inicio}-{fin}/{total}")
            disposicion = "attachment" if descargar else "inline"
            nombre = ruta.name.replace('"', "")
            self.send_header(
                "Content-Disposition", disposicion + '; filename="' + nombre + '"'
            )
            self.end_headers()
            with ruta.open("rb") as f:
                f.seek(inicio)
                restante = longitud
                while restante > 0:
                    bloque = f.read(min(1 << 20, restante))
                    if not bloque:
                        break
                    self.wfile.write(bloque)
                    restante -= len(bloque)

        # --- rutas --------------------------------------------------------
        def do_GET(self):  # noqa: N802
            url = urlparse(self.path)
            consulta = parse_qs(url.query)
            ruta = unquote(url.path)

            if not self._autorizado(consulta):
                return self._texto("Falta la clave (?k=...)", HTTPStatus.UNAUTHORIZED)

            if ruta == "/":
                return self._estatico(WEB / "visor.html", cfg.clave)
            if ruta == "/visor.css":
                return self._estatico(WEB / "visor.css")

            if ruta == "/api/estado":
                filas = almacen.todas()
                return self._json(
                    {
                        "total": len(filas),
                        "materias": [
                            {"nombre": n, "n": c} for n, c in almacen.materias()
                        ],
                        "pendientes_ocr": sum(
                            1 for f in filas if f["ocr_estado"] == "pendiente"
                        ),
                    }
                )

            if ruta == "/api/materias":
                # Lo consume la app de la tableta para pintar sus botones.
                configuradas = sorted(set(cfg.materias.values()))
                usadas = [n for n, _ in almacen.materias() if n != "Sin clasificar"]
                orden = configuradas + [m for m in usadas if m not in configuradas]
                cortos = {v: k for k, v in reversed(list(cfg.materias.items()))}
                return self._json(
                    [{"nombre": m, "corto": cortos.get(m, m)} for m in orden]
                )

            if ruta == "/api/portapapeles":
                return self._portapapeles(consulta)

            if ruta == "/api/buscar":
                filas = almacen.buscar(
                    consulta.get("q", [""])[0],
                    consulta.get("materia", [""])[0],
                    limite=200,
                )
                return self._json([_fila_a_dict(f) for f in filas])

            if ruta == "/api/notas/sync":
                salida = []
                for f in almacen.notas_sincronizables():
                    ruta_xopp_rel = f["ruta_xopp"] or (
                        f["ruta"] if f["tipo"] == "xopp" else ""
                    )
                    huella_xopp = ""
                    mtime_xopp = 0
                    if ruta_xopp_rel:
                        p_xopp = (cfg.raiz / ruta_xopp_rel).resolve()
                        if p_xopp.is_file() and cfg.raiz.resolve() in p_xopp.parents:
                            try:
                                huella_xopp = _sha256_archivo(p_xopp)
                                mtime_xopp = int(p_xopp.stat().st_mtime * 1000)
                            except OSError:
                                pass
                    salida.append(
                        {
                            "doc_id": f["doc_id"],
                            "ruta": f["ruta"],
                            "ruta_xopp": ruta_xopp_rel,
                            "huella_xopp": huella_xopp,
                            "mtime_xopp": mtime_xopp,
                            "modificado_en": f["modificado_en"] or f["actualizado"],
                            "titulo": f["titulo"],
                            "materia": f["materia"],
                        }
                    )
                return self._json(salida)

            if ruta.startswith("/archivo/"):
                try:
                    id_nota = int(ruta.rsplit("/", 1)[1])
                except ValueError:
                    return self._texto("Id invalido", HTTPStatus.BAD_REQUEST)
                return self._servir_nota(id_nota, "descargar" in consulta)

            return self._texto("No encontrado")

        # --- portapapeles -------------------------------------------------
        def _portapapeles(self, consulta: dict):
            """Lo último copiado en esta PC.

            Con `?desde=N` y `?espera=25` la petición se queda aparcada hasta
            que haya algo más nuevo que N, y contesta en el instante en que se
            copia. Así la tableta se entera al momento sin preguntar cada
            segundo, que es lo que se come la batería."""
            if papel is None:
                return self._texto("El portapapeles está desactivado")

            def entero(nombre: str, por_defecto: float) -> float:
                try:
                    return float(consulta.get(nombre, [""])[0])
                except ValueError:
                    return por_defecto

            desde = int(entero("desde", 0))
            espera = max(0.0, min(entero("espera", 0), ESPERA_LARGA))

            n, texto, origen = papel.actual()
            if n <= desde:
                if espera <= 0:
                    return self._sin_novedad()
                nuevo = papel.esperar(desde, espera)
                if nuevo is None:
                    return self._sin_novedad()
                n, texto, origen = nuevo
            return self._json(
                {"n": n, "texto": texto, "origen": origen, "pausado": papel.pausado}
            )

        def _recibir_portapapeles(self):
            """Texto que llega de la tableta: queda listo para pegar aquí."""
            if papel is None:
                return self._texto("El portapapeles está desactivado")
            try:
                largo = int(self.headers.get("Content-Length", 0))
            except ValueError:
                largo = 0
            if largo > papel.limite:
                return self._texto(
                    "Demasiado texto", HTTPStatus.REQUEST_ENTITY_TOO_LARGE)
            crudo = self.rfile.read(largo) if largo > 0 else b""
            texto = crudo.decode("utf-8", "replace")
            if not texto.strip():
                return self._texto("Nada que copiar", HTTPStatus.BAD_REQUEST)
            if papel.pausado:
                return self._json({"ok": False, "pausado": True})
            nuevo = papel.recibir(texto)
            return self._json({"ok": True, "nuevo": nuevo, "n": papel.actual()[0]})

        def _subir(self):
            """Recibe un archivo crudo de la tableta y lo deja en la bandeja.

            El nombre y la materia viajan en cabeceras porcentuales en vez de en
            un multipart. Si vienen `X-Doc-Id`, `X-Rol` y `X-Modificado`, escribe
            un micro-manifiesto `<archivo>.conexion.json` antes de renombrar `.part`
            para que `ingesta.py` actualice el cuaderno en sitio sin duplicados."""
            nombre = _nombre_seguro(unquote(self.headers.get("X-Nombre", "")))
            materia = _nombre_seguro(unquote(self.headers.get("X-Materia", "")))
            doc_id = _nombre_seguro(unquote(self.headers.get("X-Doc-Id", "")))
            rol = _nombre_seguro(unquote(self.headers.get("X-Rol", ""))).lower()
            modificado = unquote(self.headers.get("X-Modificado", "")).strip()
            try:
                largo = int(self.headers.get("Content-Length", 0))
            except ValueError:
                largo = 0
            if not nombre or largo <= 0:
                return self._texto("Falta nombre o cuerpo", HTTPStatus.BAD_REQUEST)
            if largo > LIMITE_SUBIDA:
                return self._texto("Archivo demasiado grande", HTTPStatus.REQUEST_ENTITY_TOO_LARGE)

            carpeta = cfg.entrada / materia if materia else cfg.entrada
            carpeta.mkdir(parents=True, exist_ok=True)
            final = carpeta / nombre
            if not doc_id:
                n = 2
                while final.exists():
                    final = carpeta / f"{Path(nombre).stem}-{n}{Path(nombre).suffix}"
                    n += 1

            # Se escribe con extension temporal para que el vigilante no lo
            # recoja a medias, y se renombra al terminar.
            parcial = final.with_suffix(final.suffix + ".part")
            restante = largo
            with parcial.open("wb") as f:
                while restante > 0:
                    bloque = self.rfile.read(min(1 << 20, restante))
                    if not bloque:
                        break
                    f.write(bloque)
                    restante -= len(bloque)
            if restante > 0:
                parcial.unlink(missing_ok=True)
                return self._texto("Subida incompleta", HTTPStatus.BAD_REQUEST)

            if doc_id:
                manifiesto = carpeta / f"{final.name}{SUFIJO_MANIFIESTO}"
                manifiesto_part = carpeta / f"{final.name}{SUFIJO_MANIFIESTO}.part"
                meta = {
                    "doc_id": doc_id,
                    "rol": rol,
                    "titulo": _quitar_extensiones_cuaderno(nombre),
                    "materia": materia,
                    "modificado": modificado or datetime.now(timezone.utc).isoformat(timespec="seconds"),
                    "archivo": final.name,
                }
                manifiesto_part.write_text(
                    json.dumps(meta, ensure_ascii=False), encoding="utf-8"
                )
                manifiesto_part.replace(manifiesto)

            parcial.replace(final)
            return self._json(
                {
                    "ok": True,
                    "archivo": final.name,
                    "materia": materia,
                    "doc_id": doc_id,
                    "rol": rol,
                }
            )

        def do_POST(self):  # noqa: N802
            url = urlparse(self.path)
            if not self._autorizado(parse_qs(url.query)):
                return self._texto("Falta la clave", HTTPStatus.UNAUTHORIZED)
            if url.path == "/api/subir":
                return self._subir()
            if url.path == "/api/portapapeles":
                return self._recibir_portapapeles()
            if not url.path.startswith("/api/nota/"):
                return self._texto("No encontrado")
            try:
                id_nota = int(url.path.rsplit("/", 1)[1])
                largo = int(self.headers.get("Content-Length", 0))
                datos = json.loads(self.rfile.read(largo) or b"{}")
            except (ValueError, json.JSONDecodeError):
                return self._texto("Peticion invalida", HTTPStatus.BAD_REQUEST)

            permitidos = {"titulo", "materia", "etiquetas", "fecha"}
            campos = {k: str(v) for k, v in datos.items() if k in permitidos}
            if almacen.obtener(id_nota) is None:
                return self._texto("Nota no encontrada")
            almacen.actualizar(id_nota, **campos)
            return self._json({"ok": True, **campos})

    return Manejador


def crear_servidor(cfg: Config, almacen: Almacen,
                   papel: Portapapeles | None = None) -> ServidorExclusivo | None:
    """Devuelve el servidor listo para atender, o None si el puerto esta pillado.

    La app de escritorio lo necesita sin bloquear: lo arranca en un hilo."""
    try:
        return ServidorExclusivo(
            ("0.0.0.0", cfg.puerto), crear_manejador(cfg, almacen, papel))
    except OSError:
        return None


def arrancar_portapapeles(cfg: Config) -> Portapapeles | None:
    """El vigilante del portapapeles, si está activado en la configuración."""
    if not cfg.portapapeles:
        return None
    papel = Portapapeles(
        limite=cfg.portapapeles_limite_kb * 1024,
        intervalo=cfg.portapapeles_intervalo,
    )
    papel.arrancar()
    return papel


def servir(cfg: Config, almacen: Almacen, abrir: bool = True,
           papel: Portapapeles | None = None) -> None:
    servidor = crear_servidor(cfg, almacen, papel)
    if servidor is None:
        print(f"\n  El puerto {cfg.puerto} ya esta ocupado.")
        print("  Seguramente 'conexion' ya se esta ejecutando en otra ventana:")
        print(f"  abre http://localhost:{cfg.puerto}/ y listo.")
        print("  Si no, cambia 'puerto' en conexion.toml.\n")
        return
    sufijo = f"?k={cfg.clave}" if cfg.clave else ""
    print("\n  Visor de apuntes en marcha (Ctrl+C para parar)\n")
    print(f"    En esta PC        http://localhost:{cfg.puerto}/{sufijo}")
    print(f"    Movil / tableta   http://{ip_local()}:{cfg.puerto}/{sufijo}")
    print("\n  (los dos aparatos deben estar en la misma red WiFi)\n")
    if papel is not None:
        print("  Portapapeles compartido: lo que copies aquí lo pegas allí.")
        if cfg.clave:
            print(f"  Clave para la tableta: {cfg.clave}\n")
    if abrir:
        # El servidor se queda quieto esperando: sin esto parece que no arranco.
        threading.Timer(
            0.6, webbrowser.open, [f"http://localhost:{cfg.puerto}/{sufijo}"]
        ).start()
    try:
        servidor.serve_forever()
    except KeyboardInterrupt:
        print("\n  Visor detenido.")
    finally:
        if papel is not None:
            papel.detener()
        servidor.server_close()
