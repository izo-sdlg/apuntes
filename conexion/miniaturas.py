"""Vistas previas de los apuntes para la ventana de escritorio.

Tk 9 solo sabe leer PNG y GIF, y lo que llega de la tableta son JPEG y PDF. Como
este Python no tiene pip (ni PIL, ni poppler), la conversión se le encarga a
Windows, que sabe hacer las dos:

* las fotos, con `System.Drawing`;
* los PDF, con `Windows.Data.Pdf` — el mismo motor del visor del sistema —, del
  que se saca la primera página.

Las dos vías se llaman por PowerShell, una sola vez por apunte, y el PNG que sale
se guarda en caché. La caché vive junto a la base de datos y no dentro de Drive:
son archivos derivados, no tiene sentido sincronizarlos ni que lleguen a la
tableta.
"""

from __future__ import annotations

import base64
import gzip
import os
import subprocess
import threading
import xml.etree.ElementTree as ET
from pathlib import Path

# Lo que System.Drawing abre sin ayuda de nadie. HEIC se queda fuera a
# propósito: depende de un códec que no todas las máquinas tienen.
CONVERTIBLES = {".jpg", ".jpeg", ".png", ".bmp", ".gif", ".tif", ".tiff"}
DOCUMENTOS = {".pdf"}
CUADERNOS = {".xopp"}
# La vista previa se hace un pelo más pequeña que el hueco del panel de
# detalle, no exacta: si mide justo lo mismo, al panel no le queda margen.
ANCHO = 268
ALTO = 282
SIN_VENTANA = 0x08000000  # CREATE_NO_WINDOW: que no parpadee una consola

GUION_FOTO = """
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$o = [System.Drawing.Image]::FromFile('{origen}')
try {{
  $e = [Math]::Min([Math]::Min({ancho} / $o.Width, {alto} / $o.Height), 1)
  $w = [int][Math]::Max(1, $o.Width * $e)
  $h = [int][Math]::Max(1, $o.Height * $e)
  $b = New-Object System.Drawing.Bitmap $w, $h
  $g = [System.Drawing.Graphics]::FromImage($b)
  $g.InterpolationMode = 'HighQualityBicubic'
  $g.DrawImage($o, 0, 0, $w, $h)
  $b.Save('{destino}', [System.Drawing.Imaging.ImageFormat]::Png)
  $g.Dispose(); $b.Dispose()
}} finally {{ $o.Dispose() }}
"""

# La primera pagina del PDF, con el motor del visor de Windows. Las llamadas de
# WinRT son asincronas y PowerShell 5.1 no las espera solo: hay que pescar por
# reflexion las dos sobrecargas de AsTask (una para IAsyncOperation<T> y otra
# para IAsyncAction) y esperar la Task de .NET que devuelven.
GUION_PDF = """
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime | Out-Null
$ops = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {{
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' }})[0]
$acc = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {{
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncAction' }})[0]
function Esperar($tarea, $tipo) {{
  $t = $ops.MakeGenericMethod($tipo).Invoke($null, @($tarea))
  $t.Wait(-1) | Out-Null
  $t.Result
}}
[Windows.Storage.StorageFile, Windows.Storage, ContentType = WindowsRuntime] | Out-Null
[Windows.Storage.StorageFolder, Windows.Storage, ContentType = WindowsRuntime] | Out-Null
[Windows.Data.Pdf.PdfDocument, Windows.Data.Pdf, ContentType = WindowsRuntime] | Out-Null

$archivo = Esperar ([Windows.Storage.StorageFile]::GetFileFromPathAsync('{origen}')) ([Windows.Storage.StorageFile])
$pdf = Esperar ([Windows.Data.Pdf.PdfDocument]::LoadFromFileAsync($archivo)) ([Windows.Data.Pdf.PdfDocument])
if ($pdf.PageCount -lt 1) {{ throw 'el PDF no tiene paginas' }}
$pagina = $pdf.GetPage(0)
try {{
  $e = [Math]::Min({ancho} / $pagina.Size.Width, {alto} / $pagina.Size.Height)
  $fw = [int][Math]::Max(1, $pagina.Size.Width * $e)
  $fh = [int][Math]::Max(1, $pagina.Size.Height * $e)
  $carpeta = Esperar ([Windows.Storage.StorageFolder]::GetFolderFromPathAsync('{carpeta}')) ([Windows.Storage.StorageFolder])
  $salida = Esperar ($carpeta.CreateFileAsync('{nombre}', [Windows.Storage.CreationCollisionOption]::ReplaceExisting)) ([Windows.Storage.StorageFile])
  $flujo = Esperar ($salida.OpenAsync([Windows.Storage.FileAccessMode]::ReadWrite)) ([Windows.Storage.Streams.IRandomAccessStream])
  try {{
    $opciones = New-Object Windows.Data.Pdf.PdfPageRenderOptions
    $opciones.DestinationWidth = [uint32]($fw * {super})
    $opciones.DestinationHeight = [uint32]($fh * {super})
    $tarea = $acc.Invoke($null, @($pagina.RenderToStreamAsync($flujo, $opciones)))
    $tarea.Wait(-1) | Out-Null
  }} finally {{ $flujo.Dispose() }}
}} finally {{ $pagina.Dispose() }}

if ({super} -gt 1) {{
  # Segunda pasada: se ha renderizado al doble y ahora se reduce con filtro
  # bueno. Windows rasteriza directo al tamaño pedido y sin suavizar, y la
  # cuadricula de un cuaderno reducida asi sale como una malla gris que se
  # come la letra.
  Add-Type -AssemblyName System.Drawing
  $img = [System.Drawing.Image]::FromFile('{destino}')
  $copia = New-Object System.Drawing.Bitmap $img
  $img.Dispose()
  try {{
    $b = New-Object System.Drawing.Bitmap $fw, $fh
    $g = [System.Drawing.Graphics]::FromImage($b)
    $g.InterpolationMode = 'HighQualityBicubic'
    $g.PixelOffsetMode = 'HighQuality'
    $g.SmoothingMode = 'HighQuality'
    $g.DrawImage($copia, 0, 0, $fw, $fh)
    $b.Save('{destino}', [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $b.Dispose()
  }} finally {{ $copia.Dispose() }}
}}
"""


def se_puede(ruta: Path) -> bool:
    ext = ruta.suffix.lower()
    if ext in CUADERNOS:
        return True
    return os.name == "nt" and ext in (CONVERTIBLES | DOCUMENTOS)


def extraer_preview_xopp(origen: Path, salida: Path) -> bool:
    """Extrae el `<preview>` PNG Base64 de un `.xopp` usando solo stdlib Python
    (gzip + xml.etree.ElementTree), sin lanzar PowerShell."""
    try:
        crudo = origen.read_bytes()
        if crudo[:2] == b"\x1f\x8b":
            xml_bytes = gzip.decompress(crudo)
        else:
            xml_bytes = crudo
        raiz = ET.fromstring(xml_bytes)
        nodo = raiz.find("preview")
        if nodo is None or not (nodo.text or "").strip():
            return False
        png = base64.b64decode("".join(nodo.text.split()))
        if not png.startswith(b"\x89PNG"):
            return False
        salida.parent.mkdir(parents=True, exist_ok=True)
        tmp = salida.with_suffix(".png.tmp")
        tmp.write_bytes(png)
        tmp.replace(salida)
        return True
    except Exception:  # noqa: BLE001 — .xopp corrupto o sin preview
        return False


def carpeta(cfg) -> Path:
    return cfg.base_datos.parent / ".miniaturas"


def destino(cfg, fila, ancho: int = ANCHO, alto: int = ALTO) -> Path:
    """Una imagen por huella y tamaño: si el archivo cambia, cambia el nombre y
    la vieja deja de usarse sola."""
    return carpeta(cfg) / f"{fila['huella'][:20]}_{ancho}x{alto}.png"


def _entrecomillar(texto) -> str:
    """En PowerShell, dentro de comillas simples, una comilla se escapa
    doblándola. Sin esto, una carpeta llamada «Cálculo d'Alembert» rompería el
    guion (y sería una inyección de comandos de manual)."""
    return str(texto).replace("'", "''")


def generar(origen: Path, salida: Path, ancho: int = ANCHO,
            alto: int = ALTO) -> bool:
    salida.parent.mkdir(parents=True, exist_ok=True)
    ext = origen.suffix.lower()
    if ext in CUADERNOS:
        if extraer_preview_xopp(origen, salida):
            return True
        pdf_hermano = origen.with_suffix(".pdf")
        if pdf_hermano.is_file() and os.name == "nt":
            origen = pdf_hermano
            ext = ".pdf"
        else:
            return False

    if ext in DOCUMENTOS:
        # Al doble solo cuando la salida es pequeña: en la vista grande no hace
        # falta y renderizar 2000 px de ancho es lento de más.
        guion = GUION_PDF.format(
            origen=_entrecomillar(origen), carpeta=_entrecomillar(salida.parent),
            nombre=_entrecomillar(salida.name), destino=_entrecomillar(salida),
            ancho=ancho, alto=alto, super=2 if ancho <= 400 else 1)
    else:
        guion = GUION_FOTO.format(
            origen=_entrecomillar(origen), destino=_entrecomillar(salida),
            ancho=ancho, alto=alto)
    try:
        hecho = subprocess.run(
            ["powershell", "-NoProfile", "-NonInteractive", "-Command", guion],
            capture_output=True, timeout=40, creationflags=SIN_VENTANA)
    except (OSError, subprocess.SubprocessError):
        return False
    if hecho.returncode != 0 or not salida.exists():
        # El PDF a medias deja un archivo vacío que Tk no sabría leer.
        if salida.exists() and salida.stat().st_size == 0:
            salida.unlink(missing_ok=True)
        return False
    return salida.stat().st_size > 0


class Cache:
    """Guarda las miniaturas ya cargadas y encarga las que faltan a un hilo.

    Tk exige que las PhotoImage se creen en el hilo de la ventana y que alguien
    conserve la referencia, o el recolector las borra y el hueco sale en blanco;
    por eso el hilo solo escribe el PNG y avisa, y la imagen se crea al pintar.
    """

    def __init__(self, cfg, al_terminar=None):
        self.cfg = cfg
        self.al_terminar = al_terminar
        self._imagenes: dict[str, object] = {}
        self._encargadas: set[str] = set()
        self._candado = threading.Lock()

    def de(self, fila, ancho: int = ANCHO, alto: int = ALTO):
        """Devuelve la PhotoImage si ya está lista; si no, la encarga y
        devuelve None para que se pinte la insignia mientras tanto."""
        if fila["tipo"] not in ("imagen", "pdf", "xopp"):
            return None
        origen = self.cfg.raiz / fila["ruta"]
        if not se_puede(origen):
            return None

        clave = f"{fila['huella'][:20]}_{ancho}x{alto}"
        if clave in self._imagenes:
            return self._imagenes[clave]

        salida = destino(self.cfg, fila, ancho, alto)
        if not salida.exists() and origen.suffix.lower() in CUADERNOS and origen.is_file():
            # Extracción instantánea sin PowerShell para .xopp
            extraer_preview_xopp(origen, salida)
        if salida.exists():
            import tkinter as tk
            try:
                imagen = tk.PhotoImage(file=str(salida))
            except Exception:  # noqa: BLE001 — un PNG a medio escribir no cuenta
                salida.unlink(missing_ok=True)
                return None
            self._imagenes[clave] = imagen
            return imagen

        with self._candado:
            if clave in self._encargadas:
                return None
            self._encargadas.add(clave)
        ruta_xopp = None
        try:
            rel_xopp = fila["ruta_xopp"]
            if rel_xopp:
                ruta_xopp = self.cfg.raiz / rel_xopp
        except (IndexError, KeyError):
            pass
        threading.Thread(target=self._trabajar,
                         args=(origen, salida, clave, ancho, alto, ruta_xopp),
                         daemon=True).start()
        return None

    def _trabajar(self, origen: Path, salida: Path, clave: str,
                  ancho: int, alto: int, ruta_xopp: Path | None = None) -> None:
        bien = origen.exists() and generar(origen, salida, ancho, alto)
        if not bien and ruta_xopp is not None and ruta_xopp.is_file():
            bien = extraer_preview_xopp(ruta_xopp, salida)
        with self._candado:
            self._encargadas.discard(clave)
        if bien and self.al_terminar is not None:
            self.al_terminar()

    def olvidar(self) -> None:
        self._imagenes.clear()
