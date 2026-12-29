package com.conexion.apuntes.desktop.datos

import com.conexion.apuntes.datos.MateriaGuardada
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.sql.DriverManager

class BaseDatosYConfigTomlTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun busquedaFts5IgnoraAcentosTildesYMayusculasYOrdenaCorrectamente() {
        val dirLocal = tempFolder.newFolder("apuntes_local_bd")
        val bdFile = BaseDatosDesktop.rutaPorDefecto(dirLocal)
        assertFalse("El índice local nunca debe residir en Google Drive", BaseDatosDesktop.esRutaDentroDeDrive(bdFile))
        assertTrue(BaseDatosDesktop.esRutaDentroDeDrive(File("G:\\Mi unidad\\Apuntes\\indice.sqlite3")))
        assertTrue(BaseDatosDesktop.esRutaDentroDeDrive(File("H:\\My Drive\\Apuntes\\indice.sqlite3")))

        BaseDatosDesktop(bdFile).use { bd ->
            val id1 = bd.upsertNota(
                NotaIndexada(
                    docId = "doc_calc_01",
                    ruta = "G:\\Mi unidad\\Apuntes\\Clases\\Cálculo II\\2026-12\\integrales.xopp",
                    rutaXopp = "G:\\Mi unidad\\Apuntes\\Clases\\Cálculo II\\2026-12\\integrales.xopp",
                    titulo = "Integración por partes y convergencia",
                    materia = "Cálculo II",
                    fecha = "2026-12-28",
                    tipo = "xopp",
                    bytes = 18_400L,
                    huella = "sha_calc_1",
                    texto = "Teorema fundamental y sustitución trigonométrica",
                    paginas = 8,
                    modificadoMs = 2000L,
                ),
            )
            val id2 = bd.upsertNota(
                NotaIndexada(
                    docId = "doc_disc_01",
                    ruta = "G:\\Mi unidad\\Apuntes\\Clases\\Estructuras Discretas\\2026-12\\grafos.xopp",
                    rutaXopp = "G:\\Mi unidad\\Apuntes\\Clases\\Estructuras Discretas\\2026-12\\grafos.xopp",
                    titulo = "Árboles generadores mínimos (Kruskal)",
                    materia = "Estructuras Discretas",
                    fecha = "2026-12-29",
                    tipo = "xopp",
                    bytes = 12_100L,
                    huella = "sha_disc_1",
                    texto = "Algoritmo de Prim y conexión de vértices",
                    paginas = 14,
                    tienePdfFondo = true,
                    modificadoMs = 3000L,
                ),
            )
            bd.upsertNota(
                NotaIndexada(
                    docId = "doc_fis_01",
                    ruta = "G:\\Mi unidad\\Apuntes\\Clases\\Física General\\2026-12\\dinamica.pdf",
                    titulo = "Dinámica rotacional",
                    materia = "Física General",
                    fecha = "2026-12-27",
                    tipo = "pdf",
                    bytes = 95_000L,
                    huella = "sha_fis_1",
                    texto = "Momento de inércia y torque",
                    paginas = 5,
                    modificadoMs = 1000L,
                ),
            )
            assertTrue(id1 > 0L && id2 > 0L)

            // 1. Búsqueda FTS5 sin acentos ni tildes + prefijo
            val resCalc = bd.buscar("calculo integracion trigon")
            assertEquals(1, resCalc.size)
            assertEquals("doc_calc_01", resCalc[0].docId)

            val resArbol = bd.buscar("arboles krus")
            assertEquals(1, resArbol.size)
            assertEquals("doc_disc_01", resArbol[0].docId)

            val resInercia = bd.buscar("inercia", materia = "Física General")
            assertEquals(1, resInercia.size)
            assertEquals("doc_fis_01", resInercia[0].docId)

            // 2. Ordenación (Recientes / A-Z / Más páginas)
            val porRecientes = bd.buscar(orden = CriterioOrdenBiblioteca.RECIENTES)
            assertEquals(listOf("doc_disc_01", "doc_calc_01", "doc_fis_01"), porRecientes.map { it.docId })

            val porPaginas = bd.buscar(orden = CriterioOrdenBiblioteca.PAGINAS)
            assertEquals(listOf("doc_disc_01", "doc_calc_01", "doc_fis_01"), porPaginas.map { it.docId })

            val porTitulo = bd.buscar(orden = CriterioOrdenBiblioteca.TITULO_AZ)
            assertEquals("doc_fis_01", porTitulo[0].docId) // Dinámica < Integración < Árboles (o Unicode)

            // 3. Upsert por doc_id actualiza en sitio sin duplicar y sincroniza trigger FTS5
            val id1Act = bd.upsertNota(
                bd.porDocId("doc_calc_01")!!.copy(
                    titulo = "Series de Taylor y Maclaurin",
                    paginas = 11,
                ),
            )
            assertEquals(id1, id1Act)
            assertEquals(3, bd.todas().size)
            assertEquals(1, bd.buscar("taylor").size)
            assertEquals(0, bd.buscar("integracion").size)

            // 4. Renombrar y eliminar materia sin perder cuadernos
            assertEquals(1, bd.renombrarMateriaEnNotas("Física General", "Física II"))
            assertEquals("Física II", bd.porDocId("doc_fis_01")!!.materia)
            assertEquals(1, bd.reasignarMateriaEliminada("Física II"))
            assertEquals("Sin clasificar", bd.porDocId("doc_fis_01")!!.materia)

            // 5. Caché local `.miniaturas\`
            val bytesPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)
            val archivoThumb = bd.guardarMiniaturaLocal("doc_calc_01", bytesPng)
            assertTrue(archivoThumb.isFile)
            assertTrue(bytesPng.contentEquals(bd.cargarMiniaturaLocal("doc_calc_01")))
        }
    }

    @Test
    fun migracionAutomaticaDesdeEsquemaPythonAlmacenPyConservaNotasYFts5() {
        val bdFile = File(tempFolder.newFolder("bd_legacy"), "indice.sqlite3")
        // Crear base idéntica a conexion/almacen.py antiguo (sin columnas nuevas de Biblioteca Windows)
        DriverManager.getConnection("jdbc:sqlite:${bdFile.absolutePath}").use { cx ->
            cx.createStatement().use { st ->
                st.execute(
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
                    )
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO notas (ruta, titulo, materia, fecha, tipo, bytes, huella, texto, creado, actualizado)
                    VALUES ('C:\Notas\quimica.pdf', 'Reacción Óxido-Reducción', 'Química', '2026-11-10', 'pdf', 4096, 'abc123', 'Electrones y catodo', '2026-11-10T10:00:00Z', '2026-11-10T10:00:00Z')
                    """.trimIndent(),
                )
            }
        }

        BaseDatosDesktop(bdFile).use { bd ->
            val todas = bd.todas()
            assertEquals(1, todas.size)
            assertEquals("Reacción Óxido-Reducción", todas[0].titulo)
            // Re-guardar para verificar que triggers FTS5 funcionan tras migración
            bd.renombrarNota(todas[0].id, "Reacción Óxido-Reducción Avanzada")
            val halladas = bd.buscar("oxido reduccion")
            assertEquals(1, halladas.size)
            assertEquals("Química", halladas[0].materia)
        }
    }

    @Test
    fun configTomlLeeEjemploRealAutoDetectaDrivePreservaComentariosYPersisteMaterias() {
        val dirApp = tempFolder.newFolder("apuntes_appdata")
        // Simular unidad virtual G:\Mi unidad\Apuntes y Apuntes-tableta
        val unidadG = tempFolder.newFolder("unidad_G")
        val miUnidad = File(unidadG, "Mi unidad").apply { mkdirs() }
        val dirApuntesDrive = File(miUnidad, "Apuntes").apply { mkdirs() }
        val dirBuzonDrive = File(miUnidad, "Apuntes-tableta").apply { mkdirs() }

        // Copiar conexion.toml.example del monorepo (o usar equivalente exacto)
        val ejemploRepo = File("../conexion.toml.example").takeIf { it.isFile }
            ?: File("conexion.toml.example")
        val tomlPrueba = File(tempFolder.root, "conexion.toml")
        if (ejemploRepo.isFile) {
            ejemploRepo.copyTo(tomlPrueba, overwrite = true)
        } else {
            ConfigToml.crearSiNoExiste(tomlPrueba)
        }

        val cfg = ConfigToml.cargar(tomlPrueba, dirApp, unidades = listOf(unidadG))
        assertTrue("Debe auto-detectar Google Drive en unidad simulada", cfg.driveDetectado)
        assertEquals(dirApuntesDrive.canonicalFile, cfg.raiz.canonicalFile)
        assertEquals(File(dirApuntesDrive, "Clases").canonicalFile, cfg.apuntes.canonicalFile)
        assertEquals(File(dirApuntesDrive, "Entrada").canonicalFile, cfg.entrada.canonicalFile)
        assertEquals(dirBuzonDrive.canonicalFile, cfg.buzonTableta?.canonicalFile)
        assertTrue(cfg.archivar)
        assertEquals(8787, cfg.puerto)
        assertFalse("indice.sqlite3 nunca puede quedar dentro de Drive", BaseDatosDesktop.esRutaDentroDeDrive(cfg.baseDatosLocal))
        assertEquals(BaseDatosDesktop.rutaPorDefecto(dirApp).canonicalFile, cfg.baseDatosLocal.canonicalFile)

        if (ejemploRepo.isFile) {
            assertEquals("Matemáticas", cfg.materiasAlias["mat"])
            assertEquals("Física General", cfg.materiasAlias["fis"])
            assertEquals("Física", cfg.materiasCortas["Física General"])
        }

        // 2. Generar clave segura (xxxxx-xxxxx) preservando comentarios del archivo TOML
        val (cfgConClave, esNueva) = ConfigToml.asegurarClave(cfg, tomlPrueba)
        assertTrue(esNueva)
        assertTrue("Formato clave xxxxx-xxxxx inválido: ${cfgConClave.clave}", Regex("^[a-z2-9]{5}-[a-z2-9]{5}$").matches(cfgConClave.clave))
        val textoTrasClave = tomlPrueba.readText(StandardCharsets.UTF_8)
        assertTrue("Debe preservar comentarios originales del archivo", textoTrasClave.contains("#"))
        assertEquals(cfgConClave.clave, ConfigToml.cargar(tomlPrueba, dirApp, listOf(unidadG)).clave)

        // 3. Cambiar archivar = false (perfil Lenovo IdeaPad 5) y guardar materias de GestorMateriasPuro
        assertTrue(ConfigToml.guardarArchivar(false, tomlPrueba))
        ConfigToml.guardarMaterias(
            archivoToml = tomlPrueba,
            materias = listOf(
                MateriaGuardada("Cálculo II", "calc", 0xFF007AFF.toInt()),
                MateriaGuardada("Arquitectura de Computadores", "arqui", 0xFFE07A38.toInt()),
            ),
            ocultas = setOf("historia"),
            materiasCortasExtra = mapOf("Arquitectura de Computadores" to "Arquitectura"),
        )

        val recargada = ConfigToml.cargar(tomlPrueba, dirApp, listOf(unidadG))
        assertFalse("archivar debe quedar en false", recargada.archivar)
        assertEquals(cfgConClave.clave, recargada.clave)
        assertEquals("Cálculo II", recargada.materiasAlias["calc"])
        assertEquals("Arquitectura", recargada.materiasCortas["Arquitectura de Computadores"])
        assertTrue("historia" in recargada.materiasOcultas)
        val guardadas = recargada.aMateriasGuardadas()
        assertNotNull(guardadas.firstOrNull { it.nombre == "Cálculo II" && it.colorArgb == 0xFF007AFF.toInt() })
        assertNotNull(guardadas.firstOrNull { it.nombre == "Arquitectura de Computadores" && it.colorArgb == 0xFFE07A38.toInt() })
    }
}
