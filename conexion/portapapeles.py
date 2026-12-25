"""Portapapeles compartido entre esta PC y la tableta.

Windows lleva la cuenta de cada cambio del portapapeles con un contador,
GetClipboardSequenceNumber, que se puede consultar sin abrirlo y sin
quitárselo a nadie. El vigilante mira ese número varias veces por segundo, que
no cuesta nada, y solo cuando sube abre el portapapeles de verdad para leer el
texto.

Nada de esto toca el disco: lo copiado vive en memoria y se va al cerrar la
aplicación. Por un portapapeles pasan contraseñas.
"""

from __future__ import annotations

import ctypes
import os
import threading
import time

ES_WINDOWS = os.name == "nt"

CF_UNICODETEXT = 13
GMEM_MOVEABLE = 0x0002

LIMITE_POR_DEFECTO = 100 * 1024   # 100 KB de texto es muchísimo texto
ESPERA_LARGA = 25.0               # cuánto aguanta aparcada una petición

if ES_WINDOWS:
    _user32 = ctypes.windll.user32
    _kernel32 = ctypes.windll.kernel32

    # En 64 bits los HANDLE son punteros. Si no se declara el restype, ctypes
    # supone un int de 32 bits y trunca la mitad alta: falla de vez en cuando y
    # de forma imposible de leer. Es el error clásico con esta API.
    _user32.OpenClipboard.argtypes = [ctypes.c_void_p]
    _user32.GetClipboardData.restype = ctypes.c_void_p
    _user32.GetClipboardData.argtypes = [ctypes.c_uint]
    _user32.SetClipboardData.restype = ctypes.c_void_p
    _user32.SetClipboardData.argtypes = [ctypes.c_uint, ctypes.c_void_p]
    _user32.GetClipboardSequenceNumber.restype = ctypes.c_uint
    _kernel32.GlobalAlloc.restype = ctypes.c_void_p
    _kernel32.GlobalAlloc.argtypes = [ctypes.c_uint, ctypes.c_size_t]
    _kernel32.GlobalLock.restype = ctypes.c_void_p
    _kernel32.GlobalLock.argtypes = [ctypes.c_void_p]
    _kernel32.GlobalUnlock.argtypes = [ctypes.c_void_p]
    _kernel32.GlobalFree.restype = ctypes.c_void_p
    _kernel32.GlobalFree.argtypes = [ctypes.c_void_p]


def secuencia() -> int:
    """Cuántas veces ha cambiado el portapapeles desde que arrancó Windows."""
    if not ES_WINDOWS:
        return 0
    return int(_user32.GetClipboardSequenceNumber())


def _abrir() -> bool:
    """OpenClipboard falla si otra aplicación lo tiene cogido en ese instante,
    cosa que pasa a menudo con Office y con los navegadores. Se reintenta un
    momento: mejor perder una copia que soltar una excepción."""
    for _ in range(12):
        if _user32.OpenClipboard(None):
            return True
        time.sleep(0.02)
    return False


def leer_texto() -> str | None:
    """El texto del portapapeles, o None si ahí no hay texto (una imagen, unos
    archivos) o si no se pudo abrir."""
    if not ES_WINDOWS or not _abrir():
        return None
    try:
        mango = _user32.GetClipboardData(CF_UNICODETEXT)
        if not mango:
            return None
        puntero = _kernel32.GlobalLock(mango)
        if not puntero:
            return None
        try:
            return ctypes.wstring_at(puntero)
        finally:
            _kernel32.GlobalUnlock(mango)
    except (OSError, ValueError):
        return None
    finally:
        _user32.CloseClipboard()


def escribir_texto(texto: str) -> bool:
    """Deja el texto en el portapapeles de esta PC, listo para pegar."""
    if not ES_WINDOWS or not _abrir():
        return False
    mango = None
    try:
        datos = texto.encode("utf-16-le") + b"\x00\x00"
        mango = _kernel32.GlobalAlloc(GMEM_MOVEABLE, len(datos))
        if not mango:
            return False
        puntero = _kernel32.GlobalLock(mango)
        if not puntero:
            return False
        ctypes.memmove(puntero, datos, len(datos))
        _kernel32.GlobalUnlock(mango)
        _user32.EmptyClipboard()
        if not _user32.SetClipboardData(CF_UNICODETEXT, mango):
            return False
        # Aceptado: a partir de aquí la memoria es de Windows y no se libera.
        mango = None
        return True
    except (OSError, ValueError):
        return False
    finally:
        if mango:
            _kernel32.GlobalFree(mango)
        _user32.CloseClipboard()


class Portapapeles:
    """Lo último copiado, venga del lado que venga, con un número de versión
    para que la tableta sepa de un vistazo si ya lo tiene."""

    def __init__(self, limite: int = LIMITE_POR_DEFECTO, intervalo: float = 0.7):
        self.limite = limite
        self.intervalo = intervalo
        self.pausado = False
        self.n = 0
        self.texto = ""
        self.origen = ""
        self._cond = threading.Condition()
        self._parar = threading.Event()
        self._hilo: threading.Thread | None = None
        # Lo último que escribimos nosotros. Sin esto, dejar en la PC lo que
        # llegó de la tableta cuenta como copia nueva y se le devuelve: los dos
        # aparatos se lo pasan en bucle para siempre.
        self._eco_secuencia = secuencia()
        self._eco_texto: str | None = None

    # --- consulta ---------------------------------------------------------

    def actual(self) -> tuple[int, str, str]:
        with self._cond:
            return self.n, self.texto, self.origen

    def esperar(self, desde: int, espera: float = ESPERA_LARGA):
        """Devuelve (n, texto, origen) en cuanto haya algo más nuevo que
        `desde`, o None si se agota la espera. Con esto la tableta deja una
        petición aparcada y recibe lo copiado en el instante, en vez de
        preguntar cada segundo y gastar batería."""
        limite = time.monotonic() + espera
        with self._cond:
            while self.n <= desde and not self._parar.is_set():
                restante = limite - time.monotonic()
                if restante <= 0:
                    return None
                self._cond.wait(min(restante, 1.0))
            if self._parar.is_set():
                return None
            return self.n, self.texto, self.origen

    # --- entradas ---------------------------------------------------------

    def publicar(self, texto: str, origen: str) -> bool:
        """Anota un texto nuevo. False si es el mismo que ya había."""
        texto = texto.replace("\r\n", "\n")
        with self._cond:
            if texto == self.texto:
                return False
            self.n += 1
            self.texto = texto
            self.origen = origen
            self._cond.notify_all()
        return True

    def recibir(self, texto: str, origen: str = "tableta") -> bool:
        """Texto que llega de fuera: se anota y se deja en el portapapeles de
        esta PC para poder pegarlo enseguida."""
        if self.pausado:
            return False
        nuevo = self.publicar(texto, origen)
        if nuevo:
            # Dentro de Windows las líneas van con retorno de carro; en Android
            # no. Se guarda en el formato de Android y se traduce al escribir.
            if escribir_texto(self.texto.replace("\n", "\r\n")):
                self._eco_secuencia = secuencia()
                self._eco_texto = self.texto
        return nuevo

    # --- vigilancia -------------------------------------------------------

    def _vigilar(self) -> None:
        while not self._parar.wait(self.intervalo):
            if self.pausado:
                continue
            n = secuencia()
            if n == self._eco_secuencia:
                continue
            self._eco_secuencia = n
            texto = leer_texto()
            if not texto or not texto.strip():
                continue  # una imagen, unos archivos, o no se pudo abrir
            texto = texto.replace("\r\n", "\n")
            if texto == self._eco_texto:
                continue
            if len(texto.encode("utf-8")) > self.limite:
                continue  # un pegote enorme no se manda por la red
            self._eco_texto = texto
            self.publicar(texto, "pc")

    def arrancar(self) -> None:
        if not ES_WINDOWS or self._hilo is not None:
            return
        self._hilo = threading.Thread(
            target=self._vigilar, daemon=True, name="portapapeles")
        self._hilo.start()

    def detener(self) -> None:
        self._parar.set()
        with self._cond:
            self._cond.notify_all()

    def alternar_pausa(self) -> bool:
        """Para cuando vayas a copiar una contraseña. Devuelve si quedó activo."""
        self.pausado = not self.pausado
        return not self.pausado
