package com.conexion.apuntes.datos

import com.conexion.apuntes.ui.biblioteca.BibliotecaViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CatalogoYRemotoTest {

    @get:Rule
    val carpetaTemp = TemporaryFolder()

    @Test
    fun expresionFts5GeneraPrefijosSegurosSinOperadoresInyectados() {
        assertEquals("\"calcul\"*", BaseDatosApuntes.construirExpresionFts("calcul"))
        assertEquals("\"integ\"* \"improp\"*", BaseDatosApuntes.construirExpresionFts("  integ   improp  "))
        assertEquals("\"árbol\"* \"grafos\"*", BaseDatosApuntes.construirExpresionFts("árbol: \"grafos\"*"))
        assertEquals("", BaseDatosApuntes.construirExpresionFts("   *** :::   "))

        assertEquals("calcul* arbol*", BaseDatosApuntes.construirExpresionFts4("calcul-arbol"))
        assertEquals("risc* v*", BaseDatosApuntes.construirExpresionFts4("RISC-V".lowercase()))
        assertEquals("", BaseDatosApuntes.construirExpresionFts4("---***"))
    }

    @Test
    fun normalizacionSinAcentosToleraTildesYMayusculas() {
        assertEquals("calculo ii arboles", BaseDatosApuntes.normalizarSinAcentos("Cálculo II  Árboles"))
        assertEquals("estadistica y probabilidad", BaseDatosApuntes.normalizarSinAcentos("ESTADÍSTICA y Probabilidad"))
    }

    @Test
    fun sha256YFechaIsoFuncionanCorrectamente() {
        val archivo = File(carpetaTemp.root, "muestra.txt")
        archivo.writeText("hola apuntes", Charsets.UTF_8)
        val hash = RepositorioApuntes.sha256Archivo(archivo)
        assertEquals(64, hash.length)
        assertTrue(hash.all { it in '0'..'9' || it in 'a'..'f' })

        val iso = RepositorioApuntes.fechaIsoDe(1_735_084_800_000L)
        assertTrue(Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(iso))
    }

    @Test
    fun formateoFechaRelativaCubreRangosEsperados() {
        val base = 1_766_600_000_000L
        assertEquals("Ahora", BibliotecaViewModel.formatearFechaRelativa(base - 15_000L, base))
        assertEquals("Hace 12 min", BibliotecaViewModel.formatearFechaRelativa(base - 12 * 60_000L, base))
        assertEquals("Hace 3 h", BibliotecaViewModel.formatearFechaRelativa(base - 3 * 3_600_000L, base))
        assertEquals("Ayer", BibliotecaViewModel.formatearFechaRelativa(base - 26 * 3_600_000L, base))
        assertEquals("Hace 4 días", BibliotecaViewModel.formatearFechaRelativa(base - 4 * 86_400_000L, base))
    }
}
