package com.conexion.apuntes

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.datos.GestorMaterias
import com.conexion.apuntes.datos.RepositorioApuntes
import com.conexion.apuntes.ui.sync.TransferenciaViewModel
import com.conexion.apuntes.ui.tema.ColoresMaterias
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.ModoTema
import com.conexion.apuntes.ui.tema.TemaPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.applePressScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

private data class MateriaOpcion(
    val nombreCompleto: String,
    val cortoVisible: String,
    val codigoCorto: String,
    val color: Color,
)

private enum class TipoCompartido(val etiqueta: String) {
    PDF("PDF"),
    IMAGEN("Imagen"),
    XOPP(".xopp"),
    TEXTO("Texto"),
    MIXTO("Archivos"),
}

/**
 * Hoja flotante «Papel Calmo» de doble flujo al compartir PDFs, imágenes o texto hacia Apuntes:
 * 1. «Importar para anotar»: crea un cuaderno editable (.xopp + doc.xopp.bg.pdf si es PDF),
 *    lo registra en BaseDatosApuntes y abre directo el Editor.
 * 2. «Enviar directo a PC / Drive»: conserva el flujo original encolando directo en `Envio`.
 */
class CompartirActivity : ComponentActivity() {

    private val urisRecibidos = mutableListOf<Uri>()
    private var textoRecibido: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        recogerCompartidos(intent)

        if (urisRecibidos.isEmpty() && textoRecibido.isNullOrBlank()) {
            Toast.makeText(this, "No llegó ningún archivo", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val modoTema = ModoTema.desdeCodigo(
            Envio.prefs(this).getString(
                TransferenciaViewModel.PREF_MODO_TEMA,
                ModoTema.PAPEL_CALIDO.codigo,
            ),
        )
        val resumenArchivo = construirResumen()
        val tipoDetectado = detectarTipoCompartido()
        val tituloSugerido = sugerirTitulo()
        val destinos = Envio.destinos(this)
        val nombresDestinos = destinos.map { Envio.nombreDestino(it) }
        val tieneDrive = destinos.contains(Envio.DRIVE)

        setContent {
            val oscuro = when (modoTema) {
                ModoTema.PAPEL_CALIDO -> false
                ModoTema.NOCHE_MATE -> true
                ModoTema.SISTEMA -> isSystemInDarkTheme()
            }
            TemaPapelCalmo(oscuro = oscuro) {
                HojaCompartirPapelCalmo(
                    resumenArchivo = resumenArchivo,
                    tipoDetectado = tipoDetectado,
                    tituloSugerido = tituloSugerido,
                    nombresDestinos = nombresDestinos,
                    tieneDrive = tieneDrive,
                    tieneArchivosParaEnvioDirecto = urisRecibidos.isNotEmpty(),
                    cargarMaterias = { cargarOpcionesMaterias() },
                    onImportarParaAnotar = { titulo, materia ->
                        importarParaAnotar(titulo, materia)
                    },
                    onEnviarDirecto = { materia ->
                        enviarDirecto(materia)
                    },
                    onCerrar = { finish() },
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun recogerCompartidos(intent: Intent?) {
        if (intent == null) return
        val accion = intent.action
        if (Intent.ACTION_SEND == accion) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                urisRecibidos.add(uri)
            }
            val txt = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!txt.isNullOrBlank()) {
                textoRecibido = txt
            }
        } else if (Intent.ACTION_SEND_MULTIPLE == accion) {
            val lista: ArrayList<Uri>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            if (lista != null) {
                urisRecibidos.addAll(lista)
            }
        }
        // Respaldo por ClipData si algún proveedor solo adjunta los URIs ahí
        if (urisRecibidos.isEmpty() && intent.clipData != null) {
            val clip = intent.clipData!!
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { urisRecibidos.add(it) }
            }
        }
    }

    private fun construirResumen(): String {
        if (urisRecibidos.isEmpty()) {
            val preview = textoRecibido.orEmpty().trim().replace('\n', ' ')
            return if (preview.length > 56) preview.take(56) + "…" else preview
        }
        return if (urisRecibidos.size == 1) {
            Envio.nombreDe(this, urisRecibidos.first())
        } else {
            "${urisRecibidos.size} archivos compartidos"
        }
    }

    private fun sugerirTitulo(): String {
        if (urisRecibidos.isEmpty()) {
            return textoRecibido.orEmpty().lineSequence().firstOrNull { it.isNotBlank() }
                ?.trim()?.take(48).orEmpty()
        }
        val nombre = Envio.nombreDe(this, urisRecibidos.first())
        val punto = nombre.lastIndexOf('.')
        return if (punto > 0) nombre.substring(0, punto) else nombre
    }

    private fun esPdfUri(uri: Uri): Boolean {
        val mime = contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
        if (mime.contains("pdf")) return true
        val nombre = Envio.nombreDe(this, uri).lowercase(Locale.ROOT)
        return nombre.endsWith(".pdf")
    }

    private fun esXoppUri(uri: Uri): Boolean {
        val nombre = Envio.nombreDe(this, uri).lowercase(Locale.ROOT)
        return nombre.endsWith(".xopp") || nombre.endsWith(".xoj")
    }

    private fun esImagenUri(uri: Uri): Boolean {
        val mime = contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
        if (mime.startsWith("image/")) return true
        val nombre = Envio.nombreDe(this, uri).lowercase(Locale.ROOT)
        return nombre.endsWith(".png") || nombre.endsWith(".jpg") ||
            nombre.endsWith(".jpeg") || nombre.endsWith(".webp") || nombre.endsWith(".bmp")
    }

    private fun detectarTipoCompartido(): TipoCompartido {
        if (urisRecibidos.isEmpty()) return TipoCompartido.TEXTO
        val todosPdf = urisRecibidos.all { esPdfUri(it) }
        if (todosPdf) return TipoCompartido.PDF
        val todosImg = urisRecibidos.all { esImagenUri(it) }
        if (todosImg) return TipoCompartido.IMAGEN
        val todosXopp = urisRecibidos.all { esXoppUri(it) }
        if (todosXopp) return TipoCompartido.XOPP
        return TipoCompartido.MIXTO
    }

    private fun cargarOpcionesMaterias(): List<MateriaOpcion> {
        val base = Envio.materias(this).mapNotNull { par ->
            val nombre = par.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val codigo = par.getOrNull(1).orEmpty()
            MateriaOpcion(
                nombreCompleto = nombre,
                cortoVisible = ColoresMaterias.etiquetaCorta(nombre, codigo),
                codigoCorto = codigo,
                color = ColoresMaterias.colorDe(
                    claveONombre = codigo.ifBlank { nombre },
                    colorPersonalizadoArgb = GestorMaterias.colorPersonalizadoDe(this, nombre, codigo),
                ),
            )
        }
        return base + MateriaOpcion(
            nombreCompleto = "Sin clasificar",
            cortoVisible = "Sin clasificar",
            codigoCorto = "",
            color = ColoresMaterias.Todas,
        )
    }

    private suspend fun importarParaAnotar(titulo: String, materia: MateriaOpcion): Result<String> {
        return withContext(Dispatchers.IO) {
            runCatching {
                val repo = RepositorioApuntes(this@CompartirActivity)
                val tituloOpt = titulo.trim().takeIf { it.isNotEmpty() }
                val matCorta = materia.codigoCorto.ifBlank { "general" }
                val matNombre = materia.nombreCompleto

                val primerDocId: String = when {
                    urisRecibidos.isEmpty() -> {
                        repo.importarTextoComoCuaderno(
                            texto = textoRecibido.orEmpty(),
                            tituloOpcional = tituloOpt,
                            materiaCorta = matCorta,
                            materiaNombre = matNombre,
                        ).docId
                    }

                    urisRecibidos.all { esImagenUri(it) } -> {
                        repo.importarImagenesDesdeUris(
                            uris = urisRecibidos,
                            tituloOpcional = tituloOpt,
                            materiaCorta = matCorta,
                            materiaNombre = matNombre,
                        ).docId
                    }

                    else -> {
                        var idAbrir: String? = null
                        for ((idx, uri) in urisRecibidos.withIndex()) {
                            val titItem = if (idx == 0) tituloOpt else null
                            val creado = when {
                                esPdfUri(uri) -> repo.importarPdfDesdeUri(uri, titItem, matCorta, matNombre)
                                esImagenUri(uri) -> repo.importarImagenDesdeUri(uri, titItem, matCorta, matNombre)
                                esXoppUri(uri) -> {
                                    val tmp = File(cacheDir, "share_${System.currentTimeMillis()}_$idx.xopp")
                                    try {
                                        contentResolver.openInputStream(uri)?.use { inp ->
                                            FileOutputStream(tmp).use { out -> inp.copyTo(out, 64 * 1024) }
                                        } ?: error("No se pudo leer el archivo .xopp")
                                        repo.importarXoppDesdeArchivo(tmp, titItem, matCorta, matNombre)
                                    } finally {
                                        tmp.delete()
                                    }
                                }
                                else -> repo.importarPdfDesdeUri(uri, titItem, matCorta, matNombre)
                            }
                            if (idAbrir == null) idAbrir = creado.docId
                        }
                        idAbrir ?: error("No se pudo importar ningún archivo")
                    }
                }
                primerDocId
            }
        }.onSuccess { docId ->
            val abrir = Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_ABRIR_DOC_ID, docId)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }
            startActivity(abrir)
            finish()
        }
    }

    private suspend fun enviarDirecto(materia: MateriaOpcion): Result<String> {
        return withContext(Dispatchers.IO) {
            runCatching {
                if (urisRecibidos.isEmpty()) {
                    val texto = textoRecibido.orEmpty().trim()
                    if (texto.isEmpty()) error("No llegó ningún archivo ni texto")
                    Portapapeles.enviar(this@CompartirActivity, texto)
                    "Texto enviado al portapapeles de la PC."
                } else {
                    var encolados = 0
                    var ultimoFallo: String? = null
                    for (uri in urisRecibidos) {
                        try {
                            Envio.encolar(this@CompartirActivity, uri, materia.codigoCorto)
                            encolados++
                        } catch (e: Exception) {
                            ultimoFallo = e.message
                        }
                    }
                    if (encolados == 0) {
                        error(ultimoFallo ?: "No se pudo guardar en cola")
                    }
                    val resumen = Envio.enviarPendientes(this@CompartirActivity).resumen()
                    "${materia.nombreCompleto}\n$resumen"
                }
            }
        }.onSuccess { mensaje ->
            Toast.makeText(applicationContext, mensaje, Toast.LENGTH_LONG).show()
            finish()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HojaCompartirPapelCalmo(
    resumenArchivo: String,
    tipoDetectado: TipoCompartido,
    tituloSugerido: String,
    nombresDestinos: List<String>,
    tieneDrive: Boolean,
    tieneArchivosParaEnvioDirecto: Boolean,
    cargarMaterias: () -> List<MateriaOpcion>,
    onImportarParaAnotar: suspend (String, MateriaOpcion) -> Result<String>,
    onEnviarDirecto: suspend (MateriaOpcion) -> Result<String>,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val scope = rememberCoroutineScope()

    var materias by remember { mutableStateOf<List<MateriaOpcion>>(emptyList()) }
    var materiaSel by remember { mutableStateOf<MateriaOpcion?>(null) }
    var titulo by remember(tituloSugerido) { mutableStateOf(tituloSugerido) }
    var procesando by remember { mutableStateOf<String?>(null) }
    var errorTexto by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val cargadas = withContext(Dispatchers.IO) { cargarMaterias() }
        materias = cargadas
        materiaSel = cargadas.firstOrNull()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (c.esOscuro) 0.54f else 0.30f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (procesando == null) onCerrar() },
            )
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        val forma = RoundedCornerShape(20.dp)
        Column(
            modifier = Modifier
                .padding(20.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .shadow(
                    elevation = if (c.esOscuro) 24.dp else 18.dp,
                    shape = forma,
                    ambientColor = c.sombraGlassSpot,
                    spotColor = c.sombraGlassSpot,
                )
                .clip(forma)
                .background(c.card)
                .border(1.dp, c.glassBorder, forma)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Cabecera
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    TextoCalmo("Enviar a Apuntes", TipografiaPapelCalmo.titulo14(c.ink))
                    TextoCalmo(
                        texto = "Elige si quieres anotarlo aquí o archivarlo directo",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(enabled = procesando == null, onClick = onCerrar),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
                }
            }

            // Resumen del archivo recibido + destinos configurados
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.paperAlt)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo(
                        texto = resumenArchivo,
                        estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(c.card)
                            .border(1.dp, c.border, CircleShape)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        TextoCalmo(tipoDetectado.etiqueta, TipografiaPapelCalmo.badge10(c.accent))
                    }
                }
                if (nombresDestinos.isEmpty()) {
                    TextoCalmo(
                        texto = "Sin PC ni Drive configurados para envío directo (puedes importar localmente para anotar).",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.naranjaCola),
                    )
                } else {
                    val linea = "Envío directo a: ${nombresDestinos.joinToString(" · ")}" +
                        if (!tieneDrive) " (sin Drive conectado)" else ""
                    TextoCalmo(linea, TipografiaPapelCalmo.subtitulo11(c.muted))
                }
            }

            // Título del cuaderno (para Importar para anotar)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextoCalmo("TÍTULO DEL CUADERNO", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.paperAlt)
                        .border(1.dp, c.border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    if (titulo.isEmpty()) {
                        TextoCalmo("Nombre del apunte…", TipografiaPapelCalmo.cuerpo12(c.muted))
                    }
                    BasicTextField(
                        value = titulo,
                        onValueChange = { titulo = it },
                        singleLine = true,
                        enabled = procesando == null,
                        textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                        cursorBrush = SolidColor(c.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Selector de materia
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo("MATERIA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    materias.forEach { mat ->
                        val activa = materiaSel?.nombreCompleto == mat.nombreCompleto
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (activa) c.accentSoft else c.paperAlt)
                                .border(
                                    1.dp,
                                    if (activa) c.accent.copy(alpha = 0.45f) else c.border,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable(enabled = procesando == null) { materiaSel = mat }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(mat.color))
                            TextoCalmo(
                                texto = mat.cortoVisible,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    color = if (activa) c.accent else c.ink,
                                    peso = if (activa) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
            }

            if (!errorTexto.isNullOrBlank()) {
                TextoCalmo(errorTexto!!, TipografiaPapelCalmo.subtitulo11(c.peligro))
            }

            if (procesando != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accentSoft)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    TextoCalmo(procesando!!, TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium))
                }
            } else {
                Spacer(Modifier.height(2.dp))
                // 2 botones claros de doble flujo
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val interAnotar = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .applePressScale(interAnotar)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accent)
                            .clickable(
                                interactionSource = interAnotar,
                                indication = null,
                                enabled = materiaSel != null,
                            ) {
                                val mat = materiaSel ?: return@clickable
                                errorTexto = null
                                procesando = "Importando para anotar…"
                                scope.launch {
                                    val res = onImportarParaAnotar(titulo, mat)
                                    res.onFailure { e ->
                                        procesando = null
                                        errorTexto = e.message ?: "No se pudo importar"
                                    }
                                }
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextoCalmo(
                            texto = "Importar para anotar",
                            estilo = TipografiaPapelCalmo.cuerpo12(Color.White, FontWeight.SemiBold),
                        )
                    }

                    val puedeEnviarDirecto = !tieneArchivosParaEnvioDirecto || nombresDestinos.isNotEmpty()
                    val interEnviar = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .applePressScale(interEnviar)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.paperAlt)
                            .border(1.dp, c.border, RoundedCornerShape(12.dp))
                            .clickable(
                                interactionSource = interEnviar,
                                indication = null,
                                enabled = materiaSel != null && puedeEnviarDirecto,
                            ) {
                                val mat = materiaSel ?: return@clickable
                                errorTexto = null
                                procesando = "Enviando directo…"
                                scope.launch {
                                    val res = onEnviarDirecto(mat)
                                    res.onFailure { e ->
                                        procesando = null
                                        errorTexto = e.message ?: "No se pudo enviar"
                                    }
                                }
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val etiquetaDirecto = if (tieneArchivosParaEnvioDirecto) {
                            "Enviar directo a PC / Drive"
                        } else {
                            "Enviar texto al portapapeles de PC"
                        }
                        TextoCalmo(
                            texto = etiquetaDirecto,
                            estilo = TipografiaPapelCalmo.cuerpo12(
                                color = if (puedeEnviarDirecto) c.ink else c.muted.copy(alpha = 0.5f),
                                peso = FontWeight.Medium,
                            ),
                        )
                    }
                }
            }
        }
    }
}
