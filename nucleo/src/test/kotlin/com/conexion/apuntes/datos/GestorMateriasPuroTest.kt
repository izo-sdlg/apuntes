package com.conexion.apuntes.datos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestorMateriasPuroTest {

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
            MateriaGuardada(nombre = "Cálculo II", corto = "calc", colorArgb = 0xFFC8567D.toInt()),
        )
        val ocultas = setOf(
            GestorMateriasPuro.normalizarClave("Sistemas Organizacionales"),
            GestorMateriasPuro.normalizarClave("sisorg"),
        )

        val combinadas = GestorMateriasPuro.combinar(basePc, locales, ocultas)

        assertEquals(
            listOf(
                "Arquitectura de Computadores",
                "Base de Datos",
                "Cálculo II",
                "Física II",
            ),
            combinadas.map { it.nombre },
        )
        val calc = combinadas.first { it.nombre == "Cálculo II" }
        assertEquals("calc", calc.corto)
        assertEquals(0xFFC8567D.toInt(), calc.colorArgb)
        val fisica = combinadas.first { it.nombre == "Física II" }
        assertEquals("Física II", fisica.corto)
        assertEquals(0xFF007AFF.toInt(), fisica.colorArgb)
    }

    @Test
    fun limpiezaYValidacionDeNombresReservadosYNormalizacionSinTildes() {
        assertEquals("calculo ii", GestorMateriasPuro.normalizarClave("  Cálculo   II "))
        assertEquals("fisica i", GestorMateriasPuro.normalizarClave("FÍSICA I"))
        assertTrue(GestorMateriasPuro.esNombreReservado("Todas"))
        assertTrue(GestorMateriasPuro.esNombreReservado("  Sin clasificar "))
        assertTrue(GestorMateriasPuro.esNombreReservado("   "))
        assertFalse(GestorMateriasPuro.esNombreReservado("Física II"))
        assertEquals("Redes I", GestorMateriasPuro.limpiarNombreMateria("  Redes:/I?  "))
    }

    @Test
    fun editarSoloColorConservaCodigoCortoYRenombrarOcultaAnteriorSinColisiones() {
        val basePc = listOf(
            "Arquitectura de Computadores" to "arqui",
            "Cálculo II" to "calc",
        )
        val soloColor = GestorMateriasPuro.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "Cálculo II",
            nuevoColorArgb = 0xFFC8567D.toInt(),
        )
        assertTrue(soloColor is ResultadoEdicionMateria.Exito)
        val okColor = soloColor as ResultadoEdicionMateria.Exito
        assertFalse(okColor.cambioNombre)
        assertEquals("calc", okColor.materia.corto)
        assertTrue(okColor.ocultasActualizadas.isEmpty())

        val renombrar = GestorMateriasPuro.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "Cálculo Multivariable",
            nuevoColorArgb = 0xFF309C74.toInt(),
        )
        assertTrue(renombrar is ResultadoEdicionMateria.Exito)
        val okRen = renombrar as ResultadoEdicionMateria.Exito
        assertTrue(okRen.cambioNombre)
        assertTrue("calculo ii" in okRen.ocultasActualizadas)
        assertTrue("calc" in okRen.ocultasActualizadas)

        val colision = GestorMateriasPuro.aplicarEdicion(
            base = basePc,
            locales = emptyList(),
            ocultas = emptySet(),
            nombreAnterior = "Cálculo II",
            cortoAnterior = "calc",
            nuevoNombreRaw = "ARQUI",
            nuevoColorArgb = 0xFF007AFF.toInt(),
        )
        assertTrue(colision is ResultadoEdicionMateria.Error)
    }
}
