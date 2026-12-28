package com.conexion.apuntes.datos

import com.conexion.apuntes.ui.tema.ColoresMaterias
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestorMateriasTest {

    @Test
    fun combinarAgregaLocalesConColorYOcultaEliminadasInmuneAPc() {
        val basePc = listOf(
            "Arquitectura de Computadores" to "arqui",
            "Cálculo II" to "calc",
            "Sistemas Organizacionales" to "sisorg",
        )
        val locales = listOf(
            MateriaGuardada(nombre = "Física II", corto = "Física II", colorArgb = 0xFF007AFF.toInt()),
            MateriaGuardada(nombre = "Base de Datos", corto = "Base de Datos", colorArgb = 0xFF309C74.toInt()),
            // Personalización de color sobre una materia que ya viene de la PC
            MateriaGuardada(nombre = "Cálculo II", corto = "calc", colorArgb = 0xFFC8567D.toInt()),
        )
        // Usuario eliminó "Sistemas Organizacionales" (con alias "sisorg")
        val ocultas = setOf(
            GestorMaterias.normalizarClave("Sistemas Organizacionales"),
            GestorMaterias.normalizarClave("sisorg"),
        )

        val combinadas = GestorMaterias.combinar(basePc, locales, ocultas)

        // Orden alfabético en español (sin Sistemas Organizacionales)
        assertEquals(
            listOf(
                "Arquitectura de Computadores",
                "Base de Datos",
                "Cálculo II",
                "Física II",
            ),
            combinadas.map { it.nombre },
        )
        // Conserva alias PC para Cálculo II pero aplica color personalizado
        val calc = combinadas.first { it.nombre == "Cálculo II" }
        assertEquals("calc", calc.corto)
        assertEquals(0xFFC8567D.toInt(), calc.colorArgb)
        // Materias nuevas usan nombre limpio como corto para carpetas legibles en PC/Drive
        val fisica = combinadas.first { it.nombre == "Física II" }
        assertEquals("Física II", fisica.corto)
        assertEquals(0xFF007AFF.toInt(), fisica.colorArgb)
    }

    @Test
    fun limpiezaYValidacionDeNombresReservadosYNormalizacionSinTildes() {
        assertEquals("calculo ii", GestorMaterias.normalizarClave("  Cálculo   II "))
        assertEquals("fisica i", GestorMaterias.normalizarClave("FÍSICA I"))
        assertTrue(GestorMaterias.esNombreReservado("Todas"))
        assertTrue(GestorMaterias.esNombreReservado("  Sin clasificar "))
        assertTrue(GestorMaterias.esNombreReservado("   "))
        assertFalse(GestorMaterias.esNombreReservado("Física II"))
        assertEquals("Redes I", GestorMaterias.limpiarNombreMateria("  Redes:/I?  "))
    }

    @Test
    fun editarSoloColorDeMateriaFabricaConservaCodigoCortoYNoOculta() {
        val basePc = listOf(
            "Arquitectura de Computadores" to "arqui",
            "Cálculo II" to "calc",
        )
        val res = GestorMaterias.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "Cálculo II",
            nuevoColorArgb = 0xFFC8567D.toInt(),
        )

        assertTrue(res is ResultadoEdicionMateria.Exito)
        val ok = res as ResultadoEdicionMateria.Exito
        assertFalse(ok.cambioNombre)
        assertEquals("Cálculo II", ok.materia.nombre)
        assertEquals("calc", ok.materia.corto)
        assertEquals(0xFFC8567D.toInt(), ok.materia.colorArgb)
        assertTrue(ok.ocultasActualizadas.isEmpty())

        val combinadas = GestorMaterias.combinar(basePc, ok.localesActualizadas, ok.ocultasActualizadas)
        val calc = combinadas.first { it.nombre == "Cálculo II" }
        assertEquals("calc", calc.corto)
        assertEquals(0xFFC8567D.toInt(), calc.colorArgb)
    }

    @Test
    fun renombrarMateriaDeFabricaOcultaNombreYAliasAnteriorInmuneAPc() {
        val basePc = listOf(
            "Arquitectura de Computadores" to "arqui",
            "Cálculo II" to "calc",
        )
        val res = GestorMaterias.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "Cálculo Multivariable",
            nuevoColorArgb = 0xFF309C74.toInt(),
        )

        assertTrue(res is ResultadoEdicionMateria.Exito)
        val ok = res as ResultadoEdicionMateria.Exito
        assertTrue(ok.cambioNombre)
        assertEquals("Cálculo Multivariable", ok.materia.nombre)
        assertEquals("Cálculo Multivariable", ok.materia.corto)
        assertEquals(0xFF309C74.toInt(), ok.materia.colorArgb)
        assertTrue("calculo ii" in ok.ocultasActualizadas)
        assertTrue("calc" in ok.ocultasActualizadas)

        // Simular reconexión con PC (/api/materias) que sigue enviando ("Cálculo II", "calc")
        val trasReconectarPc = GestorMaterias.combinar(
            base = basePc,
            locales = ok.localesActualizadas,
            ocultas = ok.ocultasActualizadas,
        )
        assertEquals(
            listOf("Arquitectura de Computadores", "Cálculo Multivariable"),
            trasReconectarPc.map { it.nombre },
        )
        assertEquals(0xFF309C74.toInt(), trasReconectarPc.first { it.nombre == "Cálculo Multivariable" }.colorArgb)
    }

    @Test
    fun renombrarMateriaPersonalizadaYDesocultarNombreOcultoPreviamente() {
        val locales = listOf(
            MateriaGuardada(nombre = "Física II", corto = "Física II", colorArgb = 0xFF007AFF.toInt()),
        )
        val ocultas = setOf(GestorMaterias.normalizarClave("Química General"))

        val res = GestorMaterias.aplicarEdicion(
            base = emptyList(),
            locales = locales,
            ocultas = ocultas,
            nombreAnterior = "Física II",
            cortoAnterior = "Física II",
            nuevoNombreRaw = "Química General",
            nuevoColorArgb = 0xFFD65A4F.toInt(),
        )

        assertTrue(res is ResultadoEdicionMateria.Exito)
        val ok = res as ResultadoEdicionMateria.Exito
        assertTrue(ok.cambioNombre)
        assertTrue("fisica ii" in ok.ocultasActualizadas)
        assertFalse("quimica general" in ok.ocultasActualizadas)

        val combinadas = GestorMaterias.combinar(
            base = listOf("Física II" to "Física II"),
            locales = ok.localesActualizadas,
            ocultas = ok.ocultasActualizadas,
        )
        assertEquals(listOf("Química General"), combinadas.map { it.nombre })
        assertEquals(0xFFD65A4F.toInt(), combinadas.first().colorArgb)
    }

    @Test
    fun renombrarMateriaAPropioAliasCortoNoSeAutoOcultaNiResucitaNombreViejo() {
        val basePc = listOf("Arquitectura de Computadores" to "arqui")
        val res = GestorMaterias.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Arquitectura de Computadores",
            cortoAnterior = "arqui",
            nuevoNombreRaw = "Arqui",
            nuevoColorArgb = 0xFF4B8FA3.toInt(),
        )

        assertTrue(res is ResultadoEdicionMateria.Exito)
        val ok = res as ResultadoEdicionMateria.Exito
        assertTrue("arquitectura de computadores" in ok.ocultasActualizadas)
        assertFalse("arqui" in ok.ocultasActualizadas)

        val combinadas = GestorMaterias.combinar(basePc, ok.localesActualizadas, ok.ocultasActualizadas)
        assertEquals(listOf("Arqui"), combinadas.map { it.nombre })
        assertEquals("Arqui", ColoresMaterias.etiquetaCorta("Arqui", "Arqui"))
        assertEquals("Arquitectura", ColoresMaterias.etiquetaCorta("Arquitectura de Computadores", "arqui"))
    }

    @Test
    fun editarRechazaNombresReservadosVaciosYColisionesConOtrasMaterias() {
        val basePc = listOf(
            "Arquitectura de Computadores" to "arqui",
            "Cálculo II" to "calc",
        )

        val vacio = GestorMaterias.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "   ",
            nuevoColorArgb = 0xFF007AFF.toInt(),
        )
        assertTrue(vacio is ResultadoEdicionMateria.Error)

        val reservadoTodas = GestorMaterias.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "Todas",
            nuevoColorArgb = 0xFF007AFF.toInt(),
        )
        assertTrue(reservadoTodas is ResultadoEdicionMateria.Error)

        val reservadoSinClasificar = GestorMaterias.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "  Sin   clasificar ",
            nuevoColorArgb = 0xFF007AFF.toInt(),
        )
        assertTrue(reservadoSinClasificar is ResultadoEdicionMateria.Error)

        val colisionNombre = GestorMaterias.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "arquitectura de computadores",
            nuevoColorArgb = 0xFF007AFF.toInt(),
        )
        assertTrue(colisionNombre is ResultadoEdicionMateria.Error)

        val colisionAlias = GestorMaterias.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "ARQUI",
            nuevoColorArgb = 0xFF007AFF.toInt(),
        )
        assertTrue(colisionAlias is ResultadoEdicionMateria.Error)

        // Ajustar solo mayúsculas/tildes sobre la misma materia SÍ se permite y conserva `corto`
        val soloTilde = GestorMaterias.aplicarEdicion(
            base = listOf("Calculo II" to "calc"),
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Calculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "Cálculo II",
            nuevoColorArgb = 0xFF7D63D9.toInt(),
        )
        assertTrue(soloTilde is ResultadoEdicionMateria.Exito)
        val okTilde = soloTilde as ResultadoEdicionMateria.Exito
        assertEquals("Cálculo II", okTilde.materia.nombre)
        assertEquals("calc", okTilde.materia.corto)
        assertTrue(okTilde.ocultasActualizadas.isEmpty())
    }
}
