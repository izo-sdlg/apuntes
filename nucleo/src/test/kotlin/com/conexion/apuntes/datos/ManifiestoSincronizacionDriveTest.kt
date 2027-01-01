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

    @Test
    fun f5A6ColisionesDriveCalcUnoNoCreanMateriaFantasmaYSeOcultanConSuBase() {
        assertTrue(ManifiestoSincronizacionDrive.esNombreColisionDrive("Calc (1)"))
        assertTrue(ManifiestoSincronizacionDrive.esNombreColisionDrive("Cálculo II (2)"))
        assertTrue(!ManifiestoSincronizacionDrive.esNombreColisionDrive("Cálculo II"))
        assertEquals("Calc", ManifiestoSincronizacionDrive.quitarSufijoColisionDrive("Calc (1)"))
        assertEquals(
            ManifiestoSincronizacionDrive.claveCanonicaMateria("Cálculo II"),
            ManifiestoSincronizacionDrive.claveCanonicaMateria("Calc (1)"),
        )

        val baseConColision = listOf(
            "Calc (1)" to "Calc (1)",
            "Física II" to "fis2",
        )
        val visiblesSinOcultas = GestorMateriasPuro.combinar(
            base = baseConColision,
            locales = emptyList(),
            ocultas = emptySet(),
        )
        assertEquals("Una carpeta de colisión Drive 'Calc (1)' jamás debe mostrarse como materia", 1, visiblesSinOcultas.size)
        assertEquals("Física II", visiblesSinOcultas[0].nombre)

        val visiblesConCalcOculta = GestorMateriasPuro.combinar(
            base = listOf("Calc" to "Calc", "Calc (1)" to "Calc (1)", "Física II" to "fis2"),
            locales = emptyList(),
            ocultas = setOf("calc"),
        )
        assertEquals(1, visiblesConCalcOculta.size)
        assertEquals("Física II", visiblesConCalcOculta[0].nombre)
    }

    @Test
    fun f5A6PropietarioArchivadorJsonYReglaLeaseAntiDobleArchivador() {
        val ahora = 1_767_200_500_000L
        val prop = PropietarioArchivadorDrive(
            equipo = "PC-ESCRITORIO",
            activo = true,
            actualizadoUtc = ahora,
        )
        val json = ManifiestoSincronizacionDrive.codificarPropietarioArchivadorJson(prop)
        val dec = ManifiestoSincronizacionDrive.decodificarPropietarioArchivadorJson(json)
        assertNotNull(dec)
        assertEquals(prop, dec)

        // Mismo equipo -> no está ocupado por otro
        assertTrue(
            !ManifiestoSincronizacionDrive.estaArchivadorOcupadoPorOtro(dec, "pc-escritorio", ahora + 10_000L),
        )
        // Otro equipo con lease vigente -> ocupado
        assertTrue(
            ManifiestoSincronizacionDrive.estaArchivadorOcupadoPorOtro(dec, "LAPTOP-IDEAPAD", ahora + 60_000L),
        )
        // Otro equipo cuando expiró TTL -> libre para retomar
        assertTrue(
            !ManifiestoSincronizacionDrive.estaArchivadorOcupadoPorOtro(
                dec,
                "LAPTOP-IDEAPAD",
                ahora + ManifiestoSincronizacionDrive.TTL_LEASE_ARCHIVADOR_MS + 1_000L,
            ),
        )
        // Otro equipo cuando el dueño anterior cerró limpiamente (activo=false) -> libre
        val inactivo = prop.copy(activo = false)
        assertTrue(
            !ManifiestoSincronizacionDrive.estaArchivadorOcupadoPorOtro(inactivo, "LAPTOP-IDEAPAD", ahora + 5_000L),
        )
        assertTrue(ManifiestoSincronizacionDrive.perteneceArchivadorAOtroEquipo(prop, "LAPTOP-IDEAPAD"))
        assertTrue(!ManifiestoSincronizacionDrive.perteneceArchivadorAOtroEquipo(prop, "PC-ESCRITORIO"))
    }
}
