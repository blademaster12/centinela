package es.centinela.movil

import android.os.Handler
import android.os.Looper
import android.provider.Settings
import es.centinela.nucleo.Acceso
import es.centinela.nucleo.AppConAcceso
import es.centinela.nucleo.AppInstalada
import es.centinela.nucleo.Seccion
import es.centinela.nucleo.conAcceso
import es.centinela.nucleo.tituloAcceso
import kotlin.concurrent.thread

/** Qué apps pueden oírte, verte o saber dónde estás. Sin extra enseña la lista de accesos; con él, las apps. */
class PantallaPermisos : Hoja() {
    private var conSistema = false
    private val acceso: Acceso? by lazy { Acceso.entries.find { it.name == intent.getStringExtra(ACCESO) } }

    override fun onStart() {
        super.onStart()
        if (columna.childCount == 0) {
            cabecera(acceso?.titulo ?: "Permisos")
            columna.addView(parrafo("Leyendo tus apps…"), ancho(10))
        }
        // Se relee al volver de Ajustes: puede haber cambiado.
        val principal = Handler(Looper.getMainLooper())
        thread(name = "permisos") {
            val apps = try {
                LectorApps.todas(applicationContext, conHuella = false)
            } catch (_: RuntimeException) {
                emptyList() // Android corta la respuesta si la lista es enorme
            }
            principal.post { if (!isDestroyed) pintar(apps) }
        }
    }

    private fun pintar(apps: List<AppInstalada>) {
        columna.removeAllViews()
        if (apps.size < 5) {
            cabecera("No puedo ver tus apps")
            columna.addView(parrafo("Android solo me enseña ${apps.size}. Míralo en Ajustes, en Privacidad, en el gestor de permisos."), ancho(10))
            return
        }
        acceso?.let { pintarAcceso(it, conAcceso(apps, it, packageName)) } ?: pintarTodos(apps)
    }

    private fun pintarTodos(apps: List<AppInstalada>) {
        cabecera("Quién puede oírte, verte o seguirte")
        columna.addView(VistaCapa(this, Seccion.APPS, Tono.AZUL), ancho(18, dp(132)))
        columna.addView(parrafo("Tienes ${apps.size} apps, contando las que venían con el móvil. Toca una línea para ver cuáles son."), ancho(18))
        Acceso.entries.forEachIndexed { i, a ->
            val mias = conAcceso(apps, a, packageName).count { !it.deSistema }
            columna.addView(fila(a.titulo, if (mias == 0) "Ninguna tuya" else if (mias == 1) "1 tuya" else "$mias tuyas") {
                abrir(PantallaPermisos::class.java) { putExtra(ACCESO, a.name) }
            }, ancho(if (i == 0) 16 else 0))
        }
        columna.addView(parrafo("Que una app tenga permiso no significa que lo esté usando.", tam = 15f), ancho(18))
    }

    private fun pintarAcceso(a: Acceso, lista: List<AppConAcceso>) {
        val (deSistema, mias) = lista.partition { it.deSistema }
        cabecera(tituloAcceso(a, mias.size))
        if (mias.isNotEmpty()) columna.addView(parrafo("Toca una app para cambiarlo. Si no sabes para qué lo necesita, quítaselo."), ancho(10))
        mias.forEachIndexed { i, app -> ponerApp(a, app, i == 0) }
        if (deSistema.isNotEmpty()) {
            columna.addView(subtitulo("Venían con el móvil: ${deSistema.size}"), ancho(30))
            columna.addView(parrafo("Algunas lo necesitan para funcionar, como Teléfono o Cámara."), ancho(4))
            if (conSistema) {
                deSistema.forEachIndexed { i, app -> ponerApp(a, app, i == 0) }
            } else {
                columna.addView(hueco("Ver cuáles") {
                    conSistema = true
                    pintarOtraVez(a, lista)
                }, ancho(14))
            }
        }
    }

    private fun pintarOtraVez(a: Acceso, lista: List<AppConAcceso>) {
        columna.removeAllViews()
        pintarAcceso(a, lista)
    }

    private fun ponerApp(a: Acceso, app: AppConAcceso, primera: Boolean) {
        columna.addView(fila(app.nombre, app.nota, if (app.fueraDeTienda) AMBAR else SUAVE) {
            when (a) {
                Acceso.PANTALLA -> abrirAjustePorNombre(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                Acceso.AVISOS -> abrirAjustePorNombre(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                else -> verApp(app.paquete)
            }
        }, ancho(if (primera) 16 else 0))
    }

    private companion object {
        const val ACCESO = "acceso"
    }
}
