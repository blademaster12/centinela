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
    data class Hecho(val resultados: List<Resultado>, val hora: Long, val ultimoEvento: Evento?)

    var alTerminar: (() -> Unit)? = null

    fun lanzar(ctx: Context, permitirRed: Boolean) {
        if (enCurso) return
        enCurso = true
        val principal = Handler(Looper.getMainLooper())
        thread(name = "analisis") {
            val hora = System.currentTimeMillis()
            var ultimoEvento: Evento? = null
            val res = hacer(ctx, permitirRed) { ultimoEvento = it }
            principal.post {
                ultimo = Hecho(res, hora, ultimoEvento)
                enCurso = false
                alTerminar?.invoke()
            }
        }
    }

    /** Tarda unos segundos: llamar fuera del hilo principal. */
    private fun hacer(ctx: Context, permitirRed: Boolean, alLeerRegistro: (Evento?) -> Unit): List<Resultado> {
        val hoy = LocalDate.now()
        val red = Descargas(ctx, permitirRed)
        val informe = red.informe()?.valor
        val salida = ArrayList<Resultado>()
        salida += parte(Seccion.PARCHES) { listOf(evaluarParche(Build.VERSION.SECURITY_PATCH, informe, hoy), evaluarModulos(modulos(ctx), informe, hoy)) }
        salida += parte(Seccion.KERNEL) { listOf(evaluarKernel(System.getProperty("os.version"), informe, hoy)) }
        salida += parte(Seccion.ARRANQUE) {
            val revocados = red.revocados()
            val cadena = Arranque.comprobar(ctx, revocados?.valor)
            listOfNotNull(evaluarArranque(cadena, revocados?.dias), evaluarParcheFirmado(cadena, Build.VERSION.SECURITY_PATCH, revocados != null))
        }
        salida += parte(Seccion.AJUSTES) { Ajustes.comprobar(ctx) }
        salida += parte(Seccion.APPS) { evaluarApps(LectorApps.todas(ctx), LectorApps.indicadores(ctx), hoy, ctx.packageName) }
        salida += parte(Seccion.REGISTRO) {
            val diario = Diario(ctx)
            val enMarcha = Vigilancia.enMarcha
            if (diario.activada && !enMarcha) Vigilancia.arrancar(ctx)
            val c = diario.leer()
            alLeerRegistro(c.eventos.lastOrNull())
            evaluarRegistro(c.eventos, diario.activada, enMarcha, c.ilegibles, System.currentTimeMillis())
        }
        return salida.sortedBy { it.seccion.ordinal }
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
