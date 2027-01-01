package es.centinela.movil

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import es.centinela.nucleo.Evento
import es.centinela.nucleo.Nivel
import es.centinela.nucleo.Resultado
import es.centinela.nucleo.Seccion
import es.centinela.nucleo.evaluarApps
import es.centinela.nucleo.evaluarArranque
import es.centinela.nucleo.evaluarKernel
import es.centinela.nucleo.evaluarModulos
import es.centinela.nucleo.evaluarParche
import es.centinela.nucleo.evaluarParcheFirmado
import es.centinela.nucleo.evaluarRegistro
import java.time.LocalDate
import kotlin.concurrent.thread

object Analisis {
    /** Estado a nivel de proceso: la pantalla se puede recrear a mitad de un análisis. Solo se toca en el hilo principal. */
    var enCurso = false
        private set
    var ultimo: Hecho? = null
        private set

    /** [ultimoEvento]: lo último del registro que tuvo en cuenta; sirve para saber si hay algo posterior. */
    data class Hecho(val resultados: List<Resultado>, val hora: Long, val ultimoEvento: Evento?, val caducado: Boolean = false)

    /** De abajo arriba, como se dibujan. */
    val CAPAS = listOf(Seccion.REGISTRO, Seccion.ARRANQUE, Seccion.KERNEL, Seccion.PARCHES, Seccion.APPS, Seccion.AJUSTES)

    /** Por dónde va el análisis en curso. */
    var actual: Seccion? = null
        private set
    var parciales: List<Resultado> = emptyList()
        private set

    /** Se llama al pasar de capa y al terminar. */
    var alCambiar: (() -> Unit)? = null

    /** Cambia al empezar o parar: lo que llegue de un análisis anterior se tira. */
    @Volatile
    var turno = 0
        private set
    private val principal = Handler(Looper.getMainLooper())

    fun lanzar(ctx: Context, permitirRed: Boolean) {
        if (enCurso) return
        enCurso = true
        parciales = emptyList()
        actual = CAPAS.first()
        val mio = ++turno
        alCambiar?.invoke()
        thread(name = "analisis") {
            val hora = System.currentTimeMillis()
            val salida = ArrayList<Resultado>()
            val trabajo = Trabajo(ctx, permitirRed)
            for ((i, capa) in CAPAS.withIndex()) {
                if (turno != mio) return@thread
                salida += parte(capa) { trabajo.mirar(capa) }
                val hasta = salida.toList()
                principal.post {
                    if (turno != mio) return@post
                    parciales = hasta
                    actual = CAPAS.getOrNull(i + 1)
                    if (actual == null) {
                        ultimo = Hecho(hasta.sortedBy { it.seccion.ordinal }, hora, trabajo.ultimoEvento)
                        enCurso = false
                    }
                    alCambiar?.invoke()
                }
            }
        }
    }

    /** El usuario ha ido a los ajustes: lo mirado antes puede no valer ya. */
    fun caducar() {
        ultimo = ultimo?.copy(caducado = true)
    }

    /** Se queda con el último análisis completo. */
    fun parar() {
        turno++
        enCurso = false
        actual = null
        parciales = emptyList()
        alCambiar?.invoke()
    }

    private class Trabajo(private val ctx: Context, permitirRed: Boolean) {
        private val hoy = LocalDate.now()
        private val red = Descargas(ctx, permitirRed)
        private val informe by lazy { red.informe()?.valor }
        var ultimoEvento: Evento? = null

        fun mirar(s: Seccion): List<Resultado> = when (s) {
            Seccion.PARCHES -> listOf(evaluarParche(Build.VERSION.SECURITY_PATCH, informe, hoy), evaluarModulos(modulos(ctx), informe, hoy))
            Seccion.KERNEL -> listOf(evaluarKernel(System.getProperty("os.version"), informe, hoy))
            Seccion.ARRANQUE -> {
                val revocados = red.revocados()
                val cadena = Arranque.comprobar(ctx, revocados?.valor)
                listOfNotNull(evaluarArranque(cadena, revocados?.dias), evaluarParcheFirmado(cadena, Build.VERSION.SECURITY_PATCH, revocados != null))
            }
            Seccion.AJUSTES -> Ajustes.comprobar(ctx)
            Seccion.APPS -> evaluarApps(LectorApps.todas(ctx), LectorApps.indicadores(ctx), hoy, ctx.packageName)
            Seccion.REGISTRO -> {
                val diario = Diario(ctx)
                val enMarcha = Vigilancia.enMarcha
                if (diario.activada && !enMarcha) Vigilancia.arrancar(ctx)
                val c = diario.leer()
                ultimoEvento = c.eventos.lastOrNull()
                evaluarRegistro(c.eventos, diario.activada, enMarcha, c.ilegibles, System.currentTimeMillis())
            }
        }
    }

    /** Si una parte falla, las demás siguen y se dice cuál ha fallado. */
    private fun parte(s: Seccion, f: () -> List<Resultado>): List<Resultado> =
        try {
            f()
        } catch (e: Exception) {
            listOf(Resultado(s, Nivel.DESCONOCIDO, "Esta comprobación ha fallado", "${e.javaClass.simpleName}: ${e.message?.take(150) ?: "sin detalles"}"))
        }

    @Suppress("DEPRECATION")
    private fun modulos(ctx: Context): String? =
        listOf("com.google.android.modulemetadata", "com.android.modulemetadata").firstNotNullOfOrNull {
            try {
                ctx.packageManager.getPackageInfo(it, 0).versionName
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
}
