package es.centinela.nucleo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun era_yo_quita_el_aviso_y_no_fui_yo_lo_sube() {
        val cable = Evento(t - 5 * dia, Tipo.USB_DATOS, true)
        val teclado = Evento(t - 5 * dia, Tipo.TECLADO, true, "«K»")
        assertEquals(listOf(teclado, cable), pendientes(listOf(activa, cable, teclado), t))
        val si = contestar(cable, true, t - 10)
        assertEquals(listOf(teclado), pendientes(listOf(activa, cable, teclado, si), t))
        val visto = ver(activa, cable, si)
        assertEquals(listOf(Nivel.BIEN, Nivel.BIEN), visto.niveles())
        assertTrue(visto.any { it.titulo == "Conexiones que diste por tuyas: 1" && it.detalle.contains("Contestado el") })
        assertEquals(emptyList<Evento>(), alertas(listOf(activa, cable, si), t))
        val no = contestar(cable, false, t - 5)
        val r = ver(activa, cable, si, no)
        assertEquals(listOf(Nivel.RIESGO), r.niveles())
        assertTrue(r[0].titulo.contains("no reconoces"))
        assertEquals(listOf(cable), alertas(listOf(activa, cable, si, no), t))
        // Quien cambie un no por un sí deja rastro.
        assertTrue(Nivel.REVISA in ver(activa, cable, no, contestar(cable, true, t - 1)).niveles())
        assertEquals(Evento.deLinea(si.aLinea()), si)
    }

    @Test fun una_app_de_control_no_es_una_intrusion() {
        val control = Evento(t - dia, Tipo.APP_CONTROL, false, "com.x (Familia)")
        assertEquals(listOf(Nivel.REVISA), ver(activa, control).niveles())
        assertEquals(listOf(control), alertas(listOf(activa, control), t))
    }

    @Test fun contestar_no_inventa_cortes() {
        val cable = Evento(t - 5 * dia, Tipo.USB_DATOS, true)
        assertTrue(huecos(listOf(activa, cable, contestar(cable, true, t))).isEmpty())
        assertFalse(describir(contestar(cable, true, t)).contains("Última señal"))
    }

    @Test fun titulo_del_resultado() {
        assertEquals("Estas dos capas están abiertas", tituloResultado(listOf(de(Seccion.PARCHES, Nivel.RIESGO), de(Seccion.AJUSTES, Nivel.RIESGO), de(Seccion.AJUSTES, Nivel.RIESGO))))
        assertEquals("Esta capa está abierta", tituloResultado(listOf(de(Seccion.PARCHES, Nivel.RIESGO))))
        assertEquals("Puede que alguien haya entrado", tituloResultado(listOf(de(Seccion.PARCHES, Nivel.RIESGO), de(Seccion.APPS, Nivel.RIESGO))))
        assertEquals("Hay cosas que revisar y otras que no he podido mirar", tituloResultado(listOf(de(Seccion.APPS, Nivel.DESCONOCIDO), de(Seccion.AJUSTES, Nivel.REVISA))))
        assertEquals("Hay partes que no he podido mirar", tituloResultado(listOf(de(Seccion.APPS, Nivel.DESCONOCIDO))))
        assertEquals(Nivel.RIESGO, listOf(de(Seccion.APPS, Nivel.BIEN), de(Seccion.APPS, Nivel.RIESGO)).peorDe(Seccion.APPS)!!.nivel)
        assertNull(listOf(de(Seccion.APPS, Nivel.BIEN)).peorDe(Seccion.KERNEL))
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

    private fun de(s: Seccion, n: Nivel) = Resultado(s, n, "", "")

    @Test fun resumen_separa_senales_de_puertas() {
        // El primer informe real: nubia con depuración, AdGuard y parches viejos.
        val real = resumir(
            listOf(
                de(Seccion.PARCHES, Nivel.RIESGO), de(Seccion.PARCHES, Nivel.REVISA), de(Seccion.KERNEL, Nivel.REVISA), de(Seccion.ARRANQUE, Nivel.BIEN),
                de(Seccion.AJUSTES, Nivel.RIESGO), de(Seccion.APPS, Nivel.BIEN), de(Seccion.REGISTRO, Nivel.DESCONOCIDO),
            ),
        )
        assertEquals(Nivel.RIESGO, real.nivel)
        assertEquals("Hay puertas abiertas. Sin señales de intrusión en apps ni arranque.", real.corta)
        assertEquals("No veo señales de intrusión en las apps ni en el arranque. Puertas abiertas que conviene cerrar: 2. Cosas que revisar: 2. Sin poder comprobar: 1.", real.frase)
    }

    @Test fun resumen_no_descarta_intrusos_sin_haber_mirado() {
        val puerta = de(Seccion.AJUSTES, Nivel.RIESGO)
        for (caso in listOf(
            listOf(puerta),
            listOf(puerta, de(Seccion.APPS, Nivel.BIEN)),
            listOf(puerta, de(Seccion.APPS, Nivel.BIEN), de(Seccion.ARRANQUE, Nivel.DESCONOCIDO)),
            listOf(puerta, de(Seccion.APPS, Nivel.BIEN), de(Seccion.ARRANQUE, Nivel.BIEN), de(Seccion.REGISTRO, Nivel.REVISA)),
            listOf(puerta, de(Seccion.APPS, Nivel.RIESGO), de(Seccion.ARRANQUE, Nivel.BIEN)),
        )) {
            val r = resumir(caso)
            assertFalse(r.frase, r.frase.contains("No veo"))
            assertFalse(r.corta, r.corta.contains("Sin señales"))
        }
    }

    @Test fun certificados() {
        val adguard = "CN=AdGuard Personal CA,O=AdGuard,C=EN"
        assertEquals(listOf(Nivel.BIEN), evaluarCertificados(emptyList()) { true }.map { it.nivel })
        assertEquals(listOf(Nivel.REVISA), evaluarCertificados(listOf(adguard)) { it == "com.adguard.android" }.map { it.nivel })
        assertEquals(listOf(Nivel.RIESGO), evaluarCertificados(listOf(adguard)) { false }.map { it.nivel })
        assertEquals(listOf(Nivel.RIESGO, Nivel.REVISA), evaluarCertificados(listOf(adguard, "CN=Raro")) { true }.map { it.nivel })
        assertEquals(listOf(Nivel.RIESGO), evaluarCertificados(listOf("CN=Falso,OU=AdGuard Personal CA")) { true }.map { it.nivel })
        assertEquals(listOf(Nivel.REVISA), evaluarCertificados(listOf(adguard, "CN=AdGuard Intermediate CA,O=AdGuard")) { true }.map { it.nivel })
        val repetido = evaluarCertificados(listOf(adguard, adguard)) { true }.single()
        assertEquals(Nivel.RIESGO, repetido.nivel)
        assertEquals(Clase.SENAL, repetido.clase)
        val intermedio = "CN=AdGuard Intermediate CA,O=AdGuard"
        assertEquals("Certificados de AdGuard: 3, con nombres repetidos", evaluarCertificados(listOf(adguard, intermedio, intermedio)) { true }.single().titulo)
        val solo = evaluarCertificados(listOf(adguard)) { true }.single()
        val ambos = evaluarCertificados(listOf(adguard, intermedio)) { true }.single()
        assertFalse(solo.detalle.contains("Intermediate") || solo.consejo.contains("root"))
        assertTrue(ambos.titulo.endsWith(": 2") && ambos.detalle.contains("Intermediate") && ambos.consejo.contains("root"))
    }

    private val bienTodo = listOf(de(Seccion.APPS, Nivel.BIEN), de(Seccion.ARRANQUE, Nivel.BIEN))

    @Test fun certificado_desconocido_o_parche_que_no_cuadra_no_se_tranquiliza() {
        val raro = evaluarCertificados(listOf("CN=Evil Proxy")) { false }
        assertEquals("Hay posibles señales de intrusión. Míralas.", resumir(bienTodo + raro).corta)
        val a = Atestacion(NivelChip.ENTORNO_SEGURO, ByteArray(0), true, EstadoArranque.VERIFICADO, null, 202501, null, null)
        val noCuadra = evaluarParcheFirmado(Cadena.Valida(a), "2026-12-01", true)!!
        assertFalse(resumir(bienTodo + noCuadra).frase.contains("No veo"))
        assertEquals("Hay puertas abiertas y cosas por aclarar.", resumir(bienTodo + noCuadra + de(Seccion.AJUSTES, Nivel.RIESGO)).corta)
    }

    @Test fun certificado_revocado_es_duda_y_no_tranquiliza() {
        val r = resumir(listOf(de(Seccion.APPS, Nivel.BIEN), evaluarArranque(Cadena.Falsa("x", revocada = true), 0)))
        assertEquals("Cosas que revisar: 1.", r.frase)
        assertEquals(Nivel.REVISA, r.nivel)
    }

    @Test fun bootloader_abierto_es_puerta_pero_no_tranquiliza() {
        val a = Atestacion(NivelChip.ENTORNO_SEGURO, ByteArray(0), false, EstadoArranque.SIN_VERIFICAR, null, null, null, null)
        val r = resumir(listOf(de(Seccion.APPS, Nivel.BIEN), evaluarArranque(Cadena.Valida(a), 0)))
        assertEquals(Nivel.RIESGO, r.nivel)
        assertEquals("Hay puertas abiertas y cosas por aclarar.", r.corta)
        assertEquals("Hay posibles señales de intrusión. Míralas.", resumir(listOf(evaluarArranque(Cadena.Falsa("x"), 0))).corta)
    }

    @Test fun frases_cortas() {
        assertEquals("No he encontrado indicios de problemas.", resumir(bienTodo).corta)
        assertEquals("Hay cosas que revisar.", resumir(bienTodo + de(Seccion.KERNEL, Nivel.REVISA)).corta)
        assertEquals("Sin indicios en lo que he podido mirar. Falta algo por comprobar.", resumir(bienTodo + de(Seccion.KERNEL, Nivel.DESCONOCIDO)).corta)
        assertEquals("Me falta por comprobar parte de lo principal.", resumir(listOf(de(Seccion.APPS, Nivel.BIEN), de(Seccion.ARRANQUE, Nivel.DESCONOCIDO))).corta)
        assertEquals("No he podido comprobar lo principal.", resumir(Seccion.entries.map { de(it, Nivel.DESCONOCIDO) }).corta)
    }
}
