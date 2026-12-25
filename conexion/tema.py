"""Paleta y utilidades de color de la ventana de escritorio.

Los colores base son los mismos del visor web para que las dos caras del
proyecto se parezcan; el modo claro u oscuro lo decide Windows. Los iconos
viven en `iconos.py`, que se apoya en los colores de aquí.
"""

from __future__ import annotations

import unicodedata

OSCURO = {
    "fondo": "#0f1115",
    "panel": "#171a21",
    "panel_alto": "#1e222b",
    "borde": "#262b35",
    "texto": "#e8eaee",
    "tenue": "#98a0ae",
    "acento": "#6ea0ff",
    "acento_suave": "#1d2740",
    "campo": "#171a21",
    "carril": "#12151b",
    "carpeta": "#7f8794",
    "hilo": "#3a4150",
}

CLARO = {
    "fondo": "#f6f7f9",
    "panel": "#ffffff",
    "panel_alto": "#f0f3f8",
    "borde": "#e3e6ec",
    "texto": "#161a20",
    "tenue": "#6b7280",
    "acento": "#2f6df6",
    "acento_suave": "#e8effe",
    "campo": "#ffffff",
    "carril": "#eef0f4",
    "carpeta": "#9aa2b1",
    "hilo": "#c8cdd6",
}

# Un color por tipo, para que la insignia del archivo se reconozca de un vistazo.
COLOR_TIPO = {
    "pdf": "#e5484d",
    "xopp": "#007aff",
    "imagen": "#3e9b4f",
    "texto": "#8e6cd8",
    "audio": "#d9822b",
    "documento": "#2f6df6",
    "otro": "#7c8493",
}

ETIQUETA_TIPO = {
    "pdf": "PDF",
    "xopp": "XOP",
    "imagen": "IMG",
    "texto": "TXT",
    "audio": "AUD",
    "documento": "DOC",
    "otro": "ARC",
}

# Colores de las carpetas de materia, al estilo de los iconos del explorador.
# Siete tonos bien separados entre sí. Con más materias se repiten, que es
# preferible a meter dos verdes que de un vistazo parecen el mismo.
COLORES_MATERIA = (
    "#2f6df6", "#8e6cd8", "#1d9e75", "#d9822b",
    "#e5484d", "#c2418f", "#0f9bd7",
)
GRIS_MATERIA = "#8a93a3"
SIN_MATERIA = ("sin clasificar", "sin materia", "")

PALABRAS_VACIAS = {"de", "del", "la", "las", "el", "los", "y", "e", "en",
                   "para", "con", "a", "al"}


def windows_en_oscuro() -> bool:
    """Lee la preferencia de Windows; ante la duda, claro."""
    try:
        import winreg

        clave = winreg.OpenKey(
            winreg.HKEY_CURRENT_USER,
            r"SOFTWARE\Microsoft\Windows\CurrentVersion\Themes\Personalize",
        )
        valor, _ = winreg.QueryValueEx(clave, "AppsUseLightTheme")
        return valor == 0
    except OSError:
        return False


def paleta() -> dict[str, str]:
    return OSCURO if windows_en_oscuro() else CLARO


# ------------------------------------------------------------------ color
def _canal(color: str, i: int) -> int:
    return int(color[i:i + 2], 16)


def mezclar(color: str, otro: str, t: float) -> str:
    """Interpola dos colores; t=0 devuelve el primero y t=1 el segundo."""
    return "#%02x%02x%02x" % tuple(
        round(_canal(color, i) * (1 - t) + _canal(otro, i) * t)
        for i in (1, 3, 5)
    )


def oscurecer(color: str, t: float = 0.28) -> str:
    return mezclar(color, "#000000", t)


def aclarar(color: str, t: float = 0.28) -> str:
    return mezclar(color, "#ffffff", t)


def sin_acentos(texto: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", texto)
                   if unicodedata.category(c) != "Mn")


def colores_de_materias(nombres) -> dict[str, str]:
    """Reparte la paleta entre las materias.

    El color preferido sale del nombre, así que una materia conserva el suyo
    entre arranques; si dos caen en el mismo se corre al siguiente libre, que
    dos carpetas contiguas del mismo color parecen un error.
    """
    asignado: dict[str, str] = {}
    tomados: set[str] = set()
    for nombre in sorted(nombres):
        if sin_acentos(nombre).lower().strip() in SIN_MATERIA:
            asignado[nombre] = GRIS_MATERIA
            continue
        semilla = sum(ord(c) for c in sin_acentos(nombre).lower())
        for salto in range(len(COLORES_MATERIA)):
            color = COLORES_MATERIA[(semilla + salto) % len(COLORES_MATERIA)]
            if color not in tomados:
                break
        tomados.add(color)
        asignado[nombre] = color
    return asignado


def etiqueta_corta(nombre: str, cortos: dict[str, str] | None = None,
                   maximo: int = 16) -> str:
    """Nombre para el mosaico y el carril.

    Manda lo que diga [materias_cortas] del conexion.toml; si no hay nada, se
    recorta por palabras enteras («Arquitectura de Computadores» ->
    «Arquitectura»), que es más legible que cortar a mitad de palabra.
    """
    if cortos:
        elegido = cortos.get(nombre) or cortos.get(nombre.lower())
        if elegido:
            return elegido
    if len(nombre) <= maximo:
        return nombre
    palabras = [p for p in nombre.split() if p.lower() not in PALABRAS_VACIAS]
    if not palabras:
        return recortar(nombre, maximo)
    corta = palabras[0]
    for siguiente in palabras[1:]:
        if len(corta) + 1 + len(siguiente) > maximo:
            break
        corta = f"{corta} {siguiente}"
    return recortar(corta, maximo)


def recortar(texto: str, maximo: int) -> str:
    return texto if len(texto) <= maximo else texto[: maximo - 1] + "…"


def tamano_legible(bytes_: int) -> str:
    if bytes_ < 1024:
        return f"{bytes_} B"
    if bytes_ < 1024 * 1024:
        return f"{bytes_ / 1024:.0f} KB"
    return f"{bytes_ / (1024 * 1024):.1f} MB"


# ----------------------------------------------------------------- dibujo
def rect_redondeado(lienzo, x0, y0, x1, y1, radio=12, **opciones):
    """Rectángulo con esquinas redondeadas: Tk no trae uno, se dibuja con un
    polígono suavizado."""
    puntos = [
        x0 + radio, y0,
        x1 - radio, y0,
        x1, y0,
        x1, y0 + radio,
        x1, y1 - radio,
        x1, y1,
        x1 - radio, y1,
        x0 + radio, y1,
        x0, y1,
        x0, y1 - radio,
        x0, y0 + radio,
        x0, y0,
    ]
    return lienzo.create_polygon(puntos, smooth=True, splinesteps=18, **opciones)
