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
        columna.addView(parrafo("Se conecta a GitHub solo cuando pulsas. Compruebo la huella y la firma, y Android te pide confirmar."), ancho(6))
        boton = boton("") { if (Actualizador.progreso != null) Actualizador.cancelar() else Actualizador.lanzar(applicationContext) }
        columna.addView(boton, ancho(18))
    }

    private fun refrescar() {
        val mia = packageManager.getPackageInfo(packageName, 0).versionName
        val p = Actualizador.progreso
        titulo.text = when {
            p != null -> "Bajando la versión nueva"
            Actualizador.enCurso -> "Buscando versión nueva"
            else -> "Tienes la $mia"
        }
        val texto = Actualizador.mensaje.ifEmpty { "Pulsa para ver si hay otra. El registro y tus ajustes se conservan." }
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
            .setMessage("Para instalarla, Centinela necesita tu permiso. Solo lo usa para sus propias versiones y Android te pedirá confirmar cada una. Después puedes quitárselo.\n\nActívalo en la pantalla siguiente, vuelve y pulsa otra vez «Buscar actualización».\n\nSi no te deja activarlo, puede ser por la Protección avanzada de Android.")
            .setPositiveButton("Ir a Ajustes") { _, _ ->
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            }
            .setNegativeButton("Ahora no", null).show()
    }

    override fun onStart() {
        super.onStart()
        Actualizador.alCambiar = alCambiar
        Actualizador.olvidarSiEsViejo()
        refrescar()
    }

    override fun onStop() {
        if (Actualizador.alCambiar === alCambiar) Actualizador.alCambiar = null
        vista.viva = false
        super.onStop()
    }
}
