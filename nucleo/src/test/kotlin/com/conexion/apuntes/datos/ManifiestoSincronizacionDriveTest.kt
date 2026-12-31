package com.conexion.apuntes.datos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifiestoSincronizacionDriveTest {

    @Test
    fun roundTripMateriasJsonPreservaTildesColoresYOcultas() {
        val original = ManifiestoMateriasDrive(
            actualizadoUtc = 1_767_200_000_000L,
            materias = listOf(
                MateriaGuardada("Física II", "fis2", 0xFF007AFF.toInt()),
                MateriaGuardada("Álgebra \"Lineal\"", "alg", null),
            ),
            ocultas = setOf("arqui", "calculo ii", "estadistica y probabilidad"),
            cortasPersonalizadas = mapOf("Física II" to "Física II"),
        )

        val json = ManifiestoSincronizacionDrive.codificarMateriasJson(original)
        val leido = ManifiestoSincronizacionDrive.decodificarMateriasJson(json)
        assertNotNull(leido)
        assertEquals(original.actualizadoUtc, leido!!.actualizadoUtc)
        assertEquals(2, leido.materias.size)
        assertEquals("Física II", leido.materias[0].nombre)
        assertEquals(0xFF007AFF.toInt(), leido.materias[0].colorArgb)
        assertEquals("Álgebra \"Lineal\"", leido.materias[1].nombre)
        assertNull(leido.materias[1].colorArgb)
        assertEquals(original.ocultas, leido.ocultas)
        assertEquals("Física II", leido.cortasPersonalizadas["Física II"])
    }

    @Test
    fun combinarDeduplicaAliasArquiYArquitecturaYOcultaAmbasAlEliminarUna() {
        val baseConCarpetasDuplicadas = listOf(
            "Arqui" to "Arqui",
            "Arquitectura de Computadores" to "Arquitectura de Computadores",
            "Cálculo II" to "calc",
        )
        val visibles = GestorMateriasPuro.combinar(
            base = baseConCarpetasDuplicadas,
            locales = emptyList(),
            ocultas = emptySet(),
        )
        assertEquals("Arqui y Arquitectura deben fusionarse en 1 sola entrada", 2, visibles.size)
        assertTrue(visibles.any { it.nombre == "Arquitectura de Computadores" })

        val trasOcultarArqui = GestorMateriasPuro.combinar(
            base = baseConCarpetasDuplicadas,
            locales = emptyList(),
            ocultas = setOf("arqui"),
        )
        assertEquals("Ocultar 'arqui' debe ocultar también 'Arquitectura de Computadores'", 1, trasOcultarArqui.size)
        assertEquals("Cálculo II", trasOcultarArqui[0].nombre)
    }

    @Test
    fun roundTripEliminadosYBusquedaBajaAplicableRespetaTimestamp() {
        val ahora = 1_767_200_100_000L
        val baja = ManifiestoSincronizacionDrive.crearRegistroBaja(
            docId = "doc_sync_1",
            titulo = "2026-12-31_prueba sync.xopp",
            nombreArchivo = "2026-12-31_prueba sync.xopp",
            materia = "Arqui",
            eliminadoUtc = ahora,
        )
        val man = ManifiestoSincronizacionDrive.registrarBajas(
            actual = ManifiestoEliminadosDrive(),
            nuevas = listOf(baja),
            ahoraMs = ahora,
        )
        val json = ManifiestoSincronizacionDrive.codificarEliminadosJson(man)
        val dec = ManifiestoSincronizacionDrive.decodificarEliminadosJson(json)
        assertNotNull(dec)
        assertEquals(1, dec!!.bajas.size)

        // Coincide por título sin prefijo de fecha aunque el docId en tablet sea distinto
        val hitPorTitulo = ManifiestoSincronizacionDrive.buscarBajaAplicable(
            bajas = dec.bajas,
            docId = "otro_id",
            titulo = "prueba sync",
            materia = "Arquitectura de Computadores",
            modificadoLocalMs = ahora - 60_000L,
        )
        assertNotNull("Debe encontrar baja equivalente por título + alias de materia", hitPorTitulo)

        // Protege apuntes creados/editados DESPUÉS de la eliminación
        val notaPosterior = ManifiestoSincronizacionDrive.buscarBajaAplicable(
            bajas = dec.bajas,
            docId = "otro_id",
            titulo = "prueba sync",
            materia = "Arquitectura de Computadores",
            modificadoLocalMs = ahora + 60_000L,
        )
        assertNull("Un apunte creado después de la baja NO debe borrarse", notaPosterior)
    }
}
