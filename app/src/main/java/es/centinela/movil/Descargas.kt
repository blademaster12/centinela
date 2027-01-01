package es.centinela.movil

import android.content.Context
import android.os.Build
import es.centinela.nucleo.Informe
import es.centinela.nucleo.leerRevocados
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Las dos conexiones del análisis; la otra es la de Actualizador. No envían nada del móvil salvo la IP y el número de versión de Android. */
class Descargas(private val ctx: Context, private val permitirRed: Boolean) {
    data class Dato<T>(val valor: T, val dias: Long)

    fun informe(): Dato<Informe>? = obtener(
        "informe-${Build.VERSION.SDK_INT}.json",
        "https://android-api.osv.dev/v1/android_sdk_${Build.VERSION.SDK_INT}.json",
        Informe::leer,
    )

    fun revocados(): Dato<Set<String>>? = obtener("revocados.json", "https://android.googleapis.com/attestation/status", ::leerRevocados)

    private fun <T> obtener(nombre: String, url: String, leer: (String) -> T): Dato<T>? {
        val copia = File(ctx.noBackupFilesDir, nombre)
        val edad = System.currentTimeMillis() - copia.lastModified()
        if (edad in 0 until DIA) leerCopia(copia, leer)?.let { return Dato(it, 0) }
        if (permitirRed) {
            try {
                val texto = bajar(url)
                val valor = leer(texto) // se valida antes de guardar
                val temporal = File(ctx.noBackupFilesDir, "$nombre.tmp")
                temporal.writeText(texto)
                if (!temporal.renameTo(copia)) temporal.delete()
                return Dato(valor, 0)
            } catch (_: IOException) {
                // sin red: vale una copia de hace pocos días
            } catch (_: IllegalArgumentException) {
                // respuesta inesperada: se ignora
            }
        }
        return if (edad in 0 until 14 * DIA) leerCopia(copia, leer)?.let { Dato(it, edad / DIA) } else null
    }

    private fun <T> leerCopia(f: File, leer: (String) -> T): T? =
        try {
            leer(f.readText())
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun bajar(url: String): String {
        val c = URL(url).openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Mozilla/5.0") // el de serie lleva el modelo del móvil
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val salida = ByteArrayOutputStream()
            val trozo = ByteArray(16 * 1024)
            c.inputStream.use { entrada ->
                while (true) {
                    val n = entrada.read(trozo)
                    if (n < 0) break
                    salida.write(trozo, 0, n)
                    if (salida.size() > MAXIMO) throw IOException("Respuesta demasiado grande")
                }
            }
            return salida.toString("UTF-8")
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        const val DIA = 24L * 3600 * 1000
        const val MAXIMO = 20 * 1024 * 1024
    }
}
