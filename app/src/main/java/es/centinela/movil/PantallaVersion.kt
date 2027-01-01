package es.centinela.movil

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Solo buscar e instalar versiones nuevas de Centinela. */
class PantallaVersion : Hoja() {
    private lateinit var titulo: TextView
    private lateinit var mensaje: TextView
    private lateinit var vista: VistaPieza
    private lateinit var porcentaje: TextView
    private lateinit var boton: Button
    private lateinit var automatica: TextView
    private lateinit var permiso: Button
    private val alCambiar: () -> Unit = { refrescar() }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        titulo = cabecera("")
        title = "Versión"
        mensaje = parrafo("").apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        columna.addView(mensaje, ancho(10))
        vista = VistaPieza(this)
        columna.addView(vista, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300), 1f).apply { topMargin = dp(12) })
        porcentaje = subtitulo("", 32f)
        columna.addView(porcentaje, ancho(12))
        boton = boton("") { if (Actualizador.progreso != null) Actualizador.cancelar() else Actualizador.lanzar(applicationContext) }
        columna.addView(boton, ancho(18))
        columna.addView(interruptor("Actualizar sola", Novedades(this).automatica) {
            Novedades(this).automatica = it
            ponerAutomatica()
        }, ancho(12))
        automatica = parrafo("", tam = 15f)
        columna.addView(automatica, ancho())
        permiso = boton("Dar permiso", CORAL, alto = 50, tam = 16f) { if (packageManager.canRequestPackageInstalls()) irAAvisos() else irAPermiso() }
        columna.addView(permiso, ancho(12))
        if (estado == null) buscarSiToca(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        buscarSiToca(i)
    }

    /** Desde el aviso de versión nueva se va directo a instalarla. */
    private fun buscarSiToca(i: Intent) {
        if (i.getBooleanExtra(BUSCAR, false)) Actualizador.lanzar(applicationContext)
    }

    private fun ponerAutomatica() {
        val puesta = Novedades(this).automatica
        val conPermiso = packageManager.canRequestPackageInstalls()
        val conAvisos = Novedades(this).puedeAvisar
        automatica.text = when {
            !puesta -> "Solo me conecto a GitHub cuando pulsas el botón."
            !conPermiso -> "Falta tu permiso para instalar. Es una sola vez, y solo lo uso para versiones de Centinela con la misma firma. Si Android no te deja activarlo, puede ser por la Protección avanzada."
            !conAvisos -> "Busco una vez al día, pero no puedo avisarte: tienes apagadas las notificaciones de Centinela."
            Buscador.puedeSola -> "Busco una vez al día y la instalo cuando no estés usando Centinela. Te aviso al terminar."
            else -> "Busco una vez al día y te aviso. En tu versión de Android tienes que confirmar cada una."
        }
        automatica.setTextColor(if (puesta && !(conPermiso && conAvisos)) AMBAR else SUAVE)
        permiso.text = if (conPermiso) "Permitir avisos" else "Dar permiso"
        permiso.visibility = if (puesta && !(conPermiso && conAvisos)) View.VISIBLE else View.GONE
    }

    private fun ultimaBusqueda(): String {
        val hora = Novedades(this).ultimaBusqueda
        return if (hora == 0L) "Todavía no he buscado si hay otra." else "Última búsqueda: ${cuando(hora)}."
    }

    private fun refrescar() {
        val mia = packageManager.getPackageInfo(packageName, 0).versionName
        val p = Actualizador.progreso
        titulo.text = when {
            p != null -> "Bajando la versión nueva"
            Actualizador.enCurso -> "Buscando versión nueva"
            else -> "Tienes la $mia"
        }
        val texto = Actualizador.mensaje.ifEmpty { Novedades(this).pendiente()?.let { nueva ->
            val motivo = Novedades(this).motivoPendiente()
            if (motivo == null) "Hay una versión nueva, la $nueva. Pulsa para instalarla."
            else "No he podido instalar sola la $nueva. $motivo Después, pulsa para intentarlo otra vez."
        } ?: ultimaBusqueda() }
        if (mensaje.text.toString() != texto) mensaje.text = texto // que TalkBack no lo repita con cada porcentaje
        vista.viva = Actualizador.enCurso
        vista.poner(p)
        porcentaje.text = p?.let { "$it %" }.orEmpty()
        porcentaje.visibility = if (p == null) View.GONE else View.VISIBLE
        boton.text = if (p != null) "Cancelar descarga" else if (Actualizador.enCurso) "Un momento…" else "Buscar actualización"
        boton.isEnabled = p != null || !Actualizador.enCurso
        Actualizador.tomarVentana()?.let(::startActivity)
        if (Actualizador.tomarFaltaPermiso()) pedirPermiso()
    }

    private fun pedirPermiso() {
        AlertDialog.Builder(this)
            .setTitle("Hay una versión nueva")
            .setMessage("Para instalarla, Centinela necesita tu permiso. Solo lo usa para sus propias versiones. Si se lo dejas puesto, se actualizará sola.\n\nActívalo en la pantalla siguiente, vuelve y pulsa otra vez «Buscar actualización».\n\nSi no te deja activarlo, puede ser por la Protección avanzada de Android.")
            .setPositiveButton("Ir a Ajustes") { _, _ ->
                irAPermiso()
            }
            .setNegativeButton("Ahora no", null).show()
    }

    private fun irAAvisos() =
        abrirAjuste(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    private fun irAPermiso() = abrirAjuste(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))

    override fun onStart() {
        super.onStart()
        Actualizador.alCambiar = alCambiar
        Actualizador.olvidarSiEsViejo()
        ponerAutomatica()
        refrescar()
    }

    override fun onStop() {
        if (Actualizador.alCambiar === alCambiar) Actualizador.alCambiar = null
        vista.viva = false
        super.onStop()
    }

    companion object {
        const val BUSCAR = "buscar"
    }
}
