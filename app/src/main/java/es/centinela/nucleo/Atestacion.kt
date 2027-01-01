package es.centinela.nucleo

import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.NoSuchAlgorithmException
import java.security.SignatureException
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.util.Date

const val OID_ATESTACION = "1.3.6.1.4.1.11129.2.1.17"

enum class NivelChip { SOFTWARE, ENTORNO_SEGURO, CHIP_DEDICADO }
enum class EstadoArranque { VERIFICADO, CLAVE_PROPIA, SIN_VERIFICAR, FALLIDO }

data class Atestacion(
    val nivel: NivelChip,
    val reto: ByteArray,
    val bloqueado: Boolean?,
    val estado: EstadoArranque?,
    val claveArranque: ByteArray?,
    val parcheSistema: Long?,
    val parcheFabricante: Long?,
    val parcheArranque: Long?,
) {
    companion object {
        fun leer(cert: X509Certificate): Atestacion? {
            val crudo = cert.getExtensionValue(OID_ATESTACION) ?: return null
            val campos = Der.leerTodo(Der.leerTodo(crudo).octetos()).secuencia()
            if (campos.size < 8) throw DerInvalido("Atestación incompleta")
            // Solo vale la lista que impone el hardware (la 8.ª); la de software la puede escribir el sistema.
            val hardware = HashMap<Int, Der>()
            for (c in campos[7].secuencia()) {
                if (c.clase != Der.CONTEXTO) throw DerInvalido("Etiqueta de autorización inesperada")
                if (hardware.put(c.etiqueta, c) != null) throw DerInvalido("Etiqueta repetida")
            }
            fun unico(t: Int) = hardware[t]?.hijos()?.let { if (it.size == 1) it[0] else throw DerInvalido("Campo $t mal formado") }
            val raiz = unico(704)?.secuencia()
            if (raiz != null && raiz.size < 3) throw DerInvalido("Raíz de confianza incompleta")
            return Atestacion(
                // El nivel efectivo es el más débil entre la atestación y la clave.
                nivel = minOf(nivel(campos[1].entero()), nivel(campos[3].entero())),
                reto = campos[4].octetos(),
                bloqueado = raiz?.get(1)?.booleano(),
                estado = raiz?.get(2)?.entero()?.let {
                    EstadoArranque.entries.getOrNull(it.toInt()) ?: throw DerInvalido("Estado de arranque desconocido")
                },
                claveArranque = raiz?.get(0)?.octetos(),
                parcheSistema = unico(706)?.entero(),
                parcheFabricante = unico(718)?.entero(),
                parcheArranque = unico(719)?.entero(),
            )
        }

        private fun nivel(v: Long) = when (v) {
            0L -> NivelChip.SOFTWARE
            1L -> NivelChip.ENTORNO_SEGURO
            2L -> NivelChip.CHIP_DEDICADO
            else -> throw DerInvalido("Nivel de seguridad desconocido")
        }
    }
}

sealed interface Cadena {
    data class Valida(val atestacion: Atestacion) : Cadena
    data class Falsa(val motivo: String, val revocada: Boolean = false) : Cadena
    /** No hay base para decidir. */
    data class SinDecidir(val motivo: String) : Cadena
}

/**
 * Comprueba que la cadena llega a una raíz de Google, con las reglas del verificador oficial
 * (github.com/android/keyattestation).
 *
 * @param raices claves públicas (SubjectPublicKeyInfo) de las raíces de Google.
 * @param revocados números de serie en hexadecimal, o null si no se pudo descargar la lista.
 */
fun verificarCadena(
    cadena: List<X509Certificate>,
    retoEsperado: ByteArray,
    raices: List<ByteArray>,
    revocados: Set<String>?,
    ahora: Date,
): Cadena {
    if (cadena.size < 2) return Cadena.SinDecidir("El móvil no ha dado una cadena de certificados.")
    val claveFinal = try {
        cadena.last().publicKey.encoded
    } catch (_: RuntimeException) {
        null // Android antiguo que no entiende el tipo de clave
    }
    if (claveFinal == null || raices.none { it.contentEquals(claveFinal) }) {
        return Cadena.SinDecidir("La cadena no termina en una raíz de Google que yo conozca.")
    }
    for (i in cadena.indices) {
        val cert = cadena[i]
        val emisor = cadena[minOf(i + 1, cadena.lastIndex)]
        if (cert.issuerX500Principal != emisor.subjectX500Principal) return Cadena.Falsa("Los certificados no encajan entre sí.")
        try {
            cert.verify(emisor.publicKey)
        } catch (_: NoSuchAlgorithmException) {
            return Cadena.SinDecidir("Este Android no sabe comprobar el tipo de firma del certificado.")
        } catch (_: SignatureException) {
            return Cadena.Falsa("Hay una firma que no es válida.")
        } catch (_: InvalidKeyException) {
            return Cadena.Falsa("Hay una firma que no corresponde a su emisor.")
        } catch (_: CertificateException) {
            return Cadena.SinDecidir("Hay un certificado que no se puede leer.")
        } catch (_: GeneralSecurityException) {
            return Cadena.SinDecidir("No se ha podido comprobar una firma.")
        }
        if (i > 0 && cert.getExtensionValue(OID_ATESTACION) != null) {
            return Cadena.Falsa("Alguien ha alargado la cadena con un certificado falso.")
        }
        if (revocados != null && cert.serialNumber.toString(16).lowercase() in revocados) {
            return Cadena.Falsa("Google ha revocado un certificado del chip de este móvil.", revocada = true)
        }
        // La hoja trae fechas inventadas por el chip: el verificador oficial tampoco las mira.
        if (i > 0) {
            try {
                cert.checkValidity(ahora)
            } catch (_: CertificateNotYetValidException) {
                return Cadena.SinDecidir("Un certificado aún no es válido. Comprueba la fecha del móvil.")
            } catch (_: CertificateExpiredException) {
                // Los de fábrica caducan y no se pueden renovar; Google lo acepta. Los remotos ("Droid CA") no.
                if (cadena.any { "Droid CA" in it.subjectX500Principal.name }) {
                    return Cadena.SinDecidir("Un certificado ha caducado. Conéctate a internet y comprueba la fecha del móvil.")
                }
            }
        }
    }
    val a = try {
        Atestacion.leer(cadena[0])
    } catch (_: DerInvalido) {
        return Cadena.SinDecidir("No entiendo los datos que firma el chip.")
    } ?: return Cadena.SinDecidir("El certificado no trae datos del arranque.")
    if (!a.reto.contentEquals(retoEsperado)) return Cadena.Falsa("La respuesta no es a mi pregunta: puede ser una copia antigua.")
    return Cadena.Valida(a)
}

/** [diasLista]: antigüedad de la lista de revocados, o null si no la hay. */
fun evaluarArranque(c: Cadena, diasLista: Long?): Resultado {
    val listaRevocados = diasLista != null
    fun r(n: Nivel, t: String, d: String, consejo: String = "", clase: Clase = Clase.SENAL) = Resultado(Seccion.ARRANQUE, n, t, d, consejo, clase)
    val a = when (c) {
        is Cadena.Falsa -> return if (c.revocada) {
            r(
                Nivel.REVISA, "Certificado del chip revocado",
                "${c.motivo} Google los retira cuando la clave se filtra. Puede ser un problema del fabricante o un móvil modificado que usa una clave ajena. No puedo fiarme de lo que diga del arranque.",
                "Borrar los datos no lo arregla. Pregunta al fabricante o a quien te lo vendió.",
            )
        } else {
            r(
                Nivel.RIESGO, "La prueba de arranque no es de fiar", "${c.motivo} Pasa en móviles modificados (root) y puede pasar en un sistema manipulado.",
                "Si no lo modificaste tú, no lo uses para nada delicado. No lo restablezcas todavía: borrarías pruebas, y eso no quita un sistema modificado. Pide ayuda a alguien de confianza que sepa de seguridad.",
            )
        }
        is Cadena.SinDecidir -> return r(Nivel.DESCONOCIDO, "Arranque sin comprobar", c.motivo)
        is Cadena.Valida -> c.atestacion
    }
    if (a.nivel == NivelChip.SOFTWARE || a.estado == null || a.bloqueado == null) {
        return r(Nivel.DESCONOCIDO, "Arranque sin comprobar", "La respuesta no viene del chip de seguridad, así que no demuestra nada.")
    }
    val chip = if (a.nivel == NivelChip.CHIP_DEDICADO) "un chip de seguridad dedicado" else "el entorno seguro del procesador"
    val pie = "Lo firma $chip." + when {
        diasLista == null -> " No he podido mirar si el certificado está revocado."
        diasLista > 1 -> " La lista de certificados revocados es de hace $diasLista días."
        else -> ""
    }
    return when {
        !a.bloqueado || a.estado == EstadoArranque.SIN_VERIFICAR -> r(
            Nivel.RIESGO, "Bootloader abierto",
            "Cualquiera con el móvil en la mano puede meterle otro sistema. $pie",
            "Si no lo abriste tú, desconfía del móvil. Cerrarlo borra todos los datos: haz copia antes, y no lo cierres con un sistema modificado porque puede no volver a arrancar.", Clase.PUERTA,
        )
        a.estado == EstadoArranque.FALLIDO -> r(Nivel.RIESGO, "El arranque no pasa la verificación", "El sistema instalado no coincide con el firmado. $pie", "Restaura el sistema oficial del fabricante.")
        a.estado == EstadoArranque.CLAVE_PROPIA -> r(
            Nivel.REVISA, "Sistema distinto al de fábrica",
            "El bootloader está cerrado, pero con la clave de otro sistema. Es lo normal en GrapheneOS. Clave: ${hex(a.claveArranque)}. $pie",
            "Si instalaste tú ese sistema, compara la clave con la que publica su web. Si no, alguien cambió el sistema de tu móvil.",
        )
        else -> r(if (listaRevocados) Nivel.BIEN else Nivel.DESCONOCIDO, if (listaRevocados) "Arranque verificado" else "Arranque verificado, falta mirar revocaciones", "Bootloader cerrado y sistema oficial del fabricante. $pie")
    }
}

/** El chip firma las fechas de parche: si no casan con lo que dice Android, alguien miente. */
fun evaluarParcheFirmado(c: Cadena, declarado: String?, conRevocados: Boolean): Resultado? {
    val a = (c as? Cadena.Valida)?.atestacion ?: return null
    if (a.nivel == NivelChip.SOFTWARE) return null
    // Con el bootloader abierto la fecha la pone quien instaló el sistema: no confirma nada.
    if (a.bloqueado != true || a.estado !in setOf(EstadoArranque.VERIFICADO, EstadoArranque.CLAVE_PROPIA)) return null
    val firmado = a.parcheSistema ?: return null
    val fecha = leerFecha(declarado) ?: return null
    val mes = fecha.year * 100L + fecha.monthValue
    val otros = listOfNotNull(
        a.parcheFabricante?.takeIf { it > 0 }?.let { "fabricante ${fechaChip(it)}" },
        a.parcheArranque?.takeIf { it > 0 }?.let { "arranque y kernel ${fechaChip(it)}" },
    ).joinToString(", ")
    val cola = if (otros.isEmpty()) "" else " Otras partes: $otros."
    val atrasadas = listOfNotNull(a.parcheFabricante, a.parcheArranque).filter { it > 0 && meses(firmado) - meses(it) > 6 }
    return if (firmado == mes && atrasadas.isNotEmpty()) {
        Resultado(
            Seccion.PARCHES, Nivel.REVISA, "Hay partes del móvil con parches viejos",
            "El sistema es de ${fechaChip(firmado)}, pero otras partes van más de seis meses por detrás.$cola",
            "Depende del fabricante. Instala lo que te ofrezca.",
        )
    } else if (firmado == mes && !conRevocados) {
        Resultado(Seccion.PARCHES, Nivel.DESCONOCIDO, "Fecha del parche firmada, sin mirar revocaciones", "Sistema: ${fechaChip(firmado)}.$cola")
    } else if (firmado == mes) {
        Resultado(Seccion.PARCHES, Nivel.BIEN, "El chip confirma la fecha del parche", "Sistema: ${fechaChip(firmado)}.$cola")
    } else {
        Resultado(
            Seccion.PARCHES, Nivel.REVISA, "La fecha del parche no cuadra",
            "Android dice $fecha y el chip firma ${fechaChip(firmado)}.$cola",
            "Reinicia y repite. Si sigue igual y no has modificado el móvil, desconfía.", Clase.SENAL,
        )
    }
}

/** Acepta aaaamm y aaaammdd. */
private fun meses(v: Long): Long = (if (v > 999_999) v / 100 else v).let { it / 100 * 12 + it % 100 }

private fun fechaChip(v: Long): String {
    val s = v.toString()
    return when (s.length) {
        6 -> "${s.take(4)}-${s.drop(4)}"
        8 -> "${s.take(4)}-${s.substring(4, 6)}-${s.drop(6)}"
        else -> s
    }
}

fun hex(b: ByteArray?): String = b?.let { BigInteger(1, it).toString(16).padStart(it.size * 2, '0') } ?: "desconocida"
