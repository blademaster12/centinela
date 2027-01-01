package es.centinela.movil

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import es.centinela.nucleo.Nivel
import es.centinela.nucleo.Seccion
import es.centinela.nucleo.describir
import es.centinela.nucleo.resumir
import java.text.DateFormat
import java.util.Date

class Pantalla : Activity() {
    private lateinit var lista: LinearLayout
    private lateinit var analizar: Button
    private lateinit var compartir: Button
    private lateinit var red: Switch
    private var informe = ""
    private val alTerminar: () -> Unit = { refrescar() }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        val columna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        columna.addView(texto("Centinela", 28f, negrita = true))
        columna.addView(texto("Revisa la seguridad de este móvil. Busca indicios; no puede demostrar que esté limpio, porque un spyware metido en el sistema puede engañarla.", 14f))

        analizar = Button(this).apply {
            text = "Analizar"
            setOnClickListener { lanzar() }
        }
        columna.addView(analizar, ancho(arriba = 12))
        red = Switch(this).apply {
            text = "Usar internet para comparar parches y certificados"
            isChecked = getPreferences(MODE_PRIVATE).getBoolean("red", true)
            minHeight = dp(48)
            setOnCheckedChangeListener { _, v -> getPreferences(MODE_PRIVATE).edit().putBoolean("red", v).apply() }
        }
        columna.addView(red, ancho())

        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        columna.addView(lista, ancho())

        columna.addView(texto("Vigilancia", 20f, negrita = true), ancho(arriba = 24))
        columna.addView(texto("Apunta cuándo conectan el móvil por USB a un equipo y cuándo se reinicia, aunque esté bloqueado. También los teclados y ratones que se conecten. Necesita un aviso fijo y gasta algo de batería.", 14f))
        val vigilar = Switch(this).apply {
            text = "Vigilar USB y reinicios"
            isChecked = Diario(this@Pantalla).activada
            minHeight = dp(48)
            setOnCheckedChangeListener { _, v -> if (v) activar() else Vigilancia.desactivar(this@Pantalla) }
        }
        columna.addView(vigilar, ancho())
        columna.addView(boton("Ver registro") { verRegistro() }, ancho())
        compartir = boton("Compartir informe") { enviar() }.apply { isEnabled = false }
        columna.addView(compartir, ancho())
        columna.addView(boton("Fuentes y límites") { fuentes() }, ancho())

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true // que no quede debajo de las barras
            addView(columna)
        })
        desdeAlerta(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        refrescar()
        desdeAlerta(i)
    }

    private fun desdeAlerta(i: Intent) {
        if (!i.getBooleanExtra(REGISTRO, false)) return
        i.removeExtra(REGISTRO) // que no reaparezca al girar la pantalla
        verRegistro()
    }

    private fun lanzar() {
        Analisis.lanzar(applicationContext, red.isChecked)
        refrescar()
    }

    private fun refrescar() {
        analizar.isEnabled = !Analisis.enCurso
        analizar.text = if (Analisis.enCurso) "Analizando…" else if (Analisis.ultimo == null) "Analizar" else "Repetir análisis"
        if (!Analisis.enCurso) Analisis.ultimo?.let { pintar(it) }
        compartir.isEnabled = Analisis.ultimo != null
    }

    override fun onStart() {
        super.onStart()
        Analisis.alTerminar = alTerminar
        refrescar()
    }

    override fun onStop() {
        if (Analisis.alTerminar === alTerminar) Analisis.alTerminar = null // puede haberlo cogido ya otra pantalla
        super.onStop()
    }

    private fun pintar(hecho: Analisis.Hecho) {
        val res = hecho.resultados
        val hora = hecho.hora
        lista.removeAllViews()
        val resumen = resumir(res)
        val cuando = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(hora))
        val posteriores = Diario(this).leer().eventos.lastOrNull() != hecho.ultimoEvento
        if (posteriores || System.currentTimeMillis() - hora !in 0..3_600_000L) {
            val motivo = if (posteriores) "Después se han apuntado cosas en el registro." else "Las cosas pueden haber cambiado."
            lista.addView(tarjeta(Nivel.REVISA, "Este análisis es antiguo", "Es del $cuando. $motivo", "Pulsa «Repetir análisis»."), ancho(arriba = 12))
        }
        lista.addView(tarjeta(resumen.nivel, resumen.frase, "Análisis del $cuando.", ""), ancho(arriba = 12))
        for (s in Seccion.entries) {
            val suyos = res.filter { it.seccion == s }.sortedBy { ORDEN.indexOf(it.nivel) }
            if (suyos.isEmpty()) continue
            lista.addView(texto(s.titulo, 20f, negrita = true), ancho(arriba = 20))
            suyos.forEach { lista.addView(tarjeta(it.nivel, it.titulo, it.detalle, it.consejo), ancho(arriba = 8)) }
        }
        informe = buildString {
            appendLine("Informe de Centinela. Análisis del $cuando")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
            appendLine(resumen.frase)
            for (r in res) {
                appendLine()
                appendLine("[${r.nivel.texto}] ${r.seccion.titulo}: ${r.titulo}")
                appendLine(r.detalle)
                if (r.consejo.isNotEmpty()) appendLine("Qué hacer: ${r.consejo}")
            }
        }
    }

    private fun activar() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        Vigilancia.activar(this) // funciona aunque se nieguen los avisos
    }

    private fun verRegistro() {
        val eventos = Diario(this).leer().eventos.takeLast(200).asReversed()
        AlertDialog.Builder(this)
            .setTitle("Registro")
            .setMessage(if (eventos.isEmpty()) "Vacío." else eventos.joinToString("\n\n") { describir(it) })
            .setPositiveButton("Cerrar", null)
            .setNeutralButton("Borrar") { _, _ ->
                AlertDialog.Builder(this).setMessage("¿Borrar todo el registro? No se puede recuperar.")
                    .setPositiveButton("Borrar") { _, _ -> Diario(this).borrar() }
                    .setNegativeButton("Cancelar", null).show()
            }.show()
    }

    private fun fuentes() {
        AlertDialog.Builder(this).setTitle("Fuentes y límites").setMessage(
            """
            Listas de apps espía:
            • Echap, stalkerware-indicators (CC BY 4.0)
            • MVT, mvt-indicators (MIT)
            • Amnistía Internacional, investigations (CC BY 2.0)
            Convertidas a un solo archivo; se ha quitado lo que no se puede buscar desde una app.

            Certificados de Google: android/keyattestation (Apache 2.0).

            Con internet activado, la app consulta android-api.osv.dev y android.googleapis.com. No envía datos tuyos, pero esos servidores ven tu IP, tu versión de Android y que se consulta esa lista.

            No ve spyware metido en el sistema, otros usuarios del móvil ni el perfil de trabajo. Una app que no encuentra nada no demuestra que no haya nada.
            """.trimIndent(),
        ).setPositiveButton("Cerrar", null).show()
    }

    private fun enviar() {
        AlertDialog.Builder(this)
            .setMessage("El informe incluye el modelo del móvil, nombres de apps y el registro USB. Compártelo solo con quien confíes.")
            .setPositiveButton("Seguir") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, informe), null))
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun tarjeta(nivel: Nivel, titulo: String, detalle: String, consejo: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(color(nivel) and 0x00ffffff or 0x1f000000)
            setStroke(dp(1), color(nivel))
        }
        addView(texto(nivel.texto, 12f, negrita = true).apply { setTextColor(color(nivel)) })
        addView(texto(titulo, 16f, negrita = true))
        if (detalle.isNotEmpty()) addView(texto(detalle, 14f))
        if (consejo.isNotEmpty()) addView(texto("Qué hacer: $consejo", 14f), ancho(arriba = 6))
    }

    private fun color(n: Nivel): Int {
        val noche = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return when (n) {
            Nivel.BIEN -> if (noche) 0xff6fcf97.toInt() else 0xff1b6e3c.toInt()
            Nivel.REVISA -> if (noche) 0xfff2c14e.toInt() else 0xff805300.toInt()
            Nivel.RIESGO -> if (noche) 0xffff8a80.toInt() else 0xffb3261e.toInt()
            Nivel.DESCONOCIDO -> if (noche) 0xffb0b8c4.toInt() else 0xff4a5462.toInt()
        }
    }

    private fun texto(t: String, tam: Float, negrita: Boolean = false) = TextView(this).apply {
        text = t
        textSize = tam
        setTextIsSelectable(true)
        if (negrita) setTypeface(typeface, Typeface.BOLD)
    }

    private fun boton(t: String, f: () -> Unit) = Button(this).apply {
        text = t
        setOnClickListener { f() }
    }

    private fun ancho(arriba: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(arriba) }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    companion object {
        const val REGISTRO = "registro"
        private val ORDEN = listOf(Nivel.RIESGO, Nivel.REVISA, Nivel.DESCONOCIDO, Nivel.BIEN)
    }
}
