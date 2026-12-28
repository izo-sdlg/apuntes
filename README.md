# conexión

Editor nativo de apuntes para **cualquier tableta Android** (compatible con
Xournal++ `.xopp`), sincronizado automáticamente con Windows y **Google Drive**.

> **Compatibilidad (Android y lápices):** Esta app **no es exclusiva de una marca
> ni de un lápiz concreto**. Funciona en cualquier tableta o teléfono con
> **Android 7.0 o superior** y con **cualquier lápiz activo estándar de Android**
> (Samsung S Pen, Xiaomi Smart Pen, Lenovo Precision Pen, USI, Huawei M-Pencil,
> Honor Choice Pencil, etc.), además de soportar escritura táctil con el dedo.
> Utiliza únicamente APIs estándar de Android/Jetpack sin SDKs propietarios.
> *(Si ves menciones a la Honor Pad 9 en documentos internos de diseño o planes
> del repositorio, es solo el equipo de referencia usado durante el desarrollo y
> pruebas).*

Dos aplicaciones:

| | |
|---|---|
| **Apuntes** (Windows) | Ventana que ordena, busca y abre tus cuadernos y PDFs. Incluye el vigilante y el servidor local al que sube la tableta. Portable: la misma carpeta funciona en cualquier PC. |
| **Apuntes** (Android) | Editor nativo compatible con Xournal++ (`.xopp`) y destino en el menú *Compartir* de Android. Funciona en cualquier dispositivo Android 7.0+ con cualquier lápiz estándar o táctil. |

Y de propina, **portapapeles compartido**: lo que copias en la PC lo pegas en la
tableta y al revés ([sección 4](#4-portapapeles-compartido)).

```
                        ┌──────────────► PC principal ──┐
   Tableta Android      │                               │
   ───────────────      │                               ▼
   Editor / Compartir ─► App Apuntes ───► PC secundaria ─┼──► Clases/<Materia>/<mes>/
                        │   (cola)                      │        en Google Drive
                        │                               │
                        └──────────────► Google Drive ──┘
                                         (directo, sin PCs)
```

Lo que no sale al primer intento queda en cola y se reintenta solo. El apunte
llega a Drive aunque las dos PCs estén apagadas.

Sin dependencias externas: solo Python (o ni eso, si usas el `.exe`).

---

## 1. En la PC

En el Escritorio y en el menú Inicio tienes **Apuntes**. Doble clic: ventana
normal, sin terminal ni direcciones que escribir.

- **Portada tipo explorador**: mosaico de *Acceso rápido* con una carpeta por
  materia, con su color y su símbolo, y **Recientes** debajo.
- **Se navega por carpetas**: doble clic entra en la materia y luego en el mes,
  con miga de pan y las flechas ← ↑ para volver. El carril de la izquierda
  lleva el árbol; los meses solo salen dentro, para no alargarlo.
- **Panel de detalle** a la derecha: la primera página del apunte (PDF o foto),
  el texto del OCR, etiquetas que se guardan ahí mismo y los botones de abrir,
  ver carpeta y mover. Un clic en la vista previa la abre grande, a tamaño de
  leerse; `Esc` o un clic la cierra.
- **Buscador** que filtra según escribes y busca en todo, estés donde estés
  (aguanta acentos y palabras a medias: *deriva* encuentra *Derivadas*).
- **Teclado**: `Ctrl+F` busca, `Esc` limpia, ↑ ↓ recorren, `Enter` abre,
  `Alt+←` vuelve.
- Abajo, **Copiar dirección para la tableta**, el botón **Portapapeles** (que lo
  deja en pausa) y, en la barra de estado, lo último que copiaste.

Los nombres largos de materia se acortan en la ventana (*Física General* →
*Física*). Si alguno no te gusta, cámbialo en `[materias_cortas]` del
`conexion.toml`; las carpetas de Drive no se tocan.

La primera vez Windows preguntará si permites Python en **redes privadas**: di
que sí, o la tableta no podrá subir.

### Dónde está cada cosa

| | |
|---|---|
| Bandeja de la red local | `<Drive>\Mi unidad\Apuntes\Entrada\` |
| Bandeja de la tableta vía Drive | `<Drive>\Mi unidad\Apuntes-tableta\` |
| Archivo ordenado | `<Drive>\Mi unidad\Apuntes\Clases\<Materia>\<mes>\` |
| Repetidos | `<Drive>\Mi unidad\Apuntes\_Duplicados\` |
| Índice (local, reconstruible) | junto al programa, `indice.sqlite3` |
| Vistas previas (local, reconstruibles) | junto al programa, `.miniaturas\` |

No hay rutas fijas: la carpeta de Drive se busca sola en cualquier letra de
unidad. El índice se queda fuera de Drive a propósito — cambia cada pocos
segundos y sincronizarlo daría conflictos. Se rehace con `conexion reconciliar`.

Las vistas previas también viven fuera de Drive: son archivos derivados. Tk
solo sabe leer PNG, así que se las pide a Windows una vez por apunte —
`System.Drawing` para las fotos y `Windows.Data.Pdf`, el motor del visor del
sistema, para la primera página de los PDF. Se pueden borrar cuando quieras; se
rehacen solas.

---

## 2. La segunda PC

```bash
python construir_exe.py --suelto
```

Deja un único `dist\Apuntes.exe` de unos 14 MB, con un `conexion.toml` al lado.
Copia los dos a la otra PC (por Drive, por USB, como quieras), instala allí
Google Drive para escritorio, y doble clic en **Apuntes.exe**. No hace falta
Python. Para actualizar, se reemplazan esos dos archivos y ya está.

Sin `--suelto` construye la variante en carpeta (`dist\Apuntes\`, unos 29 MB):
arranca algo más rápido, pero para pasarla por Drive son veintitantos archivos
en vez de uno.

La copia lista para llevar vive en `<Drive>\Mi unidad\Apuntes-programa\`.
Ejecútala desde la otra PC, no desde la carpeta de Drive: el programa crea a su
lado el índice y las vistas previas, y eso dentro de Drive se sincroniza sin
parar.

**Importante: decide quién archiva.** La PC que archiva es la que mueve y
renombra lo que llega. Si las dos lo hacen a la vez sobre la misma carpeta de
Drive se pisarían (aunque el programa lo aguanta: si otra se le adelantó, esta
lo salta sin romperse). Lo limpio es dejar una sola archivando. En la segunda,
abre `conexion.toml` y pon:

```toml
[pc]
archivar = false
```

Así solo lee, busca y abre. Cada PC lleva su propio índice y se reconstruye al
arrancar.

---

## 3. En la tableta Android

Compatible con cualquier tableta o teléfono con **Android 7.0 o superior** y
cualquier lápiz activo estándar (S Pen, Xiaomi Smart Pen, Lenovo Precision Pen,
USI, Honor Choice Pencil, etc.), además de modo táctil opcional.

**Instalar** (una vez): en la tableta, Drive → `Apuntes` → `app` →
**Apuntes.apk** → instalar. Android pedirá permiso para instalar desde Drive.

Luego abre la app y configura los destinos que quieras:

**PC principal y PC secundaria.** Pega la dirección que copia el botón de la
ventana de cada PC y pulsa *Guardar y probar*. Deja en blanco la que no uses.
Solo funcionan cuando estás en la misma WiFi y la PC está encendida.

**Clave de las PC.** La que aparece en `conexion.toml` y en la barra de abajo de
la ventana. Si las PC tienen clave y aquí no la pones, responderán *401* y no se
podrá subir nada. Es la misma para las dos.

**Google Drive (directo).** Este no depende de nada: sube desde cualquier red,
con las PCs apagadas, y ellas lo recogen al encenderse. Requiere darle un
cliente OAuth propio, una sola vez:

1. Crea un proyecto en [console.cloud.google.com](https://console.cloud.google.com/projectcreate).
2. Habilita la [API de Drive](https://console.cloud.google.com/apis/library/drive.googleapis.com).
3. Pantalla de consentimiento: tipo *Externo*, tu correo, y añádete como
   usuario de prueba.
4. Crea un cliente de tipo **Aplicación de escritorio** y descarga su JSON.
5. En la app: **Pegar cliente OAuth** → pega el contenido del archivo.
6. **Conectar con Google** → das permiso en el navegador y listo.

El permiso pedido es `drive.file`, el más estrecho que existe: la app solo ve
los archivos que ella misma crea. Por eso no escribe en `Apuntes\Entrada` (no
puede verla) sino en su propia carpeta **`Apuntes-tableta`**, que las PCs
vigilan como segunda bandeja.

> **El paso que no te puedes saltar.** Mientras el proyecto de Google esté en
> estado *Prueba*, el permiso **caduca a los 7 días** y habría que reconectar
> cada semana. Ver más abajo cómo publicarlo, que es lo que lo evita.

### Publicar la app (para que el permiso no caduque a los 7 días)

En [console.cloud.google.com/auth/audience](https://console.cloud.google.com/auth/audience),
con tu proyecto seleccionado arriba:

1. Mira **Estado de publicación**. Si pone *Prueba*, pulsa
   **Publicar aplicación** → **Confirmar**.
2. Comprueba que ahora ponga **En producción**.
3. En **Acceso a los datos**, verifica que el único permiso listado sea
   `.../auth/drive.file`. Al ser un permiso no sensible, Google no exige
   verificar nada: no hay formularios, ni vídeo, ni espera.
4. **En la tableta, reconecta.** Esto es imprescindible: el permiso que tienes
   ahora se emitió en modo Prueba y conserva su caducidad. Abre Apuntes →
   *Desconectar Drive* → *Conectar con Google*. El nuevo ya no caduca.

Si al conectar sale un aviso de "aplicación no verificada", entra en
*Configuración avanzada* → *Ir a Apuntes (no seguro)*. Es tu propia app.

### Mantenimiento: qué caduca y qué no

**No hay nada que renovar periódicamente.** El proyecto, la API habilitada y el
cliente OAuth no caducan, y la API de Drive no cuesta dinero.

Tendrás que volver a pulsar *Conectar con Google* (veinte segundos) solo si:

- dejaste el proyecto en modo *Prueba* (los 7 días de arriba);
- revocas el acceso en [myaccount.google.com/permissions](https://myaccount.google.com/permissions);
- cambias la contraseña de Google;
- pasan unos seis meses sin usarlo;
- reinstalas la app o borras sus datos.

La app detecta ese caso y te lo dice con esas palabras: *«el permiso de Drive
caducó; vuelve a pulsar Conectar con Google»*. No se queda fallando en silencio,
y los apuntes se quedan en cola mientras tanto.

### El día a día

1. Crea y edita tus cuadernos directamente en **Apuntes**, o abre una nota en
   otra app → **Compartir** → PDF o imagen.
2. Si compartes desde fuera, elige **Apuntes** en la lista de apps.
3. Toca la materia.

El apunte se copia a la cola y sale hacia todos los destinos configurados. Los
que no estén disponibles quedan anotados y se reintentan al abrir la app o al
compartir la siguiente nota. **Nada se pierde.**

Para la pizarra, Drive → **+** → **Escanear** sigue siendo lo mejor: recorta,
endereza y genera un PDF que luego compartes a Apuntes.

---

## 4. Portapapeles compartido

Lo que copias en la PC lo pegas en la tableta, y al revés. Va por la misma WiFi
y el mismo servidor que los apuntes, sin programas de terceros.

**De la PC a la tableta sale solo.** Copias algo en Windows y aparece en el
portapapeles de la tableta en menos de un segundo, sin tocar nada.

**De la tableta a la PC hace falta un toque:** copias, bajas la barra de
notificaciones y pulsas **Enviar lo copiado**. No hay forma de evitarlo — desde
Android 10 ninguna app puede leer el portapapeles si no está en pantalla, y eso
vale para todas, KDE Connect incluido.

### Encenderlo

1. **En la PC**: abre Apuntes. La primera vez avisa de que ha inventado una
   clave y la deja escrita en `conexion.toml`. Apúntala.
2. **En la tableta**: abre Apuntes → **Clave de las PC** → escríbela → Guardar.
   Baja a **Portapapeles compartido** → **Activar**. Acepta el permiso de
   notificaciones: el botón de enviar vive ahí.
3. Queda una notificación fija. Esa notificación **es** el enlace: si la quitas
   con «Parar», se acabó hasta que vuelvas a activarlo.

Sin la app, desde cualquier navegador de la tableta: abre `http://<ip>:8787` y
arriba está la misma caja, con **Copiar** y **Enviar a la PC**. No requiere
instalar nada, pero hay que tener la página abierta.

### Lo que conviene saber

- **La clave ahora hace falta para todo.** Al encender el portapapeles el
  servidor deja de estar abierto, así que la app de la tableta no podrá subir
  apuntes hasta que le pongas la clave. Es el mismo campo para las dos PCs.
- **Va sin cifrar por la WiFi.** La clave impide que te lo lean sin ella, pero
  alguien con acceso al router podría ver el tráfico. En la WiFi de casa es
  asumible; en una red pública, no lo uses.
- **Nada se guarda en disco.** Lo copiado vive en memoria y desaparece al
  cerrar. Por un portapapeles pasan contraseñas.
- **El botón «Portapapeles»** de la ventana lo deja en pausa; úsalo cuando
  vayas a copiar algo que no quieras mandar a ninguna parte.
- **Solo texto.** Las imágenes y los archivos siguen yendo por Compartir, que
  para eso ya funciona.
- Límite de 100 KB por copia, ajustable en `conexion.toml`.

---

## 5. Cómo decide dónde va cada archivo

| Lo que llega | Materia | Fecha | Título |
|---|---|---|---|
| desde la app, botón *Matemáticas* | Matemáticas | la del archivo | el nombre de la nota |
| `mat/Integrales impropias.pdf` | Matemáticas | la del archivo | Integrales impropias |
| `Matemáticas - Integrales.pdf` | Matemáticas | la del archivo | Integrales |
| `Nota 2026-09-01 Derivadas.pdf` | Sin clasificar | 1 sept 2026 | Derivadas |
| `IMG_20260902_101500.jpg` | Sin clasificar | 2 sept 2026 | Foto 10:15 |
| `resumen_clase 1788497271365.pdf` | Sin clasificar | la del archivo | resumen_clase |

Se quitan las marcas de tiempo que pegan las apps al compartir, las horas de
las capturas y el ruido tipo `IMG_`. Si el mismo contenido llega dos veces —por
dos destinos distintos, por ejemplo— el repetido va a `_Duplicados` y se queda
el mejor clasificado. **Nunca se borra nada.**

Las materias se configuran en `conexion.toml` (o directamente desde la app). La
clave corta es la carpeta que usa la tableta; el valor es lo que ves en
pantalla:

```toml
[materias]
mat  = "Matemáticas"
fis  = "Física General"
prog = "Programación"
quim = "Química"
hist = "Historia Universal"
ing  = "Inglés"
```

---

## 6. Órdenes de terminal

| Orden | Para qué |
|---|---|
| `conexion app` | la ventana (lo mismo que el acceso directo) |
| `conexion ingerir` | procesa las bandejas una vez y sale |
| `conexion buscar <texto>` | busca desde la terminal |
| `conexion estado` | qué hay, en qué bandejas y con qué papel |
| `conexion reconciliar` | rehace el índice a partir del disco |
| `conexion arrancar` | vigilante + visor web, sin ventana |

Con `python -m conexion <orden>` o `conexion.cmd <orden>`. Además del
escritorio sigue existiendo un **visor web** en `http://<ip>:8787`.

## 7. OCR (desactivado)

El OCR está apagado (`motor = "ninguno"`). El código sigue ahí por si algún día
quieres buscar dentro del texto manuscrito: hay dos motores enchufables, el de
Google Drive (`conexion google` para autorizar) y Tesseract. Con OCR apagado la
búsqueda cubre título, materia, fecha, etiquetas y el contenido de los `.txt`.

## 8. Recompilar la app de Android

```bash
cd tableta && gradle assembleRelease
```

El APK sale en `tableta/app/build/outputs/apk/release/app-release.apk`. Cópialo
a `<Drive>\Mi unidad\Apuntes\app\Apuntes.apk` y reinstálalo desde la tableta.
