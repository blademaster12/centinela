package es.centinela.nucleo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    private val h = "a".repeat(64)

    @Test fun buena() = assertEquals(Version(13, "0.1.13", h), Version.leer("""{"codigo":13,"nombre":"0.1.13","sha256":"$h"}"""))

    @Test fun solo_es_nueva_si_el_codigo_sube() {
        val v = Version(13, "0.1.13", h)
        assertEquals(listOf(true, false, false), listOf(12L, 13L, 14L).map(v::esNuevaPara))
    }

    @Test fun rechaza_lo_raro() {
        for (t in listOf(
            "", "<html>", "{}", """{"codigo":0,"nombre":"0.1.0","sha256":"$h"}""",
            """{"codigo":13,"nombre":"../../otro/repo","sha256":"$h"}""", """{"codigo":13,"nombre":"0.1.13/x","sha256":"$h"}""",
            """{"codigo":13,"nombre":"0.1.13\\n","sha256":"$h"}""", """{"codigo":13,"nombre":"0.1.13","sha256":"abc"}""", """{"codigo":13,"nombre":"0.1.13"}""",
        )) assertTrue(t, runCatching { Version.leer(t) }.exceptionOrNull() is IllegalArgumentException)
    }
}
