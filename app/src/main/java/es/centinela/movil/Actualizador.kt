package es.centinela.movil

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import es.centinela.nucleo.Version
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Busca, descarga e instala la última versión publicada en GitHub. La lanza el botón o, una vez al día, [Buscador].
 * La garantía de fondo es la firma: Android no instala encima nada que no esté firmado con la misma clave.
 */
object Actualizador {
    private const val PUBLICADAS = "https://github.com/blademaster12/centinela/releases"
    private const val MAXIMO_APK = 50 * 1024 * 1024
    private const val MAXIMO_FICHA = 4 * 1024

    /** Solo se tocan en el hilo principal. */
    var enCurso = false
        private set
    var mensaje = ""
        private set
    /** Porcentaje descargado, o null si no se está descargando. */
    var progreso: Int? = null
        private set
    var alCambiar: (() -> Unit)? = null

    @Volatile
    private var cancelada = false

    /** Cosas que solo puede abrir una pantalla visible: Android bloquea abrirlas desde segundo plano. */
    private var ventana: Intent? = null
    private var faltaPermiso = false
    private var horaMensaje = 0L

    fun tomarVentana(): Intent? = ventana.also { ventana = null }
    fun tomarFaltaPermiso(): Boolean = faltaPermiso.also { faltaPermiso = false }

    /** Un resultado de hace rato ya no vale: puede haber salido otra versión. */
    fun olvidarSiEsViejo() {
        if (!enCurso && ventana == null && SystemClock.elapsedRealtime() - horaMensaje > 60_000) mensaje = ""
    }

    private val principal = Handler(Looper.getMainLooper())

    /** [repetir]: merece la pena volver a intentarlo pronto. */
    private class Parar(mensaje: String, val repetir: Boolean = false, val fallo: Boolean = false) : Exception(mensaje)

    fun decir(texto: String, sigue: Boolean) {
        principal.post {
            mensaje = texto
            enCurso = sigue
            progreso = null
            horaMensaje = SystemClock.elapsedRealtime()
            alCambiar?.invoke()
        }
    }

    fun pedirVentana(i: Intent) {
        principal.post {
            ventana = i
            alCambiar?.invoke()
        }
    }

    /**
     * [sola]: sin nadie delante. No abre ventanas, avisa con una notificación si hace falta y no instala con la app a la vista.
     * Devuelve false si ya había otra en marcha. [alAcabar] recibe si conviene repetir pronto.
     */
    fun lanzar(ctx: Context, sola: Boolean = false, alAcabar: (Boolean) -> Unit = {}): Boolean {
        if (enCurso) return false
        enCurso = true
        ventana = null
        cancelada = false
        mensaje = "Buscando en GitHub…"
        alCambiar?.invoke()
        thread(name = "actualizar") {
            var repetir = false
            try {
                buscar(ctx, sola)
            } catch (e: Parar) {
                repetir = e.repetir
                decir(e.message.orEmpty(), false)
            } catch (_: IOException) {
                repetir = true
                decir("No he podido descargarla. Comprueba la conexión y repite.", false)
            } catch (_: IllegalArgumentException) {
                decir("GitHub ha respondido algo que no entiendo. No he instalado nada.", false)
            } catch (e: Exception) {
                decir("Algo ha fallado (${e.javaClass.simpleName}). No he instalado nada.", false)
            }
            principal.post { alAcabar(repetir) }
        }
        return true
    }

    fun cancelar() {
        cancelada = true
    }

    private fun avanzar(p: Int) {
        principal.post {
            if (!enCurso) return@post
            progreso = p
            alCambiar?.invoke()
        }
    }

    private fun buscar(ctx: Context, sola: Boolean) {
        val novedades = Novedades(ctx)
        val ficha = ByteArrayOutputStream()
        try {
            bajar("$PUBLICADAS/latest/download/version.json", ficha, MAXIMO_FICHA)
        } catch (e: Parar) {
            novedades.ultimaBusqueda = System.currentTimeMillis() // GitHub ha contestado, aunque no haya nada
            throw e
        }
        val nueva = Version.leer(ficha.toString("UTF-8"))
        novedades.ultimaBusqueda = System.currentTimeMillis()
        if (!nueva.esNuevaPara(instalada(ctx))) throw Parar("Tienes la última versión.")
        novedades.apuntarPendiente(nueva.codigo, nueva.nombre)

        if (!ctx.packageManager.canRequestPackageInstalls()) {
            if (sola) {
                novedades.avisarLista(nueva.nombre, "Falta tu permiso para instalarla. Toca para dárselo: solo hace falta una vez.")
            } else {
                principal.post { faltaPermiso = true }
            }
            throw Parar("Hay una versión nueva, la ${nueva.nombre}, pero falta tu permiso para instalarla.")
        }
        if (sola && !Buscador.puedeSola) {
            novedades.avisarLista(nueva.nombre, "Toca para instalarla.")
            throw Parar("Hay una versión nueva, la ${nueva.nombre}. Pulsa para instalarla.")
        }
        if (sola) {
            novedades.motivoDeFallo(nueva.codigo)?.let {
                novedades.fallar(nueva.codigo, nueva.nombre, it) // por si entonces no se podía avisar
                throw Parar(it)
            }
            esperarSiSeUsa(nueva)
        }
        decir("Descargando la versión ${nueva.nombre}…", true)
        val apk = File(ctx.cacheDir, "nueva.apk")
        try {
            val resumen = MessageDigest.getInstance("SHA-256")
            apk.outputStream().use { archivo ->
                val ambos = object : OutputStream() {
                    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                    override fun write(b: ByteArray, desde: Int, n: Int) {
                        try {
                            archivo.write(b, desde, n)
                        } catch (_: IOException) {
                            throw Parar("No he podido guardarla. Mira si queda espacio en el móvil.", fallo = true)
                        }
                        resumen.update(b, desde, n)
                    }
                }
                bajar("$PUBLICADAS/download/v${nueva.nombre}/Centinela.apk", ambos, MAXIMO_APK, ::avanzar)
            }
            if (cancelada) throw Parar("Has cancelado la descarga.")
            decir("Comprobando la huella y la firma…", true)
            if (resumen.digest().joinToString("") { "%02x".format(it) } != nueva.sha256) {
                throw Parar("El archivo descargado no es el publicado. No lo he instalado.", fallo = true)
            }
            comprobar(ctx, apk, nueva)
            if (sola) esperarSiSeUsa(nueva)
            try {
                instalar(ctx, apk, nueva, sola)
            } catch (e: IOException) {
                throw Parar("No he podido preparar la instalación. Mira si queda espacio en el móvil.", fallo = true)
            } catch (e: RuntimeException) {
                throw Parar("Android no ha dejado instalarla (${e.javaClass.simpleName}).", fallo = true)
            }
        } catch (e: Parar) {
            if (sola && e.fallo) novedades.fallar(nueva.codigo, nueva.nombre, e.message.orEmpty())
            throw e
        } finally {
            apk.delete()
        }
    }

    /** Instalar cierra la app: no se hace con alguien mirándola. */
    private fun esperarSiSeUsa(nueva: Version) {
        if (Hoja.aLaVista > 0) throw Parar("Hay una versión nueva, la ${nueva.nombre}. Se instalará sola más tarde, cuando no estés usando Centinela. O pulsa para instalarla ya.", repetir = true)
    }

    private fun instalada(ctx: Context) = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode

    /** Android lo vuelve a comprobar todo al instalar; aquí es para poder explicar qué pasa. */
    @Suppress("DEPRECATION") // la variante nueva pide Android 13
    private fun comprobar(ctx: Context, apk: File, nueva: Version) {
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: throw Parar("El archivo descargado no es una app válida.", fallo = true)
        if (info.packageName != ctx.packageName || info.longVersionCode != nueva.codigo.toLong()) throw Parar("El archivo descargado no es la versión anunciada. No lo he instalado.", fallo = true)
        val suya = info.signingInfo?.apkContentsSigners?.toSet() ?: return
        val mia = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners?.toSet()
        if (suya != mia) {
            throw Parar("La versión nueva tiene otra firma y Android no la instalará encima. Si esta app la instalaste con la firma temporal, desinstálala y baja la nueva a mano. Si no, desconfía.", fallo = true)
        }
    }

    private fun instalar(ctx: Context, apk: File, nueva: Version, sola: Boolean) {
        val instalador = ctx.packageManager.packageInstaller
        val datos = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        // Las que quedaron a medias de otro intento.
        Novedades(ctx).sesion = -1
        instalador.mySessions.forEach {
            try {
                instalador.abandonSession(it.sessionId)
            } catch (_: RuntimeException) {
                // ya no existe
            }
        }
        val id = instalador.createSession(datos)
        Novedades(ctx).sesion = id
        try {
            instalador.openSession(id).use { s ->
                s.openWrite("centinela.apk", 0, apk.length()).use { salida ->
                    apk.inputStream().use { it.copyTo(salida) }
                    s.fsync(salida)
                }
                val cambiable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0 // Android escribe en él la respuesta
                val aviso = PendingIntent.getBroadcast(ctx, id, Intent(ctx, AlInstalar::class.java).putExtra(AlInstalar.SOLA, sola).putExtra(AlInstalar.NOMBRE, nueva.nombre).putExtra(AlInstalar.CODIGO, nueva.codigo), PendingIntent.FLAG_UPDATE_CURRENT or cambiable)
                decir("Instalando. Al terminar, Centinela se cierra: vuelve a abrirla.", false)
                Novedades(ctx).instalando = true
                s.commit(aviso.intentSender)
            }
        } catch (e: Exception) {
            try {
                instalador.abandonSession(id)
            } catch (_: RuntimeException) {
                // ya no existe
            }
            throw e
        }
    }

    private fun bajar(direccion: String, destino: OutputStream, maximo: Int, alAvanzar: ((Int) -> Unit)? = null) {
        val c = URL(direccion).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "Mozilla/5.0") // el de serie lleva el modelo del móvil
            val codigo = c.responseCode // GitHub redirige a su almacén; Java no acepta pasar de https a http
            if (codigo == 404) throw Parar("No encuentro ninguna versión publicada.")
            if (codigo != 200) throw IOException("HTTP $codigo")
            val trozo = ByteArray(16 * 1024)
            var total = 0
            var dicho = -1
            val largo = c.contentLengthLong
            c.inputStream.use { entrada ->
                while (true) {
                    val n = entrada.read(trozo)
                    if (n < 0) break
                    total += n
                    if (total > maximo) throw IOException("Demasiado grande")
                    if (cancelada) throw Parar("Has cancelado la descarga.")
                    destino.write(trozo, 0, n)
                    if (alAvanzar != null && largo > 0) {
                        val p = (total * 100L / largo).toInt().coerceIn(0, 100)
                        if (p != dicho) alAvanzar(p)
                        dicho = p
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }
}

/** Respuesta de Android a la instalación. No exportado: lleva dentro una ventana que se abre en nuestro nombre. */
class AlInstalar : BroadcastReceiver() {
    @Suppress("DEPRECATION") // la variante nueva pide Android 13
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -2) != Novedades(ctx).sesion) return
        val estado = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (estado != PackageInstaller.STATUS_SUCCESS && estado != PackageInstaller.STATUS_PENDING_USER_ACTION) Novedades(ctx).instalando = false
        val sola = i.getBooleanExtra(SOLA, false)
        fun fallar(motivo: String) {
            if (sola) Novedades(ctx).fallar(i.getIntExtra(CODIGO, 0), i.getStringExtra(NOMBRE).orEmpty(), motivo)
            Actualizador.decir(motivo, false)
        }
        when (estado) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> if (sola) {
                // Este móvil no deja hacerlo sin preguntar: se avisa y se sigue desde la pantalla Versión.
                fallar("Android pide que la confirmes tú.")
            } else {
                Actualizador.decir("Confirma la instalación en la ventana de Android. Al terminar, Centinela se cierra: vuelve a abrirla.", false)
                i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let(Actualizador::pedirVentana)
            }
            PackageInstaller.STATUS_SUCCESS -> Actualizador.decir("Actualizada.", false)
            PackageInstaller.STATUS_FAILURE_ABORTED -> if (sola) fallar("Android ha cancelado la instalación.") else Actualizador.decir("No se ha instalado: la has cancelado.", false)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> fallar("Android la ha bloqueado. Mira si tienes activada la Protección avanzada.")
            PackageInstaller.STATUS_FAILURE_CONFLICT -> fallar("Tiene otra firma y no se puede instalar encima de esta.")
            PackageInstaller.STATUS_FAILURE_STORAGE -> fallar("No hay espacio en el móvil.")
            else -> fallar("Android no ha podido instalarla.")
        }
    }

    companion object {
        const val SOLA = "sola"
        const val NOMBRE = "nombre"
        const val CODIGO = "codigo"
    }
}
