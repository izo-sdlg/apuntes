"""Acceso a la API de Google Drive con la librería estándar.

Se usa para una sola cosa: subir un apunte, pedirle a Google que lo convierta a
Documento (que es cuando aplica su OCR), quedarnos el texto y borrar la copia.

El permiso pedido es `drive.file`, el más estrecho que existe: la aplicación
solo ve los archivos que ella misma ha creado. Tus 4 TB quedan fuera de su
alcance, incluso con el token en la mano.
"""

from __future__ import annotations

import json
import mimetypes
import secrets
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

AUTORIZACION = "https://accounts.google.com/o/oauth2/v2/auth"
TOKEN = "https://oauth2.googleapis.com/token"
SUBIDA = "https://www.googleapis.com/upload/drive/v3/files"
ARCHIVOS = "https://www.googleapis.com/drive/v3/files"
ALCANCE = "https://www.googleapis.com/auth/drive.file"
DOCUMENTO = "application/vnd.google-apps.document"

# Límites del OCR de Drive, documentados por Google.
LIMITE_OCR = 2 * 1024 * 1024


class ErrorGoogle(Exception):
    pass


# --------------------------------------------------------------- credenciales
class Credenciales:
    """Guarda el cliente OAuth que descarga el usuario y el token resultante."""

    def __init__(self, carpeta: Path):
        self.carpeta = carpeta
        self.carpeta.mkdir(parents=True, exist_ok=True)
        self.archivo_cliente = carpeta / "cliente.json"
        self.archivo_token = carpeta / "token.json"

    def hay_cliente(self) -> bool:
        return self.archivo_cliente.is_file()

    def autorizado(self) -> bool:
        return self.archivo_token.is_file()

    def cliente(self) -> tuple[str, str]:
        if not self.hay_cliente():
            raise ErrorGoogle(
                f"Falta {self.archivo_cliente}.\n"
                "Descarga el cliente OAuth de Google Cloud y guárdalo ahí."
            )
        datos = json.loads(self.archivo_cliente.read_text(encoding="utf-8"))
        # Google envuelve el cliente en "installed" o en "web" segun el tipo.
        raiz = datos.get("installed") or datos.get("web") or datos
        try:
            return raiz["client_id"], raiz["client_secret"]
        except KeyError as e:
            raise ErrorGoogle(
                "El archivo cliente.json no tiene la forma esperada: crea un "
                "cliente de tipo 'Aplicación de escritorio'."
            ) from e

    def _guardar(self, datos: dict) -> None:
        self.archivo_token.write_text(
            json.dumps(datos, indent=2), encoding="utf-8"
        )

    def token(self) -> str:
        """Devuelve un token válido, renovándolo si hace falta."""
        if not self.autorizado():
            raise ErrorGoogle(
                "Todavía no has autorizado el acceso.\n"
                "Ejecuta:  conexion google"
            )
        datos = json.loads(self.archivo_token.read_text(encoding="utf-8"))
        if datos.get("expira_en", 0) > time.time() + 60:
            return datos["access_token"]

        id_cliente, secreto = self.cliente()
        respuesta = _post_formulario(
            TOKEN,
            {
                "client_id": id_cliente,
                "client_secret": secreto,
                "refresh_token": datos["refresh_token"],
                "grant_type": "refresh_token",
            },
        )
        datos["access_token"] = respuesta["access_token"]
        datos["expira_en"] = time.time() + respuesta.get("expires_in", 3600)
        self._guardar(datos)
        return datos["access_token"]


def _post_formulario(url: str, campos: dict) -> dict:
    cuerpo = urllib.parse.urlencode(campos).encode()
    peticion = urllib.request.Request(
        url, data=cuerpo,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
    )
    try:
        with urllib.request.urlopen(peticion, timeout=30) as r:
            return json.loads(r.read())
    except urllib.error.HTTPError as e:
        raise ErrorGoogle(_mensaje_de_error(e)) from e


def _mensaje_de_error(e: urllib.error.HTTPError) -> str:
    try:
        cuerpo = json.loads(e.read())
    except Exception:  # noqa: BLE001 — el cuerpo puede no ser JSON
        return f"Google respondió {e.code}"
    detalle = (
        cuerpo.get("error_description")
        or cuerpo.get("error", {}).get("message")
        or cuerpo.get("error")
    )
    return f"Google respondió {e.code}: {detalle}"


# ------------------------------------------------------------------ autorizar
class _Receptor(BaseHTTPRequestHandler):
    """Recoge el ?code= que Google devuelve al navegador."""

    codigo: str | None = None
    estado_esperado: str = ""

    def do_GET(self):  # noqa: N802
        consulta = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
        bien = (
            "code" in consulta
            and consulta.get("state", [""])[0] == _Receptor.estado_esperado
        )
        if bien:
            _Receptor.codigo = consulta["code"][0]
        cuerpo = (
            "<h2>Listo</h2><p>Ya puedes cerrar esta pestaña y volver a Apuntes.</p>"
            if bien else
            "<h2>No se pudo autorizar</h2><p>Vuelve a intentarlo desde Apuntes.</p>"
        ).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(cuerpo)))
        self.end_headers()
        self.wfile.write(cuerpo)

    def log_message(self, *_args):
        pass


def autorizar(cred: Credenciales, espera: int = 300) -> str:
    """Abre el navegador para que el usuario dé permiso y guarda el token."""
    id_cliente, secreto = cred.cliente()

    _Receptor.codigo = None
    _Receptor.estado_esperado = secrets.token_urlsafe(16)
    servidor = HTTPServer(("127.0.0.1", 0), _Receptor)
    redireccion = f"http://127.0.0.1:{servidor.server_port}/"

    url = AUTORIZACION + "?" + urllib.parse.urlencode({
        "client_id": id_cliente,
        "redirect_uri": redireccion,
        "response_type": "code",
        "scope": ALCANCE,
        "access_type": "offline",
        "prompt": "consent",
        "state": _Receptor.estado_esperado,
    })

    print("\n  Abriendo el navegador para que autorices el acceso.")
    print("  Si no se abre solo, entra en:\n")
    print(f"    {url}\n")
    webbrowser.open(url)

    servidor.timeout = espera
    servidor.handle_request()
    servidor.server_close()

    if not _Receptor.codigo:
        raise ErrorGoogle("No llegó la autorización (¿cerraste la pestaña?)")

    respuesta = _post_formulario(TOKEN, {
        "client_id": id_cliente,
        "client_secret": secreto,
        "code": _Receptor.codigo,
        "redirect_uri": redireccion,
        "grant_type": "authorization_code",
    })
    if "refresh_token" not in respuesta:
        raise ErrorGoogle(
            "Google no devolvió un permiso duradero. Revoca el acceso en "
            "myaccount.google.com/permissions y vuelve a intentarlo."
        )
    cred._guardar({
        "access_token": respuesta["access_token"],
        "refresh_token": respuesta["refresh_token"],
        "expira_en": time.time() + respuesta.get("expires_in", 3600),
    })
    return "Autorizado. El token queda en " + str(cred.archivo_token)


# ------------------------------------------------------------------- la API
class Api:
    def __init__(self, cred: Credenciales):
        self.cred = cred

    def _peticion(self, metodo: str, url: str, cuerpo=None,
                  tipo: str | None = None, tiempo: int = 120) -> bytes:
        cabeceras = {"Authorization": f"Bearer {self.cred.token()}"}
        if tipo:
            cabeceras["Content-Type"] = tipo
        peticion = urllib.request.Request(
            url, data=cuerpo, headers=cabeceras, method=metodo)
        try:
            with urllib.request.urlopen(peticion, timeout=tiempo) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            raise ErrorGoogle(_mensaje_de_error(e)) from e

    def subir_convertido(self, ruta: Path, idioma: str) -> str:
        """Sube el archivo pidiendo conversión a Documento: ahí es donde Google
        aplica su OCR. Devuelve el id del documento creado."""
        tipo = mimetypes.guess_type(ruta.name)[0] or "application/octet-stream"
        metadatos = json.dumps({
            "name": ruta.stem,
            "mimeType": DOCUMENTO,
        }).encode("utf-8")

        frontera = "conexion-" + secrets.token_hex(12)
        partes = b"".join([
            f"--{frontera}\r\n".encode(),
            b"Content-Type: application/json; charset=UTF-8\r\n\r\n",
            metadatos, b"\r\n",
            f"--{frontera}\r\n".encode(),
            f"Content-Type: {tipo}\r\n\r\n".encode(),
            ruta.read_bytes(), b"\r\n",
            f"--{frontera}--\r\n".encode(),
        ])

        url = SUBIDA + "?" + urllib.parse.urlencode({
            "uploadType": "multipart",
            "ocrLanguage": idioma,
            "fields": "id",
        })
        respuesta = self._peticion(
            "POST", url, partes,
            tipo=f"multipart/related; boundary={frontera}", tiempo=300)
        return json.loads(respuesta)["id"]

    def exportar_texto(self, id_documento: str) -> str:
        url = f"{ARCHIVOS}/{id_documento}/export?" + urllib.parse.urlencode(
            {"mimeType": "text/plain"})
        return self._peticion("GET", url).decode("utf-8", errors="replace")

    def borrar(self, id_documento: str) -> None:
        self._peticion("DELETE", f"{ARCHIVOS}/{id_documento}")

    def limpiar_restos(self) -> int:
        """Borra documentos temporales que quedaran de una ejecución cortada.

        Con el permiso `drive.file` esta consulta solo puede ver lo que creó
        esta aplicación, así que no hay forma de tocar nada tuyo por error."""
        url = ARCHIVOS + "?" + urllib.parse.urlencode(
            {"fields": "files(id,name)", "pageSize": "100"})
        try:
            archivos = json.loads(self._peticion("GET", url)).get("files", [])
        except ErrorGoogle:
            return 0
        borrados = 0
        for archivo in archivos:
            try:
                self.borrar(archivo["id"])
                borrados += 1
            except ErrorGoogle:
                pass
        return borrados

    def leer(self, ruta: Path, idioma: str = "es") -> str:
        """Sube, extrae el texto y borra la copia pase lo que pase."""
        if ruta.stat().st_size > LIMITE_OCR:
            raise ErrorGoogle(
                f"pesa {ruta.stat().st_size / 1048576:.1f} MB y el OCR de Drive "
                f"solo acepta hasta {LIMITE_OCR // 1048576} MB")
        id_documento = self.subir_convertido(ruta, idioma)
        try:
            return self.exportar_texto(id_documento).strip()
        finally:
            try:
                self.borrar(id_documento)
            except ErrorGoogle:
                pass  # limpiar_restos lo recogera en la proxima tanda
