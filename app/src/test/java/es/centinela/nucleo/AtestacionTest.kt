package es.centinela.nucleo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.Date

/** Cadenas reales de móviles, del repositorio oficial github.com/android/keyattestation. */
class AtestacionTest {
    private val fabrica = CertificateFactory.getInstance("X.509")
    private val raices = listOf("raiz1.pem", "raiz2.pem", "raiz3.pem").map { n ->
        File("src/main/assets/$n").inputStream().use { (fabrica.generateCertificate(it) as X509Certificate).publicKey.encoded }
    }

    private fun cadena(n: String): List<X509Certificate> =
        javaClass.getResourceAsStream("/cadenas/$n")!!.use { fabrica.generateCertificates(it).map { c -> c as X509Certificate } }

    private fun cuando(c: List<X509Certificate>) = Date(c.drop(1).maxOf { it.notBefore.time } + 1000)

    private fun ver(
        c: List<X509Certificate>,
        reto: ByteArray = Atestacion.leer(c[0])!!.reto,
        fecha: Date = cuando(c),
        revocados: Set<String>? = emptySet(),
    ) = verificarCadena(c, reto, raices, revocados, fecha)

    @Test fun moviles_reales_validos() {
        for (n in listOf("caiman_tee.pem", "caiman_sb.pem", "akita_tee.pem", "blueline_tee.pem", "tegu_2026.pem", "sony.pem")) {
            val v = ver(cadena(n))
            assertTrue("$n: $v", v is Cadena.Valida)
        }
    }

    @Test fun lee_los_campos() {
        val a = Atestacion.leer(cadena("caiman_tee.pem")[0])!!
        assertEquals(NivelChip.ENTORNO_SEGURO, a.nivel)
        assertEquals(true, a.bloqueado)
        assertEquals(EstadoArranque.VERIFICADO, a.estado)
        assertEquals(202511L, a.parcheSistema)
        assertEquals(20251105L, a.parcheFabricante)
        assertEquals(NivelChip.CHIP_DEDICADO, Atestacion.leer(cadena("caiman_sb.pem")[0])!!.nivel)
    }

    @Test fun reto_distinto_es_falsa() = assertTrue(ver(cadena("caiman_tee.pem"), reto = ByteArray(32)) is Cadena.Falsa)

    @Test fun hoja_de_otra_cadena_es_falsa() {
        val c = cadena("caiman_tee.pem")
        val mezcla = listOf(cadena("caiman_sb.pem")[0]) + c.drop(1)
        assertTrue(ver(mezcla, fecha = cuando(c)) is Cadena.Falsa)
    }

    @Test fun firma_tocada_es_falsa() {
        val c = cadena("akita_tee.pem")
        val bytes = c[0].encoded
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        val tocada = fabrica.generateCertificate(bytes.inputStream()) as X509Certificate
        assertTrue(ver(listOf(tocada) + c.drop(1)) is Cadena.Falsa)
    }

    @Test fun raiz_desconocida_no_decide() {
        val c = cadena("akita_tee.pem")
        assertTrue(verificarCadena(c, ByteArray(0), emptyList(), emptySet(), cuando(c)) is Cadena.SinDecidir)
        assertTrue(ver(c.dropLast(1)) is Cadena.SinDecidir)
        assertTrue(verificarCadena(emptyList(), ByteArray(0), raices, null, Date()) is Cadena.SinDecidir)
    }

    @Test fun revocado_es_falsa() {
        val c = cadena("akita_tee.pem")
        for (cert in c) {
            val lista = leerRevocados("""{"entries":{"${cert.serialNumber.toString(16).uppercase()}":{"status":"REVOKED"}}}""")
            assertTrue(ver(c, revocados = lista) is Cadena.Falsa)
        }
    }

    @Test fun caducidad() {
        val lejos = Date.from(Instant.parse("2034-01-01T00:00:00Z"))
        assertTrue(ver(cadena("blueline_tee.pem"), fecha = lejos) is Cadena.Valida)
        assertTrue(ver(cadena("caiman_tee.pem"), fecha = lejos) is Cadena.SinDecidir)
        assertTrue(ver(cadena("caiman_tee.pem"), fecha = Date(0)) is Cadena.SinDecidir)
    }

    @Test fun datos_mal_formados_no_revientan() {
        val c = cadena("mal_formada.pem")
        assertTrue(runCatching { Atestacion.leer(c[0]) }.exceptionOrNull() is DerInvalido)
    }

    @Test fun der_basura_solo_lanza_DerInvalido() {
        val azar = java.util.Random(7)
        val bueno = cadena("caiman_tee.pem")[0].getExtensionValue(OID_ATESTACION)
        repeat(20_000) {
            val b = if (it % 2 == 0) ByteArray(azar.nextInt(40)).also(azar::nextBytes) else bueno.copyOf().also { x -> x[azar.nextInt(x.size)] = azar.nextInt().toByte() }
            try {
                recorrer(Der.leerTodo(b), 0)
            } catch (_: DerInvalido) {
            }
        }
    }

    private fun recorrer(d: Der, n: Int) {
        if (d.construido && n < 20) d.hijos().forEach { recorrer(it, n + 1) }
        else if (d.clase == 0 && d.etiqueta == Der.OCTETOS) runCatching { Der.leerTodo(d.octetos()) }.exceptionOrNull()?.let { if (it !is DerInvalido) throw it }
    }

    private fun base(bloqueado: Boolean? = true, estado: EstadoArranque? = EstadoArranque.VERIFICADO, nivel: NivelChip = NivelChip.ENTORNO_SEGURO) =
        Cadena.Valida(Atestacion(nivel, ByteArray(0), bloqueado, estado, byteArrayOf(0, 0xab.toByte()), 202612, 20261205, 20261205))

    @Test fun veredictos() {
        assertEquals(Nivel.BIEN, evaluarArranque(base(), 0).nivel)
        assertEquals(Nivel.DESCONOCIDO, evaluarArranque(base(), null).nivel)
        assertEquals(Nivel.RIESGO, evaluarArranque(base(bloqueado = false), 0).nivel)
        assertEquals(Nivel.RIESGO, evaluarArranque(base(estado = EstadoArranque.SIN_VERIFICAR), 0).nivel)
        assertEquals(Nivel.RIESGO, evaluarArranque(base(estado = EstadoArranque.FALLIDO), 0).nivel)
        val propia = evaluarArranque(base(estado = EstadoArranque.CLAVE_PROPIA), 0)
        assertEquals(Nivel.REVISA, propia.nivel)
        assertTrue(propia.detalle.contains("Clave: 00ab"))
        assertEquals(Nivel.DESCONOCIDO, evaluarArranque(base(nivel = NivelChip.SOFTWARE), 0).nivel)
        assertEquals(Nivel.DESCONOCIDO, evaluarArranque(base(bloqueado = null, estado = null), 0).nivel)
        assertEquals(Nivel.RIESGO, evaluarArranque(Cadena.Falsa("x"), 0).nivel)
    }

    @Test fun lista_de_revocados_vieja_se_dice() = assertTrue(evaluarArranque(base(), 9).detalle.contains("hace 9 días"))

    @Test fun revocado_no_aconseja_borrar() {
        val r = evaluarArranque(Cadena.Falsa("x", revocada = true), 0)
        assertEquals(Nivel.REVISA, r.nivel)
        assertEquals(Clase.SENAL, r.clase)
        assertTrue(r.consejo.contains("no lo arregla"))
    }

    @Test fun parche_firmado() {
        fun n(c: Cadena, f: String = "2026-12-05", rev: Boolean = true) = evaluarParcheFirmado(c, f, rev)?.nivel
        assertEquals(Nivel.BIEN, n(base()))
        assertEquals(Nivel.DESCONOCIDO, n(base(), rev = false))
        assertEquals(Nivel.REVISA, n(base(), "2026-11-05"))
        assertNull(n(Cadena.SinDecidir("x")))
        assertNull(n(base(bloqueado = false)))
        assertNull(n(base(estado = EstadoArranque.SIN_VERIFICAR)))
        val a = base().atestacion
        assertEquals(Nivel.REVISA, n(Cadena.Valida(a.copy(parcheArranque = 20230105))))
        assertEquals(Nivel.REVISA, n(Cadena.Valida(a.copy(parcheFabricante = 202401))))
        assertEquals(Nivel.BIEN, n(Cadena.Valida(a.copy(parcheFabricante = 202607, parcheArranque = null))))
    }
}
