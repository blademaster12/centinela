package es.centinela.movil

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import es.centinela.nucleo.Cadena
import es.centinela.nucleo.verificarCadena
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.ProviderException
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.UUID

/** Pide al chip de seguridad un certificado que describe cómo arrancó el móvil y lo verifica. */
object Arranque {

    fun comprobar(ctx: Context, revocados: Set<String>?): Cadena {
        val reto = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val alias = "centinela-" + UUID.randomUUID()
        val almacen = try {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        } catch (e: Exception) {
            return Cadena.SinDecidir("No se puede abrir el almacén de claves (${e.javaClass.simpleName}).")
        }
        return try {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(
                    KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .setAttestationChallenge(reto)
                        .build(),
                )
                generateKeyPair()
            }
            val cadena = almacen.getCertificateChain(alias)?.filterIsInstance<X509Certificate>().orEmpty()
            verificarCadena(cadena, reto, raices(ctx), revocados, Date())
        } catch (e: ProviderException) {
            Cadena.SinDecidir("El chip no ha respondido (${e.javaClass.simpleName}). Con internet puede funcionar: algunos móviles piden el certificado a Google.")
        } catch (e: GeneralSecurityException) {
            Cadena.SinDecidir("El chip no ha respondido (${e.javaClass.simpleName}).")
        } catch (e: IOException) {
            Cadena.SinDecidir("No se pueden leer las raíces de Google.")
        } finally {
            try {
                almacen.deleteEntry(alias)
            } catch (_: GeneralSecurityException) {
                // La clave no protege nada: si se queda, no pasa nada.
            }
        }
    }

    private fun raices(ctx: Context): List<ByteArray> {
        val fabrica = CertificateFactory.getInstance("X.509")
        return listOf("raiz1.pem", "raiz2.pem", "raiz3.pem").mapNotNull { n ->
            try {
                ctx.assets.open(n).use { (fabrica.generateCertificate(it) as X509Certificate).publicKey.encoded }
            } catch (_: GeneralSecurityException) {
                null // la tercera usa firma poscuántica, que los Android antiguos no entienden
            } catch (_: RuntimeException) {
                null
            }
        }
    }
}
