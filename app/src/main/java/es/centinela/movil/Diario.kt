package es.centinela.movil

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import es.centinela.nucleo.Evento
import es.centinela.nucleo.Tipo
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Registro en almacenamiento "protegido por el dispositivo": se puede escribir antes del primer
 * desbloqueo, que es cuando interesa. Solo guarda horas y tipos de evento, nada personal.
 */
class Diario(ctx: Context) {
    private val ce = ctx.applicationContext
    private val de = ce.createDeviceProtectedStorageContext()
    private val archivo = File(de.filesDir, "registro.jsonl")
    private val ajustes: SharedPreferences = de.getSharedPreferences("vigilancia", Context.MODE_PRIVATE)

    data class Contenido(val eventos: List<Evento>, val ilegibles: Int)

    /** Cambia cuando se apunta algo; sirve para no releer el registro entero. */
    fun marca(): Pair<Long, Long> = archivo.length() to archivo.lastModified()

    fun apuntar(e: Evento) = apuntar(listOf(e))

    fun apuntar(varios: List<Evento>) = synchronized(CERROJO) {
        try {
            val cortada = archivo.length() > 0 && RandomAccessFile(archivo, "r").use {
                it.seek(it.length() - 1)
                it.read() != '\n'.code
            }
            FileOutputStream(archivo, true).use {
                if (cortada) it.write('\n'.code) // media línea de un corte de corriente
                it.write(varios.joinToString("") { e -> e.aLinea() + "\n" }.toByteArray())
                it.fd.sync() // que sobreviva a un corte de corriente
            }
            if (archivo.length() > MAXIMO) recortar()
        } catch (_: IOException) {
            // Sin espacio: no hay dónde apuntarlo.
        }
    }

    fun leer(): Contenido = synchronized(CERROJO) {
        val lineas = try {
            if (archivo.exists()) archivo.readLines().filter { it.isNotBlank() } else emptyList()
        } catch (_: IOException) {
            return Contenido(emptyList(), 1)
        }
        val eventos = lineas.mapNotNull(Evento::deLinea)
        Contenido(eventos, lineas.size - eventos.size)
    }

    /** Borra, pero deja dicho que se borró. */
    fun borrar() = synchronized(CERROJO) {
        archivo.delete()
        apuntar(Evento(System.currentTimeMillis(), Tipo.BORRADO, false))
    }

    private fun recortar() {
        val temporal = File(de.filesDir, "registro.tmp")
        temporal.writeText(archivo.readLines().takeLast(1000).joinToString("\n", postfix = "\n"))
        temporal.renameTo(archivo)
    }

    var activada: Boolean
        get() = ajustes.getBoolean("activada", false)
        set(v) { ajustes.edit().putBoolean("activada", v).commit() }

    /** True entre que el usuario la activa y que el servicio lo apunta. */
    var recienActivada: Boolean
        get() = ajustes.getBoolean("nueva", false)
        set(v) { ajustes.edit().putBoolean("nueva", v).commit() }

    var cuentaArranques: Int?
        get() = ajustes.getInt("arranques", -1).takeIf { it >= 0 }
        set(v) { ajustes.edit().putInt("arranques", v ?: -1).commit() }

    var apagadoLimpio: Boolean
        get() = ajustes.getBoolean("limpio", false)
        set(v) { ajustes.edit().putBoolean("limpio", v).commit() }

    var ultimaSenal: Long?
        get() = ajustes.getLong("senal", -1).takeIf { it >= 0 }
        set(v) { ajustes.edit().putLong("senal", v ?: -1).apply() }

    fun arranquesDelSistema(): Int? = Settings.Global.getInt(ce.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }

    private companion object {
        val CERROJO = Any()
        const val MAXIMO = 512 * 1024L
    }
}
