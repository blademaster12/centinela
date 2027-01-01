package es.centinela.nucleo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistroTest {
    private val t = 1_800_000_000_000L

    @Test fun linea_ida_y_vuelta() {
        val e = Evento(t, Tipo.USB_DATOS, true, "a \"b\"\nc")
        assertEquals(1, e.aLinea().lines().size)
        assertEquals(e, Evento.deLinea(e.aLinea()))
        for (m in listOf("", "{", """{"h":1,"t":"NADA","b":true,"d":""}""", """{"h":1}""")) assertNull(Evento.deLinea(m))
    }

    @Test fun usb_una_entrada_por_conexion() {
        val d = DetectorUsb()
        assertNull(d.cambio(false, t, true, false))
        assertNotNull(d.cambio(true, t, true, false))
        assertNull(d.cambio(true, t + 100, true, false))
        assertNull(d.cambio(false, t + 200, true, false))
        assertNull(d.cambio(true, t + 900, true, false)) // cambio de modo
        assertNull(d.cambio(false, t + 20_000, true, false))
        assertNotNull(d.cambio(true, t + 30_000, true, false))
    }

    @Test fun cable_ya_puesto_al_relanzar() {
        val d = DetectorUsb()
        assertEquals(Tipo.YA_CONECTADO, d.inicial(true, t, true)!!.tipo)
        assertNull(d.cambio(true, t + 10, true, false))
        d.cambio(false, t + 10_000, true, false)
        assertEquals(Tipo.USB_DATOS, d.cambio(true, t + 20_000, true, false)!!.tipo)
        assertNull(DetectorUsb().inicial(false, t, true))
    }

    private fun inicio(antes: Int?, ahora: Int?, limpio: Boolean = false, senal: Long? = t - 600_000, nueva: Boolean = false) =
        eventosDeInicio(nueva, antes, ahora, limpio, t - 1000, t, true, senal)

    @Test fun arranques() {
        fun f(antes: Int?, ahora: Int?, limpio: Boolean = false, senal: Long? = t - 600_000) = inicio(antes, ahora, limpio, senal).map { it.tipo }
        assertEquals(listOf(Tipo.ACTIVADA), inicio(5, 5, nueva = true).map { it.tipo })
        assertEquals(listOf(Tipo.REANUDADA), f(5, 5))
        assertEquals(listOf(Tipo.REANUDADA), f(null, null))
        assertEquals(listOf(Tipo.ARRANQUE), f(5, 6, limpio = true))
        assertEquals(listOf(Tipo.ARRANQUE_BRUSCO), f(5, 6))
        assertEquals(listOf(Tipo.ARRANQUE_DUDOSO), f(5, 6, senal = t - 3 * dia))
        assertEquals(listOf(Tipo.ARRANQUE_DUDOSO), f(5, 6, senal = null))
        assertEquals(listOf(Tipo.ARRANQUES_PERDIDOS, Tipo.ARRANQUE_DUDOSO), f(5, 8, limpio = true))
        assertEquals(listOf(Tipo.ARRANQUES_PERDIDOS, Tipo.ARRANQUE_DUDOSO), f(8, 2))
    }

    private val dia = 86_400_000L
    private val activa = Evento(t - 20 * dia, Tipo.ACTIVADA, false)
    private fun ver(vararg es: Evento, act: Boolean = true, mar: Boolean = true, mal: Int = 0) = evaluarRegistro(es.toList(), act, mar, mal, t)
    private fun List<Resultado>.niveles() = map { it.nivel }

    @Test fun cobertura_completa_es_bien_y_dice_desde_cuando() {
        val r = ver(activa)
        assertEquals(listOf(Nivel.BIEN), r.niveles())
        assertTrue(r[0].detalle.contains(hora(activa.hora)))
    }

    @Test fun sin_cobertura_nunca_es_bien() {
        assertEquals(listOf(Nivel.DESCONOCIDO), ver().niveles())
        assertEquals(listOf(Nivel.DESCONOCIDO), ver(activa.copy(hora = t - 1000)).niveles())
        assertEquals(listOf(Nivel.DESCONOCIDO), ver(activa, act = false).niveles())
        for (caso in listOf(
            arrayOf(activa, Evento(t - 19 * dia, Tipo.DESACTIVADA, false), Evento(t - 1000, Tipo.ACTIVADA, false)),
            arrayOf(activa, Evento(t - 1000, Tipo.REANUDADA, false, desde = t - 19 * dia)),
            arrayOf(activa, Evento(t - 3 * dia, Tipo.BORRADO, false)),
            arrayOf(activa, Evento(5_000, Tipo.USB_DATOS, true)),
        )) assertTrue(caso.last().tipo.name, ver(*caso).none { it.nivel == Nivel.BIEN })
        assertTrue(ver(activa, mar = false).none { it.nivel == Nivel.BIEN })
        assertTrue(ver(activa, mal = 1).none { it.nivel == Nivel.BIEN })
    }

    @Test fun ya_conectado_y_bloqueado_se_ensena() {
        val r = ver(activa, Evento(t - 1000, Tipo.REANUDADA, true, desde = t - 60_000), Evento(t - 900, Tipo.YA_CONECTADO, true, "Datos USB"))
        assertTrue(r.any { it.nivel == Nivel.REVISA && it.detalle.contains("Ya estaba conectado") })
    }

    @Test fun apagado_forzado_y_horas_sin_encender_no_cuadra() {
        val e = inicio(5, 6, senal = t - 8 * 3_600_000L).single()
        assertEquals(Tipo.ARRANQUE_DUDOSO, e.tipo)
        assertTrue(ver(activa, e).any { it.titulo.startsWith("Reinicios que no cuadran") })
    }

    @Test fun arrancar_la_vigilancia_tarde_es_un_hueco() {
        val arranque = t - 9 * 3_600_000L
        for (limpio in listOf(true, false)) {
            val es = eventosDeInicio(false, 5, 6, limpio, arranque, t, true, arranque - 60_000)
            assertEquals(listOf(arranque to t), huecos(es))
            assertTrue(evaluarRegistro(listOf(activa) + es, true, true, 0, t).any { it.titulo.startsWith("Ratos sin vigilar") })
        }
        assertTrue(huecos(eventosDeInicio(false, 5, 6, true, t - 120_000, t, true, t - 180_000)).isEmpty())
        assertEquals(1, huecos(eventosDeInicio(false, 5, 6, true, t - 1_200_000, t, true, t - 1_300_000)).size)
    }

    @Test fun cortes_breves_se_mencionan() {
        val r = ver(activa, Evento(t - 1000, Tipo.REANUDADA, false, desde = t - 6_600_000))
        assertEquals(listOf(Nivel.BIEN), r.niveles())
        assertTrue(r[0].detalle.contains("cortes de menos de 2 horas: 1"))
    }

    @Test fun un_evento_suelto_no_cierra_el_hueco() {
        val es = listOf(Evento(t - 9 * dia, Tipo.DESACTIVADA, false), Evento(t - 9 * dia + 5, Tipo.USB_DATOS, false), Evento(t, Tipo.ACTIVADA, false))
        assertEquals(listOf(t - 9 * dia to t), huecos(es))
    }

    @Test fun reconexion_instantanea_tras_horas_no_duplica() {
        val d = DetectorUsb()
        assertNotNull(d.cambio(true, t, true, false))
        d.cambio(false, t + 600_000, true, false)
        assertNull(d.cambio(true, t + 600_500, true, false))
        d.cambio(false, t + 700_000, true, false)
        assertNotNull(d.cambio(true, t + 700_500, false, false)) // cambió el bloqueo
    }

    @Test fun huecos_con_sus_fechas() {
        assertEquals(
            listOf(1000L * dia to 1003L * dia, 1004L * dia to null),
            huecos(listOf(Evento(1000 * dia, Tipo.DESACTIVADA, false), Evento(1003 * dia, Tipo.ACTIVADA, false), Evento(1004 * dia, Tipo.DESACTIVADA, false))),
        )
        assertTrue(huecos(listOf(Evento(t, Tipo.REANUDADA, false, desde = t - 600_000))).isEmpty())
    }

    @Test fun eventos_importantes() {
        assertEquals(listOf(Nivel.REVISA), ver(activa, Evento(t - 1, Tipo.USB_DATOS, true)).niveles())
        assertEquals(listOf(Nivel.REVISA), ver(activa, Evento(t - 1, Tipo.TECLADO, true)).niveles())
        assertEquals(listOf(Nivel.BIEN), ver(activa, Evento(t - 1, Tipo.USB_DATOS, false)).niveles())
        assertEquals(listOf(Nivel.RIESGO), ver(activa, Evento(t - 1, Tipo.APP_SOSPECHOSA, false)).niveles())
    }

    @Test fun resumen_no_promete_de_mas() {
        fun x(vararg n: Nivel) = resumir(n.map { Resultado(Seccion.APPS, it, "", "") })
        assertEquals(Nivel.RIESGO, x(Nivel.BIEN, Nivel.RIESGO, Nivel.REVISA).nivel)
        assertEquals(Nivel.DESCONOCIDO, x(Nivel.BIEN, Nivel.DESCONOCIDO).nivel)
        assertEquals(Nivel.DESCONOCIDO, x().nivel)
        assertTrue(x(Nivel.RIESGO, Nivel.DESCONOCIDO).frase.contains("Sin poder comprobar: 1"))
    }
}
