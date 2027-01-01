package es.centinela.nucleo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ParchesTest {
    private val hoy = LocalDate.parse("2027-01-01")
    private val informe = Informe.leer(
        """{"vulnerabilities":{
        "2026-09-01":[{"cve_identifiers":["CVE-2026-0001"],"asb_identifiers":["ASB-A-1"],"severity":"high","components":["system"]}],
        "2026-10-05":[{"cve_identifiers":["CVE-2026-0002"],"asb_identifiers":[],"severity":"high","components":["vendor"]}],
        "2026-12-01":[{"cve_identifiers":["CVE-2026-0003","CVE-2026-0004"],"asb_identifiers":[],"severity":"Critical","components":["system","com.google.android.modulemetadata"]}],
        "2026-12-05":[{"cve_identifiers":["CVE-2026-0005"],"asb_identifiers":[],"severity":"high","components":["vendor"]}]},
        "kernel_lts_versions":{"2026-09-01":["5.15.100","6.1.90"],"2026-12-01":["5.15.159","6.1.99"]},"extra":1}""",
    )

    @Test fun al_dia() = assertEquals(Nivel.BIEN, evaluarParche("2026-12-05", informe, hoy).nivel)

    @Test fun un_mes_por_detras_es_revisa() {
        val r = evaluarParche("2026-11-01", informe, hoy)
        assertEquals(Nivel.REVISA, r.nivel)
        assertEquals(
            "Parche instalado: 2026-11-01. Último publicado: 2026-12-01. Fallos del sistema corregidos después de tu parche: 2, críticos: 2. " +
                "Ejemplos: CVE-2026-0003, CVE-2026-0004. Fallos de chips concretos, que solo cuentan si tu móvil los lleva: 1. " +
                "Tu fabricante puede haber arreglado alguno por su cuenta.",
            r.detalle,
        )
    }

    @Test fun muy_atrasado_es_riesgo() {
        val r = evaluarParche("2026-01-05", informe, hoy)
        assertEquals(Nivel.RIESGO, r.nivel)
        assertTrue(r.detalle.contains("al menos"))
    }

    @Test fun el_retraso_se_dice_en_dias_o_meses() {
        assertEquals("Faltan parches desde hace 50 días", evaluarParche("2026-11-01", informe, LocalDate.parse("2027-01-20")).titulo)
        assertEquals("Faltan parches desde hace 4 meses", evaluarParche("2026-08-01", informe, hoy).titulo)
    }

    @Test fun faltan_piezas_no_es_al_dia() {
        val r = evaluarParche("2026-12-01", informe, hoy)
        assertEquals(Nivel.REVISA, r.nivel)
        assertTrue(r.detalle, r.detalle.contains("corregidos después: 1. Solo"))
    }

    @Test fun android_abandonado_nunca_es_bien() {
        val dentroDeUnAno = hoy.plusDays(365)
        assertEquals(Nivel.RIESGO, evaluarParche("2026-12-05", informe, dentroDeUnAno).nivel)
        assertEquals(Nivel.RIESGO, evaluarParche("2027-11-05", informe, dentroDeUnAno).nivel)
        assertEquals(Nivel.DESCONOCIDO, evaluarModulos("2026-12-01", informe, dentroDeUnAno).nivel)
        assertEquals(Nivel.DESCONOCIDO, evaluarKernel("6.1.99", informe, hoy.plusDays(200)).nivel)
    }

    @Test fun sistema_abandonado_aunque_otras_listas_sigan_vivas() {
        for (pieza in listOf("vendor", "com.google.android.modulemetadata")) {
            val i = Informe.leer(
                """{"vulnerabilities":{
                "2024-02-01":[{"cve_identifiers":["CVE-2024-0001"],"asb_identifiers":[],"severity":"high","components":["system"]}],
                "2026-12-01":[{"cve_identifiers":["CVE-2026-0009"],"asb_identifiers":[],"severity":"high","components":["$pieza"]}]},
                "kernel_lts_versions":{"2024-02-01":["6.1.50"]}}""",
            )
            assertEquals(pieza, Nivel.RIESGO, evaluarParche("2024-02-01", i, hoy).nivel)
            assertEquals(Nivel.DESCONOCIDO, evaluarKernel("6.1.99", i, hoy).nivel)
        }
    }

    @Test fun parche_de_mas_de_medio_ano_nunca_es_bien() {
        val i = Informe.leer("""{"vulnerabilities":{"2026-10-01":[{"cve_identifiers":[],"asb_identifiers":[],"severity":"high","components":["system"]}]},"kernel_lts_versions":{}}""")
        assertEquals(Nivel.BIEN, evaluarParche("2026-10-01", i, hoy).nivel)
        assertEquals(Nivel.RIESGO, evaluarParche("2026-10-01", i, hoy.plusDays(100)).nivel)
        assertEquals(Nivel.RIESGO, evaluarParche("2026-06-01", i, hoy).nivel)
    }

    @Test fun sin_informe_nunca_dice_bien() {
        for (f in listOf("2026-12-31", "2026-10-01", "2024-01-01", "", "x", null)) {
            assertFalse("$f", evaluarParche(f, null, hoy).nivel == Nivel.BIEN)
        }
    }

    @Test fun fecha_futura() = assertEquals(Nivel.DESCONOCIDO, evaluarParche("2028-01-01", informe, hoy).nivel)

    @Test fun modulos() {
        assertEquals(Nivel.BIEN, evaluarModulos("2026-12-01S+", informe, hoy).nivel)
        assertEquals(Nivel.REVISA, evaluarModulos("2026-09-01", informe, hoy).nivel)
        assertEquals(Nivel.DESCONOCIDO, evaluarModulos("33", informe, hoy).nivel)
        assertEquals(Nivel.DESCONOCIDO, evaluarModulos("2026-12-01", null, hoy).nivel)
    }

    @Test fun informe_malo() {
        for (t in listOf("", "{}", "[]", """{"vulnerabilities":{},"kernel_lts_versions":{}}""", """{"vulnerabilities":{"ayer":[]},"kernel_lts_versions":{}}""")) {
            assertTrue(t, runCatching { Informe.leer(t) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun kernel() {
        assertEquals(VersionKernel(5, 15, 148), VersionKernel.leer("5.15.148-android13-8-gabc"))
        for (m in listOf(null, "", "hola", "5.15", "5.15.1.2", "99999999999.1.1")) assertNull(VersionKernel.leer(m))
        val r = evaluarKernel("6.1.88-android14", informe, hoy)
        assertEquals(Nivel.REVISA, r.nivel)
        assertTrue(r.detalle.contains("vas 11 por detrás"))
        assertEquals(Nivel.BIEN, evaluarKernel("6.1.99", informe, hoy).nivel)
        assertEquals(Nivel.BIEN, evaluarKernel("6.1.120-android14", informe, hoy).nivel)
        assertEquals(Nivel.DESCONOCIDO, evaluarKernel("6.12.1", informe, hoy).nivel)
        assertEquals(Nivel.DESCONOCIDO, evaluarKernel("6.1.1", null, hoy).nivel)
        assertEquals(Nivel.REVISA, evaluarKernel("5.15.227", informe, hoy).nivel)
        assertEquals(Nivel.BIEN, evaluarKernel("5.15.227", informe, LocalDate.parse("2026-12-01")).nivel)
        assertEquals(Nivel.REVISA, evaluarKernel("4.14.300", null, hoy).nivel)
    }
}
