"""Aplicación de escritorio: una ventana, sin terminal y sin escribir URLs.

Un solo proceso hace las tres cosas: la ventana, el vigilante de la bandeja y
el servidor al que sube la app de la tableta.

La ventana imita el Inicio del explorador de Windows: mosaico de carpetas por
materia, recientes debajo, carril de carpetas a la izquierda y panel de detalle
a la derecha. Casi todo se dibuja sobre un Canvas porque los widgets de serie
de Tk no admiten tarjetas ni esquinas redondeadas; hasta el buscador y los
botones son rectángulos redondeados con un Entry metido dentro. Los iconos
salen de `iconos.py`, en SVG.
"""

from __future__ import annotations

import ctypes
import os
import subprocess
import threading
import time
import tkinter as tk
import tkinter.font as tkfont
from pathlib import Path
from tkinter import messagebox, simpledialog
from typing import Any

from . import iconos, miniaturas, ocr, tema
from .almacen import Almacen
from .config import Config, asegurar_clave, cargar, carpeta_recursos
from .ingesta import ingerir, reconciliar
from .servidor import arrancar_portapapeles, crear_servidor, ip_local

MESES = ["ene", "feb", "mar", "abr", "may", "jun",
         "jul", "ago", "sep", "oct", "nov", "dic"]

FILA = 46          # alto de una fila de la lista, con su hueco
TARJETA = 74       # alto de una tarjeta del mosaico, con su hueco
ANCHO_CARRIL = 220
ANCHO_DETALLE = 340
MARGEN = 16
RECIENTES = 8
ANCHO_BUSCADOR = 280
ALTO_CAMPO = 34
ALTO_BOTON = 30


def _fecha_legible(iso: str) -> str:
    try:
        a, m, d = iso.split("-")
        return f"{int(d)} {MESES[int(m) - 1]} {a}"
    except (ValueError, IndexError):
        return iso


def _mes_legible(iso: str) -> str:
    try:
        a, m = iso.split("-")
        return f"{MESES[int(m) - 1]} {a}"
    except (ValueError, IndexError):
        return iso


def _una_linea(texto: str, maximo: int = 46) -> str:
    """Lo copiado, aplastado a una linea para caber en la barra de estado."""
    limpio = " ".join(texto.split())
    return limpio if len(limpio) <= maximo else limpio[:maximo - 1] + "…"


def _campo(fila, nombre: str, por_defecto: Any = "") -> Any:
    """sqlite3.Row no tiene .get() y no todas las consultas traen las mismas
    columnas: buscar() añade «extracto» y todas() no."""
    try:
        valor = fila[nombre]
    except (IndexError, KeyError):
        return por_defecto
    return por_defecto if valor is None else valor


def _abrir_en_el_sistema(ruta: Path) -> None:
    if os.name == "nt":
        os.startfile(ruta)  # noqa: S606 — es la forma nativa en Windows
    else:
        subprocess.Popen(["xdg-open", str(ruta)])


# --------------------------------------------------------------- el árbol
def _nodo(nombre: str, clase: str, padre=None, ruta_fs: Path | None = None) -> dict:
    nuevo = {"nombre": nombre, "clase": clase, "hijos": [], "notas": [],
             "sueltos": [], "padre": padre, "ruta_fs": ruta_fs}
    if padre is not None:
        padre["hijos"].append(nuevo)
    return nuevo


def _ruta_nodo(nodo) -> tuple[str, ...]:
    partes, actual = [], nodo
    while actual is not None:
        partes.insert(0, actual["nombre"])
        actual = actual["padre"]
    return tuple(partes)


def _por_ruta(raiz, ruta: tuple[str, ...]):
    """Reencuentra un nodo tras reconstruir el árbol; si ya no existe (se movió
    el último apunte de una materia), se sube al padre que siga vivo."""
    nodo = raiz
    for nombre in ruta[1:]:
        siguiente = next((h for h in nodo["hijos"] if h["nombre"] == nombre), None)
        if siguiente is None:
            return nodo
        nodo = siguiente
    return nodo


def _contar(nodo) -> int:
    return (len(nodo["notas"]) + len(nodo["sueltos"])
            + sum(_contar(h) for h in nodo["hijos"]))


def _notas_bajo(nodo) -> list:
    salida = list(nodo["notas"])
    for h in nodo["hijos"]:
        salida.extend(_notas_bajo(h))
    return salida


def _ultima_fecha(nodo) -> str:
    fechas = [n["fecha"] for n in _notas_bajo(nodo)]
    return max(fechas) if fechas else ""


class Aplicacion(tk.Tk):
    def __init__(self, cfg: Config, almacen: Almacen):
        super().__init__()
        self.cfg = cfg
        self.almacen = almacen
        self.c = tema.paleta()
        self.colores: dict[str, str] = {}
        self.raiz_arbol = _nodo("Inicio", "inicio")
        self.actual = self.raiz_arbol
        self.abiertas: set[tuple[str, ...]] = {("Inicio",), ("Inicio", "Clases")}
        self.sel_nota: int | None = None
        self.sel_carpeta: tuple[str, ...] | None = None
        self.busqueda = ""
        self.historial: list[tuple[str, ...]] = []
        self.hay_novedades = threading.Event()
        self.servidor = None
        self.papel = None
        self._n_papel = -1
        self._pendiente = None
        self._pintando = False
        self._entrada_etiquetas = None
        self.cache = miniaturas.Cache(cfg, al_terminar=self.hay_novedades.set)
        self.iconos = iconos.Iconos()
        self._n_boton = 0
        self.fuente_boton = tkfont.Font(family="Segoe UI", size=9)

        self.title("Apuntes")
        icono = carpeta_recursos() / "web" / "apuntes.ico"
        if icono.exists():
            try:
                self.iconbitmap(default=str(icono))
            except tk.TclError:
                pass  # sin icono se vive igual
        self.geometry("1220x760")
        self.minsize(880, 560)
        self.configure(bg=self.c["fondo"])

        self._construir()
        self._atajos()
        self._arrancar_servicios()
        self.protocol("WM_DELETE_WINDOW", self._cerrar)
        self.after(60, self._barra_de_titulo_oscura)
        self.after(120, self._refrescar)
        self.after(160, self._elegir_ultima)
        self.after(1500, self._latido)

    def _barra_de_titulo_oscura(self) -> None:
        """Tk no toca la barra de titulo; sin esto queda blanca sobre una
        ventana oscura. Se pide por la API de composicion de Windows."""
        if os.name != "nt" or not tema.windows_en_oscuro():
            return
        try:
            hwnd = ctypes.windll.user32.GetParent(self.winfo_id())
            valor = ctypes.c_int(1)
            for atributo in (20, 19):  # 20 en Windows 10 1903+, 19 en anteriores
                if ctypes.windll.dwmapi.DwmSetWindowAttribute(
                    hwnd, atributo, ctypes.byref(valor), ctypes.sizeof(valor)
                ) == 0:
                    break
            # Repintado: sin esto el cambio no se ve hasta mover la ventana.
            self.withdraw()
            self.deiconify()
        except (AttributeError, OSError):
            pass  # en otra version de Windows simplemente se queda clara

    # ------------------------------------------------------------------ UI
    def _construir(self) -> None:
        c = self.c

        cabecera = tk.Frame(self, bg=c["fondo"])
        cabecera.pack(fill="x", padx=MARGEN, pady=(12, 0))
        marca = tk.Frame(cabecera, bg=c["fondo"])
        marca.pack(side="left")
        punto = tk.Canvas(marca, width=11, height=11, bg=c["fondo"],
                          highlightthickness=0)
        punto.create_oval(1, 1, 10, 10, fill=c["acento"], outline="")
        punto.pack(side="left", pady=(3, 0))
        tk.Label(marca, text="Mis apuntes", bg=c["fondo"], fg=c["texto"],
                 font=("Segoe UI Semibold", 13)).pack(side="left", padx=(8, 0))

        # El buscador va sobre un lienzo para poder redondearlo: un Entry de Tk
        # es siempre un rectángulo, así que se mete dentro y sin tocar las
        # esquinas, que las pinta el lienzo.
        caja = tk.Canvas(cabecera, width=ANCHO_BUSCADOR, height=ALTO_CAMPO,
                         bg=c["fondo"], highlightthickness=0)
        caja.pack(side="right")
        tema.rect_redondeado(caja, 1, 1, ANCHO_BUSCADOR - 1, ALTO_CAMPO - 1,
                             radio=ALTO_CAMPO // 3, fill=c["campo"],
                             outline=c["borde"])
        caja.create_oval(14, 11, 24, 21, outline=c["tenue"], width=1.6)
        caja.create_line(23, 20, 27, 24, fill=c["tenue"], width=1.6,
                         capstyle="round")

        self.var_busqueda = tk.StringVar()
        self.var_busqueda.trace_add("write", lambda *_: self._buscar_pronto())
        self.campo = tk.Entry(
            caja, textvariable=self.var_busqueda, bd=0, relief="flat",
            bg=c["campo"], fg=c["texto"], insertbackground=c["acento"],
            font=("Segoe UI", 11))
        caja.create_window(36, ALTO_CAMPO / 2, anchor="w", window=self.campo,
                           width=ANCHO_BUSCADOR - 48, height=ALTO_CAMPO - 12)
        pista = tk.Label(caja, text="Buscar en todo   Ctrl+F", bg=c["campo"],
                         fg=c["tenue"], font=("Segoe UI", 11), anchor="w")
        pista.bind("<Button-1>", lambda _e: self.campo.focus_set())
        # Va después del Entry para quedar por encima; se esconde al escribir.
        self.pista = caja.create_window(
            36, ALTO_CAMPO / 2, anchor="w", window=pista,
            width=ANCHO_BUSCADOR - 48, height=ALTO_CAMPO - 12)
        self.caja_busqueda = caja

        cuerpo = tk.Frame(self, bg=c["fondo"])
        cuerpo.pack(fill="both", expand=True, padx=MARGEN, pady=(12, 0))

        carril = tk.Frame(cuerpo, bg=c["fondo"], width=ANCHO_CARRIL)
        carril.pack(side="left", fill="y")
        carril.pack_propagate(False)
        self.arbol = tk.Canvas(carril, bg=c["fondo"], highlightthickness=0)
        self.arbol.pack(fill="both", expand=True)
        self.arbol.configure(yscrollcommand=lambda *_: self._fondo_carril())
        self.arbol.bind("<MouseWheel>", lambda e: self.arbol.yview_scroll(
            -e.delta // 120, "units"))

        panel = tk.Frame(cuerpo, bg=c["fondo"], width=ANCHO_DETALLE)
        panel.pack(side="right", fill="y", padx=(12, 0))
        panel.pack_propagate(False)
        self.detalle = tk.Canvas(panel, bg=c["fondo"], highlightthickness=0)
        self.detalle.pack(fill="both", expand=True)
        self.detalle.bind("<Configure>", lambda _e: self._pintar_detalle())

        centro = tk.Frame(cuerpo, bg=c["fondo"])
        centro.pack(side="left", fill="both", expand=True, padx=(12, 0))
        barra = tk.Frame(centro, bg=c["fondo"])
        barra.pack(fill="x")
        self._icono(barra, "←", self._atras).pack(side="left")
        self._icono(barra, "↑", self._subir).pack(side="left", padx=(2, 8))
        self.miga = tk.Frame(barra, bg=c["fondo"])
        self.miga.pack(side="left", fill="x", expand=True)

        self.lista = tk.Canvas(centro, bg=c["fondo"], highlightthickness=0)
        self.lista.pack(fill="both", expand=True, pady=(8, 0))
        self.lista.configure(yscrollcommand=self._hilo)
        self.lista.bind("<Configure>", lambda _e: self._pintar_lista())
        for w in (self, self.lista):
            w.bind("<MouseWheel>", lambda e: self.lista.yview_scroll(
                -e.delta // 120, "units"))

        self.menu = tk.Menu(self, tearoff=0)
        self.menu.add_command(label="Abrir", command=self._abrir)
        self.menu.add_command(label="Ver la carpeta", command=self._ver_carpeta)
        self.menu.add_separator()
        self.menu.add_command(label="Mover a…", command=self._mover)

        pie = tk.Frame(self, bg=c["fondo"])
        pie.pack(fill="x", padx=MARGEN, pady=(10, 12))
        estado = tk.Frame(pie, bg=c["fondo"])
        estado.pack(side="left")
        self.luz = tk.Canvas(estado, width=9, height=9, bg=c["fondo"],
                             highlightthickness=0)
        self.luz.pack(side="left", pady=(3, 0))
        self.var_estado = tk.StringVar(value="Arrancando…")
        tk.Label(estado, textvariable=self.var_estado, bg=c["fondo"],
                 fg=c["tenue"], font=("Segoe UI", 9)).pack(side="left", padx=(8, 0))

        boton, self.texto_direccion = self._boton_suelto(
            pie, "Copiar dirección para la tableta", self._copiar_direccion)
        boton.pack(side="right")
        self.boton_direccion = boton
        self._boton_suelto(
            pie, "Bandeja",
            lambda: _abrir_en_el_sistema(self.cfg.entrada))[0].pack(
            side="right", padx=(0, 6))
        if self.cfg.portapapeles:
            # Ancho fijo: al pasar a «en pausa» el texto crece y, sin esto, el
            # botón daría un salto y movería los de al lado.
            self.boton_papel, self.texto_papel = self._boton_suelto(
                pie, "Portapapeles", self._alternar_portapapeles,
                ancho=self.fuente_boton.measure("Portapapeles en pausa") + 28)
            self.boton_papel.pack(side="right", padx=(0, 6))

    def _atajos(self) -> None:
        self.bind("<Control-f>", lambda _e: (self.campo.focus_set(),
                                             self.campo.select_range(0, "end")))
        self.bind("<Escape>", self._escape)
        self.bind("<Alt-Left>", lambda _e: self._atras())
        self.bind("<Alt-Up>", lambda _e: self._subir())
        self.bind("<F5>", lambda _e: self._refrescar())
        for tecla, paso in (("<Down>", 1), ("<Up>", -1)):
            self.bind(tecla, lambda _e, p=paso: self._mover_seleccion(p))
        self.bind("<Return>", self._entrar)

    def _icono(self, padre, texto, accion):
        c = self.c
        b = tk.Label(padre, text=texto, bg=c["fondo"], fg=c["tenue"],
                     font=("Segoe UI", 12), padx=8, pady=2, cursor="hand2")
        b.bind("<Button-1>", lambda _e: accion())
        b.bind("<Enter>", lambda _e: b.configure(fg=c["acento"]))
        b.bind("<Leave>", lambda _e: b.configure(fg=c["tenue"]))
        return b

    # Los botones se dibujan, no son widgets: un Label de Tk siempre tiene las
    # esquinas en pico, y estos van redondeados como todo lo demás.
    def _boton_en(self, lienzo, x, y, texto, accion, ancho=None):
        """Pinta un botón redondeado sobre un lienzo. Devuelve dónde acaba,
        para poder encadenar el siguiente."""
        c = self.c
        self._n_boton += 1
        marca = f"boton{self._n_boton}"
        ancho = ancho or self.fuente_boton.measure(texto) + 28
        fondo = tema.rect_redondeado(
            lienzo, x, y, x + ancho, y + ALTO_BOTON, radio=ALTO_BOTON // 3,
            fill=c["panel_alto"], outline=c["borde"], tags=(marca,))
        etiqueta = lienzo.create_text(
            x + ancho / 2, y + ALTO_BOTON / 2, text=texto, fill=c["texto"],
            font=("Segoe UI", 9), tags=(marca,))
        lienzo.tag_bind(marca, "<Button-1>", lambda _e: accion())
        lienzo.tag_bind(marca, "<Enter>", lambda _e: (
            lienzo.itemconfigure(fondo, fill=c["borde"]),
            lienzo.configure(cursor="hand2")))
        lienzo.tag_bind(marca, "<Leave>", lambda _e: (
            lienzo.itemconfigure(fondo, fill=c["panel_alto"]),
            lienzo.configure(cursor="")))
        return x + ancho + 8, etiqueta

    def _pegar_carpeta(self, lienzo, cx, cy, nodo, ancho, tags=()):
        imagen = self.iconos.carpeta(
            self._color(nodo), ancho,
            materia="" if nodo["clase"] == "mes" else nodo["nombre"])
        if imagen is not None:
            lienzo.create_image(cx, cy, image=imagen, tags=tags)

    def _pegar_archivo(self, lienzo, cx, cy, tipo, ancho, tags=()):
        """El icono del formato con sus tres letras encima: el lector de SVG de
        Tk no dibuja texto, así que la etiqueta la pone el lienzo."""
        imagen = self.iconos.archivo(tipo, ancho)
        if imagen is None:
            return
        lienzo.create_image(cx, cy, image=imagen, tags=tags)
        fx, fy = iconos.CENTRO_ETIQUETA
        alto = imagen.height()
        lienzo.create_text(
            cx - ancho / 2 + ancho * fx, cy - alto / 2 + alto * fy,
            text=tema.ETIQUETA_TIPO.get(tipo, "ARC"), fill="#ffffff",
            font=("Segoe UI Semibold", max(6, round(ancho * 0.23))), tags=tags)

    def _boton_suelto(self, padre, texto, accion, ancho=None):
        """Un botón que no vive dentro de otro lienzo: se le da el suyo."""
        ancho = ancho or self.fuente_boton.measure(texto) + 28
        lienzo = tk.Canvas(padre, width=ancho, height=ALTO_BOTON,
                           bg=self.c["fondo"], highlightthickness=0)
        _, etiqueta = self._boton_en(lienzo, 0, 0, texto, accion, ancho=ancho)
        return lienzo, etiqueta

    # ------------------------------------------------------------- modelo
    def _sueltos(self) -> list[Path]:
        """Lo que espera en las bandejas sin archivar todavía."""
        pendientes = []
        for bandeja in self.cfg.bandejas:
            try:
                pendientes.extend(
                    p for p in bandeja.iterdir()
                    if p.is_file()
                    and not p.name.startswith(("~", "."))
                    and not p.name.lower().endswith((".conexion.json", ".part", ".tmp"))
                )
            except OSError:
                pass
        return pendientes

    def _construir_arbol(self) -> dict:
        raiz = _nodo("Inicio", "inicio")
        clases = _nodo("Clases", "grupo", raiz, self.cfg.apuntes)
        materias: dict[str, dict] = {}
        meses: dict[tuple[str, str], dict] = {}

        for fila in self.almacen.todas():  # ya vienen por fecha descendente
            nombre = fila["materia"]
            materia = materias.get(nombre)
            if materia is None:
                materia = materias[nombre] = _nodo(
                    nombre, "materia", clases, self.cfg.apuntes / nombre)
            clave = (nombre, fila["fecha"][:7])
            mes = meses.get(clave)
            if mes is None:
                mes = meses[clave] = _nodo(
                    fila["fecha"][:7], "mes", materia,
                    materia["ruta_fs"] / fila["fecha"][:7])
            mes["notas"].append(fila)

        clases["hijos"].sort(key=lambda n: n["nombre"].lower())
        for materia in materias.values():
            materia["hijos"].sort(key=lambda n: n["nombre"], reverse=True)

        sueltos = self._sueltos()
        if sueltos:
            bandeja = _nodo("Entrada", "bandeja", raiz, self.cfg.entrada)
            bandeja["sueltos"] = sueltos
        self.colores = tema.colores_de_materias(materias)
        return raiz

    def _color(self, nodo) -> str:
        if nodo["clase"] == "bandeja":
            return tema.COLOR_TIPO["audio"]
        if nodo["clase"] == "mes" and nodo["padre"] is not None:
            # Los meses heredan el color de su materia (sin símbolo): así se ve
            # de qué asignatura son sin leer la miga de pan.
            return self._color(nodo["padre"])
        return self.colores.get(nodo["nombre"], self.c["carpeta"])

    def _corto(self, nombre: str, maximo: int = 16) -> str:
        return tema.etiqueta_corta(nombre, self.cfg.materias_cortas, maximo)

    # ---------------------------------------------------------- navegación
    def _navegar_a(self, nodo, recordar: bool = True) -> None:
        if recordar and nodo is not self.actual:
            self.historial.append(_ruta_nodo(self.actual))
        self.actual = nodo
        self.sel_nota = None
        self.sel_carpeta = None
        padre = nodo["padre"]
        while padre is not None:
            self.abiertas.add(_ruta_nodo(padre))
            padre = padre["padre"]
        self._pintar_todo()

    def _atras(self) -> None:
        if self.historial:
            self._navegar_a(_por_ruta(self.raiz_arbol, self.historial.pop()),
                            recordar=False)

    def _subir(self) -> None:
        if self.actual["padre"] is not None:
            self._navegar_a(self.actual["padre"])

    def _escape(self, _evento=None) -> None:
        if self.busqueda:
            self.var_busqueda.set("")
            self.focus_set()
        else:
            self.sel_nota = self.sel_carpeta = None
            self._pintar_lista()
            self._pintar_detalle()

    def _entrar(self, _evento=None) -> None:
        if isinstance(self.focus_get(), tk.Entry):
            return
        if self.sel_carpeta is not None:
            self._navegar_a(_por_ruta(self.raiz_arbol, self.sel_carpeta))
        elif self.sel_nota is not None:
            self._abrir()

    def _mover_seleccion(self, paso: int) -> None:
        """Flechas arriba y abajo por lo que hay pintado ahora mismo."""
        if isinstance(self.focus_get(), tk.Entry):
            return
        carpetas, notas = self._contenido()
        orden = [("c", _ruta_nodo(n)) for n in carpetas]
        orden += [("n", f["id"]) for f in notas]
        if not orden:
            return
        actual = (("c", self.sel_carpeta) if self.sel_carpeta
                  else ("n", self.sel_nota) if self.sel_nota else None)
        i = orden.index(actual) + paso if actual in orden else 0
        clase, valor = orden[max(0, min(i, len(orden) - 1))]
        self.sel_carpeta = valor if clase == "c" else None
        self.sel_nota = valor if clase == "n" else None
        self._pintar_lista()
        self._pintar_detalle()

    def _elegir_ultima(self) -> None:
        """Arranca con el apunte más nuevo ya elegido: un panel vacío no cuenta
        nada de lo que la ventana sabe hacer."""
        if self.sel_nota is None and self.sel_carpeta is None:
            ultimas = self.almacen.buscar(self.busqueda, limite=1)
            if ultimas:
                self._elegir_nota(ultimas[0]["id"])

    def _buscar_pronto(self) -> None:
        if self._pendiente:
            self.after_cancel(self._pendiente)
        self._pendiente = self.after(180, self._refrescar)

    # ------------------------------------------------------------- pintar
    def _pintar_todo(self) -> None:
        self._pintar_arbol()
        self._pintar_miga()
        self._pintar_lista()
        self._pintar_detalle()

    def _refrescar(self) -> None:
        escrito = self.var_busqueda.get().strip()
        cambio_busqueda = escrito != self.busqueda
        self.busqueda = escrito
        if cambio_busqueda:
            # Lo elegido antes casi nunca sale en los resultados nuevos, y el
            # panel enseñando otra cosa confunde.
            self.sel_nota = self.sel_carpeta = None
        self.caja_busqueda.itemconfigure(
            self.pista, state="hidden" if self.busqueda else "normal")

        ruta = _ruta_nodo(self.actual)
        self.raiz_arbol = self._construir_arbol()
        self.actual = _por_ruta(self.raiz_arbol, ruta)
        if self.sel_nota is not None and self.almacen.obtener(self.sel_nota) is None:
            self.sel_nota = None

        self._pintar_arbol()
        self._pintar_miga()
        self._pintar_lista()
        # Si está escribiendo etiquetas, repintar el panel le borraría lo tecleado.
        if self._entrada_etiquetas is None or \
                self.focus_get() is not self._entrada_etiquetas:
            self._pintar_detalle()
        self._pintar_estado()
        if cambio_busqueda:
            self._elegir_ultima()

    def _pintar_estado(self) -> None:
        c = self.c
        vivo = self.servidor is not None
        self.luz.delete("all")
        self.luz.create_oval(0, 0, 8, 8, fill="#3e9b4f" if vivo else "#d9822b",
                             outline="")
        destino = f"{ip_local()}:{self.cfg.puerto}" if vivo else "no disponible"
        modo = "Vigilando" if self.cfg.archivar else "Solo lectura de"
        partes = [f"{modo} {self.cfg.raiz}   ·   la tableta sube a {destino}"]
        if self.papel is not None:
            n, texto, origen = self.papel.actual()
            if self.papel.pausado:
                partes.append("portapapeles en pausa")
            elif n == 0:
                partes.append(f"portapapeles compartido · clave {self.cfg.clave}")
            else:
                de_donde = "copiado aquí" if origen == "pc" else "de la tableta"
                partes.append(f"portapapeles: {_una_linea(texto)} ({de_donde})")
        if self.cfg.ocr_motor != "ninguno":
            sin_leer = len(self.almacen.pendientes_ocr(limite=999))
            if sin_leer:
                partes.append(f"{sin_leer} por leer con OCR")
        self.var_estado.set("   ·   ".join(partes))

    def _hilo(self, ini, fin) -> None:
        """Barra de desplazamiento fina, dibujada en el propio lienzo: la de
        serie de Tk desentona con todo lo demás."""
        self.lista.delete("hilo")
        ini, fin = float(ini), float(fin)
        if fin - ini > 0.999:
            return
        alto = self.lista.winfo_height()
        x = self.lista.winfo_width() - 7
        arriba = self.lista.canvasy(0)
        tema.rect_redondeado(
            self.lista, x, arriba + ini * alto + 2, x + 4, arriba + fin * alto - 2,
            radio=2, fill=self.c["hilo"], outline="", tags=("hilo",))

    # -------------------------------------------------------------- árbol
    def _ramas(self, nodo) -> list:
        """Los meses no cuelgan del carril, solo salen dentro del panel: con un
        semestre entero el árbol sería una lista interminable."""
        return [h for h in nodo["hijos"] if h["clase"] != "mes"]

    def _fondo_carril(self) -> None:
        """El panel del carril, redondeado. Va anclado a lo que se ve y no al
        contenido, para que no se despegue al desplazar el árbol."""
        self.arbol.delete("fondoc")
        arriba = self.arbol.canvasy(0)
        tema.rect_redondeado(
            self.arbol, 0, arriba, ANCHO_CARRIL - 4,
            arriba + self.arbol.winfo_height(), radio=12,
            fill=self.c["carril"], outline="", tags=("fondoc",))
        self.arbol.tag_lower("fondoc")

    def _pintar_arbol(self) -> None:
        self.arbol.delete("all")
        self._fondo_carril()
        y = 14
        for nodo, nivel in self._plano(self.raiz_arbol, 0):
            y = self._rama(nodo, nivel, y)
        self.arbol.configure(scrollregion=(0, 0, ANCHO_CARRIL, y + 8))

    def _plano(self, nodo, nivel):
        yield nodo, nivel
        if _ruta_nodo(nodo) in self.abiertas:
            for hijo in self._ramas(nodo):
                yield from self._plano(hijo, nivel + 1)

    def _rama(self, nodo, nivel: int, y: int) -> int:
        c = self.c
        marca = f"r{id(nodo)}"
        activo = nodo is self.actual
        x = 10 + nivel * 15
        if activo:
            tema.rect_redondeado(self.arbol, 4, y - 3, ANCHO_CARRIL - 8, y + 23,
                                 radio=8, fill=c["acento_suave"], outline="",
                                 tags=(marca,))
        if self._ramas(nodo):
            abierto = _ruta_nodo(nodo) in self.abiertas
            self.arbol.create_text(x, y + 10, text="▾" if abierto else "▸",
                                   fill=c["tenue"], font=("Segoe UI", 8),
                                   tags=(marca, f"t{id(nodo)}"))
        fx = x + 12
        if nodo["clase"] == "inicio":
            color = c["acento"] if activo else c["texto"]
            self.arbol.create_polygon(fx - 1, y + 10, fx + 7, y + 3, fx + 15,
                                      y + 10, fill=color, outline="", tags=(marca,))
            self.arbol.create_rectangle(fx + 2, y + 9, fx + 12, y + 16,
                                        fill=color, outline="", tags=(marca,))
        elif nodo["clase"] == "materia":
            self._pegar_carpeta(self.arbol, fx + 8, y + 10, nodo, 19,
                                tags=(marca,))
        else:
            color = c["acento"] if activo else c["carpeta"]
            self.arbol.create_polygon(
                fx, y + 16, fx, y + 5, fx + 6, y + 5, fx + 8, y + 7, fx + 15,
                y + 7, fx + 15, y + 16, fill=color, outline="", tags=(marca,))

        etiqueta = (self._corto(nodo["nombre"], 17)
                    if nodo["clase"] == "materia" else nodo["nombre"])
        self.arbol.create_text(
            fx + 23, y + 10, text=tema.recortar(etiqueta, 17), anchor="w",
            fill=c["acento"] if activo else c["texto"],
            font=("Segoe UI Semibold" if activo else "Segoe UI", 9), tags=(marca,))
        total = _contar(nodo)
        if total:
            self.arbol.create_text(ANCHO_CARRIL - 16, y + 10, text=str(total),
                                   anchor="e", fill=c["tenue"],
                                   font=("Segoe UI", 8), tags=(marca,))
        self.arbol.tag_bind(marca, "<Button-1>",
                            lambda _e, n=nodo: self._navegar_a(n))
        self.arbol.tag_bind(f"t{id(nodo)}", "<Button-1>",
                            lambda _e, n=nodo: self._plegar(n))
        self.arbol.tag_bind(marca, "<Enter>",
                            lambda _e: self.arbol.configure(cursor="hand2"))
        self.arbol.tag_bind(marca, "<Leave>",
                            lambda _e: self.arbol.configure(cursor=""))
        return y + 26

    def _plegar(self, nodo) -> str:
        ruta = _ruta_nodo(nodo)
        self.abiertas.symmetric_difference_update({ruta})
        self._pintar_arbol()
        return "break"

    # --------------------------------------------------------- miga de pan
    def _pintar_miga(self) -> None:
        for hijo in self.miga.winfo_children():
            hijo.destroy()
        c = self.c
        if self.busqueda:
            tk.Label(self.miga, text=f"Resultados de «{self.busqueda}»",
                     bg=c["fondo"], fg=c["texto"],
                     font=("Segoe UI Semibold", 10)).pack(side="left")
            return

        cadena, nodo = [], self.actual
        while nodo is not None:
            cadena.insert(0, nodo)
            nodo = nodo["padre"]
        for i, nodo in enumerate(cadena):
            if i:
                tk.Label(self.miga, text="›", bg=c["fondo"], fg=c["tenue"],
                         font=("Segoe UI", 10), padx=3).pack(side="left")
            ultimo = i == len(cadena) - 1
            texto = (_mes_legible(nodo["nombre"]) if nodo["clase"] == "mes"
                     else nodo["nombre"])
            etq = tk.Label(self.miga, text=texto, bg=c["fondo"],
                           fg=c["texto"] if ultimo else c["tenue"],
                           font=("Segoe UI Semibold" if ultimo else "Segoe UI", 10),
                           cursor="" if ultimo else "hand2", padx=2)
            etq.pack(side="left")
            if not ultimo:
                etq.bind("<Button-1>", lambda _e, n=nodo: self._navegar_a(n))
                etq.bind("<Enter>", lambda _e, l=etq: l.configure(fg=c["acento"]))
                etq.bind("<Leave>", lambda _e, l=etq: l.configure(fg=c["tenue"]))

    # -------------------------------------------------------------- lista
    def _contenido(self) -> tuple[list, list]:
        if self.busqueda:
            return [], self.almacen.buscar(self.busqueda, limite=200)
        if self.actual["clase"] == "inicio":
            return [], self.almacen.buscar(limite=RECIENTES)
        return self.actual["hijos"], self.actual["notas"]

    def _pintar_lista(self) -> None:
        self.lista.delete("all")
        c = self.c
        ancho = max(self.lista.winfo_width(), 420) - 10

        if not self.busqueda and self.actual["clase"] == "inicio":
            self._pintar_inicio(ancho)
            return

        carpetas, notas = self._contenido()
        if not carpetas and not notas:
            self.lista.create_text(
                ancho // 2, 70, fill=c["tenue"], font=("Segoe UI", 11),
                width=ancho - 40, justify="center",
                text=f"Nada coincide con «{self.busqueda}»." if self.busqueda
                     else "Esta carpeta está vacía.")
            self.lista.configure(scrollregion=(0, 0, ancho, 160))
            return

        y = 2
        for nodo in carpetas:
            self._fila_carpeta(nodo, y, ancho)
            y += FILA
        if carpetas and notas:
            y += 6
            self.lista.create_line(6, y, ancho - 6, y, fill=c["borde"])
            y += 8
        for fila in notas:
            self._fila_nota(fila, y, ancho, con_materia=bool(self.busqueda))
            y += FILA
        self.lista.configure(scrollregion=(0, 0, ancho, y + 6))
        self._hilo(*self.lista.yview())

    def _pintar_inicio(self, ancho: int) -> None:
        """La portada, al modo del Inicio del explorador: mosaico de carpetas
        arriba y los últimos apuntes debajo."""
        c = self.c
        clases = next((h for h in self.raiz_arbol["hijos"]
                       if h["clase"] == "grupo"), None)
        mosaico = sorted(clases["hijos"] if clases else [],
                         key=_ultima_fecha, reverse=True)
        mosaico += [h for h in self.raiz_arbol["hijos"] if h["clase"] == "bandeja"]

        y = 12
        if not mosaico:
            self.lista.create_text(
                ancho // 2, 80, fill=c["tenue"], font=("Segoe UI", 11),
                width=ancho - 60, justify="center",
                text="Todavía no hay apuntes.\nComparte una nota desde la "
                     "tableta y aparecerá aquí sola.")
            self.lista.configure(scrollregion=(0, 0, ancho, 200))
            return

        self.lista.create_text(6, y, anchor="w", text="Acceso rápido",
                               fill=c["texto"], font=("Segoe UI Semibold", 11))
        columnas = 3 if ancho >= 760 else 2
        hueco = 10
        w = (ancho - hueco * (columnas - 1)) // columnas
        arriba = y + 22
        for i, nodo in enumerate(mosaico):
            fila, col = divmod(i, columnas)
            self._tarjeta(nodo, col * (w + hueco), arriba + fila * TARJETA, w)
        y = arriba + ((len(mosaico) + columnas - 1) // columnas) * TARJETA + 10

        recientes = self.almacen.buscar(limite=RECIENTES)
        if recientes:
            self.lista.create_text(6, y + 8, anchor="w", text="Recientes",
                                   fill=c["texto"],
                                   font=("Segoe UI Semibold", 11))
            y += 28
            for fila in recientes:
                self._fila_nota(fila, y, ancho, con_materia=True)
                y += FILA
        self.lista.configure(scrollregion=(0, 0, ancho, y + 6))
        self._hilo(*self.lista.yview())

    def _tarjeta(self, nodo, x: int, y: int, w: int) -> None:
        c = self.c
        marca = f"m{id(nodo)}"
        elegida = self.sel_carpeta == _ruta_nodo(nodo)
        tema.rect_redondeado(self.lista, x, y, x + w, y + TARJETA - 8, radio=10,
                             fill=c["panel_alto"] if elegida else c["panel"],
                             outline=c["acento"] if elegida else c["borde"],
                             tags=(marca,))
        self._pegar_carpeta(self.lista, x + 36, y + 33, nodo, 44, tags=(marca,))
        self.lista.create_text(
            x + 66, y + 24, anchor="w", fill=c["texto"],
            text=tema.recortar(self._corto(nodo["nombre"], 22), (w - 84) // 7),
            font=("Segoe UI Semibold", 10), tags=(marca,))

        if nodo["clase"] == "bandeja":
            n = len(nodo["sueltos"])
            pie = f"{n} esperando a archivarse" if n != 1 else "1 esperando"
        else:
            n = _contar(nodo)
            pie = f"{n} apuntes" if n != 1 else "1 apunte"
            ultima = _ultima_fecha(nodo)
            if ultima:
                pie += f"   ·   {_fecha_legible(ultima)}"
        self.lista.create_text(x + 66, y + 44, anchor="w", text=pie,
                               fill=c["tenue"], font=("Segoe UI", 9), tags=(marca,))
        self._enlazar(marca, lambda: self._elegir_carpeta(nodo),
                      lambda: self._navegar_a(nodo))

    def _fila_carpeta(self, nodo, y: int, ancho: int) -> None:
        c = self.c
        marca = f"c{id(nodo)}"
        elegida = self.sel_carpeta == _ruta_nodo(nodo)
        tema.rect_redondeado(self.lista, 2, y, ancho, y + FILA - 6, radio=10,
                             fill=c["panel_alto"] if elegida else c["panel"],
                             outline=c["acento"] if elegida else c["borde"],
                             tags=(marca,))
        es_mes = nodo["clase"] == "mes"
        self._pegar_carpeta(self.lista, 32, y + 20, nodo, 32, tags=(marca,))
        texto = _mes_legible(nodo["nombre"]) if es_mes else nodo["nombre"]
        self.lista.create_text(58, y + 20, text=tema.recortar(texto, 46),
                               anchor="w", fill=c["texto"],
                               font=("Segoe UI Semibold", 10), tags=(marca,))
        n = _contar(nodo)
        self.lista.create_text(ancho - 18, y + 20, anchor="e", fill=c["tenue"],
                               text=f"{n} apuntes" if n != 1 else "1 apunte",
                               font=("Segoe UI", 9), tags=(marca,))
        self._enlazar(marca, lambda: self._elegir_carpeta(nodo),
                      lambda: self._navegar_a(nodo))

    def _fila_nota(self, fila, y: int, ancho: int, con_materia: bool = False) -> None:
        c = self.c
        marca = f"n{fila['id']}"
        elegida = self.sel_nota == fila["id"]
        tema.rect_redondeado(self.lista, 2, y, ancho, y + FILA - 6, radio=10,
                             fill=c["panel_alto"] if elegida else c["panel"],
                             outline=c["acento"] if elegida else c["borde"],
                             tags=(marca,))
        self._pegar_archivo(self.lista, 30, y + 20, fila["tipo"], 28,
                            tags=(marca,))
        self.lista.create_text(58, y + 20, anchor="w", fill=c["texto"],
                               text=tema.recortar(fila["titulo"], 44),
                               font=("Segoe UI", 10), tags=(marca,))
        derecha = _fecha_legible(fila["fecha"])
        if con_materia:
            derecha = f"{self._corto(fila['materia'], 22)}   ·   {derecha}"
        self.lista.create_text(ancho - 18, y + 20, text=derecha, anchor="e",
                               fill=c["tenue"], font=("Segoe UI", 9), tags=(marca,))
        self._enlazar(marca, lambda: self._elegir_nota(fila["id"]), self._abrir,
                      lambda e: self._menu_contextual(e, fila["id"]))

    def _enlazar(self, marca, clic, doble, derecho=None) -> None:
        self.lista.tag_bind(marca, "<Button-1>", lambda _e: clic())
        self.lista.tag_bind(marca, "<Double-Button-1>", lambda _e: doble())
        if derecho is not None:
            self.lista.tag_bind(marca, "<Button-3>", derecho)
        self.lista.tag_bind(marca, "<Enter>",
                            lambda _e: self.lista.configure(cursor="hand2"))
        self.lista.tag_bind(marca, "<Leave>",
                            lambda _e: self.lista.configure(cursor=""))

    def _elegir_nota(self, id_nota: int) -> None:
        self.sel_nota, self.sel_carpeta = id_nota, None
        self._pintar_lista()
        self._pintar_detalle()

    def _elegir_carpeta(self, nodo) -> None:
        self.sel_carpeta, self.sel_nota = _ruta_nodo(nodo), None
        self._pintar_lista()
        self._pintar_detalle()

    # ------------------------------------------------------------ detalle
    def _pintar_detalle(self) -> None:
        self._pintando = True
        try:
            self._dibujar_detalle()
        finally:
            self._pintando = False

    def _dibujar_detalle(self) -> None:
        self.detalle.delete("all")
        for hijo in self.detalle.winfo_children():
            hijo.destroy()
        self._entrada_etiquetas = None

        c = self.c
        a = ANCHO_DETALLE - 4
        alto = max(self.detalle.winfo_height(), 420)
        tema.rect_redondeado(self.detalle, 0, 0, a, alto, radio=12,
                             fill=c["panel"], outline=c["borde"])

        if self.sel_carpeta is not None:
            self._detalle_carpeta(_por_ruta(self.raiz_arbol, self.sel_carpeta), a)
            return
        fila = self.almacen.obtener(self.sel_nota) if self.sel_nota else None
        if fila is None:
            self.detalle.create_text(
                a // 2, 120, width=a - 70, justify="center", fill=c["tenue"],
                font=("Segoe UI", 10),
                text="Elige un apunte de la lista\ny lo verás aquí, sin abrir "
                     "otra ventana.")
            return

        # El titulo se deja fluir a dos lineas en vez de cortarlo con puntos
        # suspensivos, y lo de debajo se coloca donde acabe.
        titulo = self.detalle.create_text(
            20, 18, anchor="nw", width=a - 40,
            text=tema.recortar(fila["titulo"], 70), fill=c["texto"],
            font=("Segoe UI Semibold", 12))
        bajo_titulo = self.detalle.bbox(titulo)[3]
        ruta_xopp = self._ruta_xopp_de(fila)
        etq_xopp = "   ·   .xopp" if ruta_xopp is not None else ""
        self.detalle.create_text(
            20, bajo_titulo + 6, anchor="nw", fill=c["tenue"],
            font=("Segoe UI", 9),
            text=f"{self._corto(fila['materia'], 20)}   ·   "
                 f"{_fecha_legible(fila['fecha'])}   ·   "
                 f"{tema.tamano_legible(fila['bytes'])}{etq_xopp}")

        arriba = bajo_titulo + 30
        alto_vista = max(140, min(280, alto - 325))
        tema.rect_redondeado(self.detalle, 20, arriba, a - 20, arriba + alto_vista,
                             radio=10, fill=c["fondo"], outline=c["borde"])
        imagen = self.cache.de(fila)
        if imagen is not None:
            if imagen.height() > alto_vista - 8:
                imagen = imagen.subsample(2)  # ventana baja: la mitad y cabe
            self.detalle.create_image(a // 2, arriba + alto_vista / 2,
                                      image=imagen, tags=("vista",))
            self.detalle.imagen_viva = imagen  # que no se la lleve el recolector
            self.detalle.create_text(
                a // 2, arriba + alto_vista + 6, text="clic para verla grande",
                fill=c["tenue"], font=("Segoe UI", 8), tags=("vista",))
            self.detalle.tag_bind(
                "vista", "<Button-1>", lambda _e, i=fila["id"]: self._ver_grande(i))
            self.detalle.tag_bind(
                "vista", "<Enter>",
                lambda _e: self.detalle.configure(cursor="hand2"))
            self.detalle.tag_bind(
                "vista", "<Leave>", lambda _e: self.detalle.configure(cursor=""))
        else:
            self._pegar_archivo(self.detalle, a // 2,
                                arriba + alto_vista / 2 - 8, fila["tipo"], 52)
            en_camino = fila["tipo"] in ("imagen", "pdf", "xopp")
            self.detalle.create_text(
                a // 2, arriba + alto_vista / 2 + 48, fill=c["tenue"],
                font=("Segoe UI", 9),
                text="preparando la vista previa…" if en_camino
                     else "doble clic para abrirlo")

        y = arriba + alto_vista + 24
        extracto = self._extracto(fila)
        if extracto:
            cuerpo = self.detalle.create_text(20, y, anchor="nw", width=a - 40,
                                              text=extracto, fill=c["tenue"],
                                              font=("Segoe UI", 9))
            y = self.detalle.bbox(cuerpo)[3] + 24
        else:
            y += 14  # sin OCR no se deja un hueco muerto esperando texto
        self.detalle.create_text(20, y, anchor="w", text="ETIQUETAS",
                                 fill=c["tenue"], font=("Segoe UI Semibold", 8))
        tema.rect_redondeado(self.detalle, 20, y + 14, a - 20,
                             y + 14 + ALTO_CAMPO, radio=ALTO_CAMPO // 3,
                             fill=c["campo"], outline=c["borde"])
        entrada = tk.Entry(self.detalle, bd=0, relief="flat", bg=c["campo"],
                           fg=c["texto"], insertbackground=c["acento"],
                           font=("Segoe UI", 10))
        entrada.insert(0, fila["etiquetas"])
        entrada.bind("<Return>",
             lambda _e: (self._guardar_etiquetas(fila["id"]), "break")[1])
        entrada.bind("<FocusOut>", lambda _e: self._guardar_etiquetas(fila["id"]))
        self.detalle.create_window(32, y + 14 + ALTO_CAMPO / 2, anchor="w",
                                   window=entrada, width=a - 64,
                                   height=ALTO_CAMPO - 12)
        self._entrada_etiquetas = entrada

        siguiente = y + 26 + ALTO_CAMPO
        if ruta_xopp is not None:
            etq_abrir = "Abrir PDF" if fila["tipo"] == "pdf" else "Abrir"
            x, _ = self._boton_en(self.detalle, 20, siguiente, etq_abrir, self._abrir)
            self._boton_en(self.detalle, x, siguiente, "Editar en Xournal++",
                           self._abrir_xournal)
            fila2 = siguiente + ALTO_BOTON + 8
            x2, _ = self._boton_en(self.detalle, 20, fila2, "Ver carpeta",
                                   self._ver_carpeta)
            self._boton_en(self.detalle, x2, fila2, "Mover a…", self._mover)
        else:
            x, _ = self._boton_en(self.detalle, 20, siguiente, "Abrir", self._abrir)
            x, _ = self._boton_en(self.detalle, x, siguiente, "Ver carpeta",
                                  self._ver_carpeta)
            self._boton_en(self.detalle, x, siguiente, "Mover a…", self._mover)

    def _detalle_carpeta(self, nodo, a: int) -> None:
        c = self.c
        self._pegar_carpeta(self.detalle, 46, 42, nodo, 52)
        self.detalle.create_text(20, 82, anchor="w", width=a - 40,
                                 text=nodo["nombre"], fill=c["texto"],
                                 font=("Segoe UI Semibold", 12))
        if nodo["clase"] == "bandeja":
            detalle = f"{len(nodo['sueltos'])} archivos esperando a archivarse"
        else:
            n = _contar(nodo)
            detalle = f"{n} apuntes" if n != 1 else "1 apunte"
            subcarpetas = len(nodo["hijos"])
            if subcarpetas:
                detalle += f"   ·   {subcarpetas} carpetas"
        self.detalle.create_text(20, 106, anchor="w", text=detalle,
                                 fill=c["tenue"], font=("Segoe UI", 9))
        x, _ = self._boton_en(self.detalle, 20, 138, "Entrar",
                              lambda: self._navegar_a(nodo))
        if nodo["ruta_fs"] is not None:
            self._boton_en(self.detalle, x, 138, "Ver en el explorador",
                           lambda: _abrir_en_el_sistema(nodo["ruta_fs"]))

    def _ver_grande(self, id_nota: int) -> None:
        """La vista previa del panel es pequeña a la fuerza; esta abre la página
        entera, a tamaño de leerse, sin salir a otro programa."""
        fila = self.almacen.obtener(id_nota)
        if fila is None:
            return
        c = self.c
        alto = min(self.winfo_screenheight() - 200, 1150)
        ancho = min(self.winfo_screenwidth() - 260, 900)

        vista = tk.Toplevel(self)
        vista.title(fila["titulo"])
        vista.configure(bg=c["fondo"])
        vista.geometry(f"{ancho + 40}x{alto + 40}")
        vista.transient(self)
        lienzo = tk.Canvas(vista, bg=c["fondo"], highlightthickness=0)
        lienzo.pack(fill="both", expand=True)
        vista.bind("<Escape>", lambda _e: vista.destroy())
        lienzo.bind("<Button-1>", lambda _e: vista.destroy())

        def intentar(quedan: int = 60) -> None:
            if not vista.winfo_exists():
                return
            imagen = self.cache.de(fila, ancho, alto)
            lienzo.delete("all")
            medio = (lienzo.winfo_width() // 2, lienzo.winfo_height() // 2)
            if imagen is not None:
                lienzo.create_image(*medio, image=imagen)
                lienzo.imagen_viva = imagen
                return
            lienzo.create_text(
                *medio, fill=c["tenue"], font=("Segoe UI", 10),
                text="preparando la página…" if quedan
                     else "no se pudo preparar la vista")
            if quedan:
                vista.after(400, intentar, quedan - 1)

        vista.after(120, intentar)

    def _extracto(self, fila) -> str:
        crudo = _campo(fila, "extracto") or _campo(fila, "texto")
        limpio = crudo.replace("<b>", "").replace("</b>", "")
        limpio = " ".join(limpio.split())
        return tema.recortar(limpio, 300)

    def _guardar_etiquetas(self, id_nota: int) -> None:
        if self._pintando or self._entrada_etiquetas is None:
            return  # el FocusOut de un repintado no es una edición
        crudas = self._entrada_etiquetas.get()
        limpias = ",".join(p.strip() for p in crudas.split(",") if p.strip())
        fila = self.almacen.obtener(id_nota)
        if fila is None or fila["etiquetas"] == limpias:
            return
        self.almacen.actualizar(id_nota, etiquetas=limpias)
        self._pintar_lista()

    # ----------------------------------------------------------- acciones
    def _actual(self):
        return self.almacen.obtener(self.sel_nota) if self.sel_nota else None

    def _ruta_xopp_de(self, fila) -> Path | None:
        rel = _campo(fila, "ruta_xopp", "")
        if not rel and _campo(fila, "tipo", "") == "xopp":
            rel = _campo(fila, "ruta", "")
        if not rel:
            return None
        ruta = self.cfg.raiz / rel
        return ruta if ruta.is_file() else None

    def _abrir(self) -> None:
        fila = self._actual()
        if fila is None:
            return
        ruta = self.cfg.raiz / fila["ruta"]
        if not ruta.exists():
            messagebox.showerror("No está", f"El archivo ya no existe:\n{ruta}")
            return
        _abrir_en_el_sistema(ruta)

    def _abrir_xournal(self) -> None:
        fila = self._actual()
        if fila is None:
            return
        ruta = self._ruta_xopp_de(fila)
        if ruta is None:
            messagebox.showerror("No está", "Este apunte no tiene archivo .xopp editable.")
            return
        _abrir_en_el_sistema(ruta)

    def _ver_carpeta(self) -> None:
        fila = self._actual()
        if fila is not None:
            _abrir_en_el_sistema((self.cfg.raiz / fila["ruta"]).parent)

    def _mover(self) -> None:
        """Menú con las materias que ya existen, más una para escribir otra."""
        fila = self._actual()
        if fila is None:
            return
        menu = tk.Menu(self, tearoff=0)
        for nombre, _n in self.almacen.materias():
            if nombre != fila["materia"]:
                menu.add_command(label=nombre,
                                 command=lambda m=nombre: self._mover_a(fila, m))
        if menu.index("end") is not None:
            menu.add_separator()
        menu.add_command(label="Otra materia…",
                         command=lambda: self._mover_a(fila, None))
        menu.tk_popup(self.winfo_pointerx(), self.winfo_pointery())

    def _mover_a(self, fila, materia: str | None) -> None:
        """Mueve el archivo (y sus hermanos .xopp / .xopp.bg.pdf) de carpeta además de corregir el índice."""
        if materia is None:
            materia = simpledialog.askstring(
                "Materia", f"Materia de «{fila['titulo']}»",
                initialvalue=fila["materia"], parent=self)
        if not materia or materia == fila["materia"]:
            return

        origen = self.cfg.raiz / fila["ruta"]
        destino_dir = self.cfg.apuntes / materia / fila["fecha"][:7]
        destino_dir.mkdir(parents=True, exist_ok=True)
        destino = destino_dir / origen.name
        try:
            origen.replace(destino)
        except OSError as e:
            messagebox.showerror("No se pudo mover", str(e))
            return

        campos = {
            "materia": materia,
            "ruta": destino.relative_to(self.cfg.raiz).as_posix(),
        }
        ruta_xopp_rel = _campo(fila, "ruta_xopp", "")
        if ruta_xopp_rel:
            xopp_origen = self.cfg.raiz / ruta_xopp_rel
            if xopp_origen.exists() and xopp_origen != origen:
                xopp_dest = destino_dir / xopp_origen.name
                try:
                    xopp_origen.replace(xopp_dest)
                    campos["ruta_xopp"] = xopp_dest.relative_to(self.cfg.raiz).as_posix()
                except OSError:
                    pass
                bg_origen = xopp_origen.parent / f"{xopp_origen.name}.bg.pdf"
                if bg_origen.exists():
                    try:
                        bg_origen.replace(destino_dir / bg_origen.name)
                    except OSError:
                        pass
            elif ruta_xopp_rel == fila["ruta"]:
                campos["ruta_xopp"] = campos["ruta"]
                bg_origen = origen.parent / f"{origen.name}.bg.pdf"
                if bg_origen.exists():
                    try:
                        bg_origen.replace(destino_dir / bg_origen.name)
                    except OSError:
                        pass

        self.almacen.actualizar(fila["id"], **campos)
        self._refrescar()

    def _menu_contextual(self, evento, id_nota: int) -> None:
        self._elegir_nota(id_nota)
        fila = self._actual()
        menu = tk.Menu(self, tearoff=0)
        if fila is not None and self._ruta_xopp_de(fila) is not None:
            etq_abrir = "Abrir PDF" if fila["tipo"] == "pdf" else "Abrir"
            menu.add_command(label=etq_abrir, command=self._abrir)
            menu.add_command(label="Editar en Xournal++", command=self._abrir_xournal)
        else:
            menu.add_command(label="Abrir", command=self._abrir)
        menu.add_command(label="Ver la carpeta", command=self._ver_carpeta)
        menu.add_separator()
        menu.add_command(label="Mover a…", command=self._mover)
        menu.tk_popup(evento.x_root, evento.y_root)

    def _copiar_direccion(self) -> None:
        direccion = f"{ip_local()}:{self.cfg.puerto}"
        self.clipboard_clear()
        self.clipboard_append(direccion)
        self.boton_direccion.itemconfigure(
            self.texto_direccion, text=f"Copiado: {direccion}")
        self.after(2500, lambda: self.boton_direccion.itemconfigure(
            self.texto_direccion, text="Copiar dirección para la tableta"))

    def _avisar_de_la_clave(self) -> None:
        """Al encender el portapapeles hace falta clave, y hasta ahora no había.
        Si no se avisa, la tableta deja de subir apuntes sin explicación."""
        messagebox.showinfo(
            "Clave nueva",
            f"El portapapeles compartido necesita clave, y esta PC no tenía.\n\n"
            f"        {self.cfg.clave}\n\n"
            "Queda anotada en conexion.toml. Escríbela también en la tableta "
            "(Apuntes → Clave de las PC): hasta entonces no podrá subir "
            "apuntes ni compartir lo copiado.")

    def _alternar_portapapeles(self) -> None:
        if self.papel is None:
            return
        activo = self.papel.alternar_pausa()
        self.boton_papel.itemconfigure(
            self.texto_papel,
            text="Portapapeles" if activo else "Portapapeles en pausa")
        self._pintar_estado()

    # --------------------------------------------------------- servicios
    def _arrancar_servicios(self) -> None:
        reconciliar(self.cfg, self.almacen)
        threading.Thread(target=self._bucle_vigilancia, daemon=True).start()

        if self.cfg.portapapeles:
            # El portapapeles no es como los apuntes: por ahí pasan contraseñas
            # y el servidor escucha en toda la WiFi. Sin clave no se sirve.
            recien = asegurar_clave(self.cfg)
            self.papel = arrancar_portapapeles(self.cfg)
            if recien:
                self.after(400, self._avisar_de_la_clave)

        self.servidor = crear_servidor(self.cfg, self.almacen, self.papel)
        if self.servidor is None:
            messagebox.showwarning(
                "Puerto ocupado",
                f"El puerto {self.cfg.puerto} ya está en uso.\n\n"
                "Seguramente Apuntes ya está abierto en otra ventana. "
                "La tableta no podrá subir desde esta.")
        else:
            threading.Thread(target=self.servidor.serve_forever,
                             daemon=True).start()

    def _bucle_vigilancia(self) -> None:
        while True:
            try:
                if ingerir(self.cfg, self.almacen, verboso=False)["archivadas"]:
                    self.hay_novedades.set()
                # De cinco en cinco: el OCR va por red y no conviene bloquear
                # la tanda entera si hay un atasco de apuntes viejos.
                if ocr.procesar(self.cfg, self.almacen, limite=5,
                                verboso=False)["leidas"]:
                    self.hay_novedades.set()
            except Exception:  # noqa: BLE001 — el vigilante no puede morirse
                pass
            time.sleep(15)

    def _latido(self) -> None:
        if self.hay_novedades.is_set():
            self.hay_novedades.clear()
            self._refrescar()
        # Lo copiado se enseña en la barra de abajo. Se repinta solo esa barra
        # cuando cambia, que rehacer la lista entera para esto seria un gasto
        # absurdo cada vez que copias algo.
        if self.papel is not None and self.papel.n != self._n_papel:
            self._n_papel = self.papel.n
            self._pintar_estado()
        self.after(1500, self._latido)

    def _cerrar(self) -> None:
        if self.papel is not None:
            self.papel.detener()
        if self.servidor is not None:
            threading.Thread(target=self.servidor.shutdown, daemon=True).start()
        self.destroy()


def lanzar() -> int:
    cfg = cargar()
    cfg.preparar()
    almacen = Almacen(cfg.base_datos)
    app = Aplicacion(cfg, almacen)
    app.mainloop()
    almacen.cerrar()
    return 0
