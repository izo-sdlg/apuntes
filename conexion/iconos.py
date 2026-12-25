"""Iconos de la ventana, en SVG y al estilo de los del explorador de Windows.

Tk 9 trae un lector de SVG (nanosvg), así que los iconos no son polígonos
planos dibujados a mano: son vectores con degradado y transparencia, generados
aquí mismo con el color de cada materia y rasterizados al tamaño que haga falta.
No hay archivos de icono que mantener ni una imagen por asignatura.

Un aviso para quien lo toque: nanosvg **no dibuja texto**. Las tres letras del
formato (PDF, IMG…) las pone el Canvas encima, en `CENTRO_ETIQUETA`.
"""

from __future__ import annotations

import tkinter as tk

from .tema import COLOR_TIPO, aclarar, mezclar, oscurecer, sin_acentos

# Dónde cae el centro de la banda de color del icono de archivo, en fracción de
# su ancho y su alto, para poder escribir encima las tres letras del formato.
CENTRO_ETIQUETA = (0.425, 0.65)

# --------------------------------------------------------------- carpetas
CARPETA = """<svg xmlns="http://www.w3.org/2000/svg" width="{ancho}" \
height="{alto}" viewBox="0 0 48 40">
<defs>
<linearGradient id="f" x1="0" y1="0" x2="0" y2="1">
<stop offset="0" stop-color="{claro}"/><stop offset="1" stop-color="{color}"/>
</linearGradient>
<linearGradient id="t" x1="0" y1="0" x2="0" y2="1">
<stop offset="0" stop-color="{medio}"/><stop offset="1" stop-color="{oscuro}"/>
</linearGradient>
</defs>
<path d="M2 8 a3 3 0 0 1 3-3 h13 l4 4 h23 a3 3 0 0 1 3 3 v24 a3 3 0 0 1 -3 3 \
h-40 a3 3 0 0 1 -3-3 z" fill="url(#t)"/>
{hoja}
<rect x="2" y="13" width="44" height="24" rx="4" fill="url(#f)"/>
<path d="M6 14.2 h36" stroke="#ffffff" stroke-width="1" opacity="0.3" \
stroke-linecap="round"/>
{glifo}
</svg>"""

# La hoja asomando por encima de la solapa es lo que distingue una carpeta con
# algo dentro de una vacía.
HOJA = ('<rect x="9" y="6" width="30" height="12" rx="2" fill="#ffffff" '
        'opacity="0.93"/>')

# --------------------------------------------------------------- archivos
ARCHIVO = """<svg xmlns="http://www.w3.org/2000/svg" width="{ancho}" \
height="{alto}" viewBox="0 0 40 50">
<defs>
<linearGradient id="p" x1="0" y1="0" x2="1" y2="1">
<stop offset="0" stop-color="#ffffff"/><stop offset="1" stop-color="#e8ebf1"/>
</linearGradient>
<linearGradient id="b" x1="0" y1="0" x2="0" y2="1">
<stop offset="0" stop-color="{claro}"/><stop offset="1" stop-color="{color}"/>
</linearGradient>
</defs>
<path d="M5 5 a3 3 0 0 1 3-3 h15 l12 12 v31 a3 3 0 0 1 -3 3 h-24 a3 3 0 0 1 \
-3-3 z" fill="url(#p)"/>
<path d="M23 2 l12 12 h-9 a3 3 0 0 1 -3-3 z" fill="{sombra}"/>
<rect x="1" y="25" width="33" height="16" rx="4" fill="url(#b)"/>
</svg>"""

# ------------------------------------------------------------- los símbolos
# Dibujados sobre la hoja blanca, centrados en (24, 14) de la carpeta.
SIMBOLOS = {
    "integral":
        '<path d="M27.4 8.2 C25.2 7.4 24.2 8.8 24.2 11 L24.2 17 C24.2 19.2 '
        '23.2 20.6 21 19.8" fill="none" stroke="{tinta}" stroke-width="2.1" '
        'stroke-linecap="round"/>',
    "grafo":
        '<path d="M24 9.5 L18.5 19 M24 9.5 L29.5 19 M18.5 19 L29.5 19" '
        'stroke="{tinta}" stroke-width="1.4" opacity="0.75"/>'
        '<circle cx="24" cy="9" r="2.4" fill="{tinta}"/>'
        '<circle cx="18.5" cy="19" r="2.4" fill="{tinta}"/>'
        '<circle cx="29.5" cy="19" r="2.4" fill="{tinta}"/>',
    "barras":
        '<rect x="17.5" y="14.5" width="3.6" height="5.5" rx="1.2" fill="{tinta}"/>'
        '<rect x="22.2" y="8.5" width="3.6" height="11.5" rx="1.2" fill="{tinta}"/>'
        '<rect x="26.9" y="11.5" width="3.6" height="8.5" rx="1.2" fill="{tinta}"/>',
    "chip":
        '<rect x="17.8" y="7.8" width="12.4" height="12.4" rx="2.6" fill="none" '
        'stroke="{tinta}" stroke-width="2"/>'
        '<rect x="21.6" y="11.6" width="4.8" height="4.8" rx="1.2" fill="{tinta}"/>'
        '<path d="M20.8 7.8 v-2.6 M27.2 7.8 v-2.6 M20.8 20.2 v2.6 M27.2 20.2 v2.6 '
        'M17.8 10.8 h-2.6 M17.8 17.2 h-2.6 M30.2 10.8 h2.6 M30.2 17.2 h2.6" '
        'stroke="{tinta}" stroke-width="1.6" stroke-linecap="round"/>',
    "flujo":
        '<rect x="16" y="7.5" width="10" height="6" rx="1.8" fill="{tinta}"/>'
        '<rect x="23" y="15.5" width="10" height="6" rx="1.8" fill="{tinta}"/>'
        '<path d="M21 13.5 v3 h7" fill="none" stroke="{tinta}" '
        'stroke-width="1.4" opacity="0.75"/>',
    "organigrama":
        '<rect x="20" y="6.5" width="8" height="5.5" rx="1.6" fill="{tinta}"/>'
        '<path d="M24 12 v3 M17 15 h14 M17 15 v2.5 M31 15 v2.5" '
        'stroke="{tinta}" stroke-width="1.4" opacity="0.75"/>'
        '<rect x="13.5" y="17" width="7" height="5" rx="1.5" fill="{tinta}"/>'
        '<rect x="27.5" y="17" width="7" height="5" rx="1.5" fill="{tinta}"/>',
    "llaves":
        '<path d="M21 7 C18.5 7 19.5 12 17 14 C19.5 16 18.5 21 21 21" '
        'fill="none" stroke="{tinta}" stroke-width="1.8" stroke-linecap="round"/>'
        '<path d="M27 7 C29.5 7 28.5 12 31 14 C28.5 16 29.5 21 27 21" '
        'fill="none" stroke="{tinta}" stroke-width="1.8" stroke-linecap="round"/>',
    "matraz":
        '<path d="M21 7 v5 l-4.5 8 a1.6 1.6 0 0 0 1.4 2.4 h12.2 a1.6 1.6 0 0 0 '
        '1.4-2.4 L27 12 v-5" fill="none" stroke="{tinta}" stroke-width="1.7" '
        'stroke-linejoin="round"/>'
        '<path d="M19.5 6.5 h9" stroke="{tinta}" stroke-width="1.7" '
        'stroke-linecap="round"/>',
    "hoja":
        '<path d="M18 7 h7 l5 5 v9 h-12 z" fill="none" stroke="{tinta}" '
        'stroke-width="1.6" stroke-linejoin="round"/>'
        '<path d="M20.5 15 h7 M20.5 18 h7" stroke="{tinta}" stroke-width="1.3" '
        'stroke-linecap="round" opacity="0.8"/>',
    "bandeja":
        '<path d="M17 8 v7 h-3 l10 7 10-7 h-3 v-7 z" fill="{tinta}" '
        'opacity="0.9"/>',
}

# Palabras de la materia -> símbolo. Se mira sin acentos y en minúsculas.
FAMILIAS = (
    (("calcul", "matemat", "algebra", "analisis", "geometr"), "integral"),
    (("discret", "estructur", "grafo", "logic", "combinator"), "grafo"),
    (("estadist", "probab", "datos", "muestre"), "barras"),
    (("arquitect", "computador", "hardware", "digital", "circuit"), "chip"),
    (("modelad", "modelamiento", "integracion", "software", "ingenieria"), "flujo"),
    (("organizacional", "empres", "administr", "gestion", "contab"), "organigrama"),
    (("program", "codigo", "algoritm"), "llaves"),
    (("fisic", "quimic", "biolog", "laborator"), "matraz"),
    (("entrada", "bandeja", "buzon"), "bandeja"),
)


def familia(materia: str) -> str:
    limpio = sin_acentos(materia).lower()
    for palabras, nombre in FAMILIAS:
        if any(p in limpio for p in palabras):
            return nombre
    return "hoja"


class Iconos:
    """Guarda los iconos ya rasterizados.

    Tk descarta una PhotoImage en cuanto nadie la referencia y deja el hueco en
    blanco, así que las imágenes tienen que vivir aquí mientras viva la ventana.
    """

    def __init__(self):
        self._hechos: dict[tuple, tk.PhotoImage] = {}

    def _rasterizar(self, clave: tuple, svg: str):
        imagen = self._hechos.get(clave)
        if imagen is None:
            try:
                imagen = tk.PhotoImage(data=svg.encode("utf-8"), format="svg")
            except tk.TclError:
                return None  # sin lector de SVG se dibuja lo de siempre
            self._hechos[clave] = imagen
        return imagen

    def carpeta(self, color: str, ancho: int, materia: str = ""):
        """Carpeta de la materia. Por debajo de 26 px se deja sin hoja ni
        símbolo: a ese tamaño solo serían manchas."""
        alto = round(ancho * 40 / 48)
        con_detalle = ancho >= 26
        marca = familia(materia) if (materia and con_detalle) else ""
        clave = ("carpeta", color, ancho, marca, con_detalle)
        if clave in self._hechos:
            return self._hechos[clave]
        glifo = ""
        if marca:
            # Los símbolos están dibujados centrados en (24, 14); bajarlos 11
            # los deja centrados sobre la solapa, en blanco, como los de Windows.
            trazo = SIMBOLOS[marca].format(tinta="#ffffff")
            glifo = (f'<g transform="translate(-3.6 8.9) scale(1.15)" '
                     f'opacity="0.96">{trazo}</g>')
        svg = CARPETA.format(
            ancho=ancho, alto=alto, color=color,
            claro=aclarar(color, 0.34), medio=mezclar(color, "#ffffff", 0.10),
            oscuro=oscurecer(color, 0.30),
            hoja=HOJA if con_detalle else "", glifo=glifo)
        return self._rasterizar(clave, svg)

    def archivo(self, tipo: str, ancho: int):
        alto = round(ancho * 50 / 40)
        color = COLOR_TIPO.get(tipo, COLOR_TIPO["otro"])
        clave = ("archivo", tipo, ancho)
        if clave in self._hechos:
            return self._hechos[clave]
        svg = ARCHIVO.format(ancho=ancho, alto=alto, color=color,
                             claro=aclarar(color, 0.28), sombra="#d3d8e2")
        return self._rasterizar(clave, svg)

    def olvidar(self) -> None:
        self._hechos.clear()
