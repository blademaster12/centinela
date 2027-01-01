package es.centinela.nucleo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class AppsTest {
    private val ind = Indicadores.leer(File("src/main/assets/indicadores.json").readText())
    private val hoy = ind.fecha.plusDays(5)
    private val relleno = (1..6).map { AppInstalada("com.ejemplo.a$it", "A$it", instalador = "com.android.vending") }
    private fun ver(vararg a: AppInstalada, dia: LocalDate = hoy) = evaluarApps(relleno + a, ind, dia, "es.centinela.movil")

    @Test fun listas_reales() {
        assertTrue(ind.paquetes.size > 500 && ind.certificados.size > 400)
        assertEquals("forense", ind.paquetes["com.client.appA"]!!.tipo)
        assertEquals("espia", ind.paquetes["com.serv.services"]!!.tipo)
        assertEquals("control", ind.paquetes["com.wondershare.famisafe"]!!.tipo)
        assertTrue(ind.certificados.keys.all { it == it.lowercase() })
    }

    @Test fun limpio() {
        val r = ver()
        assertEquals(listOf(Nivel.BIEN), r.map { it.nivel })
        assertFalse(r[0].titulo.contains("limpio"))
    }

    @Test fun cellebrite() = assertEquals(Nivel.RIESGO, ver(AppInstalada("com.client.appA", "x"))[0].nivel)

    @Test fun firma_conocida_con_otro_nombre() {
        val r = ver(AppInstalada("com.inocente", "Linterna", instalador = "com.android.vending", firmas = setOf(ind.certificados.keys.first())))
        assertTrue(r[0].detalle.contains("por firma"))
        assertFalse(r.any { it.titulo.startsWith("Sin coincidencias") })
    }

    @Test fun control_parental_no_es_riesgo() = assertEquals(Nivel.REVISA, ver(AppInstalada("com.wondershare.famisafe", "F"))[0].nivel)

    @Test fun nombre_en_app_de_sistema_no_es_riesgo() = assertEquals(Nivel.REVISA, ver(AppInstalada("com.serv.services", "S", deSistema = true))[0].nivel)

    @Test fun fuera_de_tienda() {
        val mic = setOf("android.permission.RECORD_AUDIO", "android.permission.READ_SMS")
        assertEquals(Nivel.RIESGO, ver(AppInstalada("a.b", "X", accesibilidad = true, permisos = mic))[0].nivel)
        assertEquals(Nivel.RIESGO, ver(AppInstalada("a.b", "X", administrador = true, conIcono = false))[0].nivel)
        assertEquals(Nivel.REVISA, ver(AppInstalada("a.b", "X", accesibilidad = true))[0].nivel)
        assertEquals(Nivel.REVISA, ver(AppInstalada("a.b", "X", conIcono = false, permisos = mic))[0].nivel)
        assertEquals(Nivel.BIEN, ver(AppInstalada("a.b", "X"))[0].nivel)
    }

    @Test fun instalada_por_el_fabricante() {
        val permisos = setOf("android.permission.READ_CALL_LOG", "android.permission.READ_CONTACTS")
        fun app(quien: String, delMovil: Boolean) = AppInstalada("a.b", "Reloj", instalador = quien, instaladorDelMovil = delMovil, leeNotificaciones = true, permisos = permisos, conIcono = false)
        assertFalse(ver(app("com.samsung.android.app.watchmanager", true)).any { it.nivel == Nivel.RIESGO })
        assertEquals(Nivel.RIESGO, ver(app("com.android.shell", true))[0].nivel)
        assertEquals(Nivel.RIESGO, ver(app("com.google.android.packageinstaller", true))[0].nivel)
        assertEquals(Nivel.RIESGO, ver(app("com.raro", false))[0].nivel)
    }

    @Test fun de_tienda_con_accesibilidad_se_agrupa() {
        val r = ver(AppInstalada("a.b", "Claves", instalador = "com.android.vending", accesibilidad = true))
        assertEquals(1, r.count { it.nivel == Nivel.REVISA })
    }

    @Test fun listas_viejas_y_sin_apps() {
        assertTrue(ver(dia = ind.fecha.plusDays(91)).any { it.titulo.contains("antiguas") })
        assertEquals(Nivel.DESCONOCIDO, evaluarApps(emptyList(), ind, hoy, "x")[0].nivel)
    }

    @Test fun permisos_por_acceso() {
        val mic = setOf("android.permission.RECORD_AUDIO")
        val ubi = setOf("android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION")
        val apps = listOf(
            AppInstalada("s", "Teléfono", deSistema = true, permisos = mic),
            AppInstalada("t", "Mensajería", instalador = "com.android.vending", permisos = mic + ubi),
            AppInstalada("f", "Linterna", permisos = mic),
            AppInstalada("yo", "Centinela", permisos = mic),
            AppInstalada("a", "Lector", instalador = "com.android.vending", accesibilidad = true),
        )
        assertEquals(listOf("f", "t", "s"), conAcceso(apps, Acceso.MICROFONO, "yo").map { it.paquete })
        assertEquals("Fuera de tienda", conAcceso(apps, Acceso.MICROFONO, "yo")[0].nota)
        assertEquals("De tienda, ubicación aproximada, también en segundo plano", conAcceso(apps, Acceso.UBICACION, "yo").single().nota)
        assertEquals("a", conAcceso(apps, Acceso.PANTALLA, "yo").single().paquete)
        assertEquals("Ninguna app tuya lee tus SMS", tituloAcceso(Acceso.MENSAJES, 0))
        assertEquals("2 apps tuyas pueden oírte", tituloAcceso(Acceso.MICROFONO, 2))
    }
}
