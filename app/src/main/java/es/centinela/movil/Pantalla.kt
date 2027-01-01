package es.centinela.movil

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
    private lateinit var portada: Portada
    private lateinit var compartir: Button
    private lateinit var red: Switch
    private lateinit var actualizar: Button
    private lateinit var version: TextView
    private var informe = ""
    private val alTerminar: () -> Unit = { refrescar() }
    private val alActualizar: () -> Unit = { ponerVersion() }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        val columna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        columna.addView(texto("Busca indicios; no puede demostrar que esté limpio, porque un spyware metido en el sistema puede engañarla.", 14f))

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
        actualizar = boton("Buscar actualización") { Actualizador.lanzar(applicationContext) }
        columna.addView(actualizar, ancho())
        version = texto("", 14f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        columna.addView(version, ancho())
        columna.addView(boton("Fuentes y límites") { fuentes() }, ancho())

        portada = Portada(this, noche()) { lanzar() }
        val franja = View(this).apply { setBackgroundColor(portada.cielo) } // detrás de la hora y la batería
        val todo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(portada, ancho())
            addView(columna, ancho())
        }
        val desliza = ScrollView(this).apply {
            clipToPadding = false
            addView(todo)
        }
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(franja, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
            addView(desliza, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        pantallaCompleta(raiz) { izquierda, arriba, derecha, abajo ->
            franja.layoutParams = franja.layoutParams.apply { height = arriba }
            raiz.setPadding(izquierda, 0, derecha, 0)
            desliza.setPadding(0, 0, 0, abajo)
        }
        setContentView(raiz)
        desdeAlerta(intent)
    }

    /** Dibuja hasta los bordes y avisa de lo que ocupan las barras del sistema. */
    @Suppress("DEPRECATION") // lo nuevo pide Android 11
    private fun pantallaCompleta(raiz: View, alCambiar: (Int, Int, Int, Int) -> Unit) {
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        raiz.setOnApplyWindowInsetsListener { _, i ->
            alCambiar(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
            i
        }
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
        ponerPortada()
        if (!Analisis.enCurso) Analisis.ultimo?.let { pintar(it) }
        compartir.isEnabled = Analisis.ultimo != null
    }

    private fun ponerPortada() {
        val hecho = Analisis.ultimo
        when {
            Analisis.enCurso -> portada.poner("Mirando el sistema, las apps y el arranque.", "Analizando…", true, null)
            hecho == null -> portada.poner("Aún no he mirado este móvil.", "Analizar", false, null)
            antiguo(hecho) != null -> portada.poner("El último análisis es antiguo. Repítelo.", "Repetir análisis", false, Nivel.DESCONOCIDO)
            else -> {
                val resumen = resumir(hecho.resultados)
                portada.poner(resumen.corta, "Repetir análisis", false, resumen.nivel)
            }
        }
    }

    /** Por qué ya no vale un análisis, o null si sigue siendo reciente. */
    private fun antiguo(hecho: Analisis.Hecho): String? = when {
        Diario(this).leer().eventos.lastOrNull() != hecho.ultimoEvento -> "Después se han apuntado cosas en el registro."
        System.currentTimeMillis() - hecho.hora !in 0..3_600_000L -> "Las cosas pueden haber cambiado."
        else -> null
    }

    override fun onStart() {
        super.onStart()
        Analisis.alTerminar = alTerminar
        Actualizador.alCambiar = alActualizar
        Actualizador.olvidarSiEsViejo()
        ponerVersion()
        refrescar()
    }

    override fun onStop() {
        if (Analisis.alTerminar === alTerminar) Analisis.alTerminar = null // puede haberlo cogido ya otra pantalla
        if (Actualizador.alCambiar === alActualizar) Actualizador.alCambiar = null
        super.onStop()
    }

    private fun pintar(hecho: Analisis.Hecho) {
        val res = hecho.resultados
        val hora = hecho.hora
        lista.removeAllViews()
        val resumen = resumir(res)
        val cuando = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(hora))
        val motivo = antiguo(hecho)
        if (motivo != null) {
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

    private fun ponerVersion() {
        actualizar.isEnabled = !Actualizador.enCurso
        val mia = packageManager.getPackageInfo(packageName, 0).versionName
        version.text = listOf("Versión $mia.", Actualizador.mensaje).filter { it.isNotEmpty() }.joinToString(" ")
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

    private fun fuentes() {
        AlertDialog.Builder(this).setTitle("Fuentes y límites").setMessage(
            """
            Listas de apps espía:
            • Echap, stalkerware-indicators (CC BY 4.0)
            • MVT, mvt-indicators (MIT)
            • Amnistía Internacional, investigations (CC BY 2.0)
            Convertidas a un solo archivo; se ha quitado lo que no se puede buscar desde una app.

            Certificados de Google: android/keyattestation (Apache 2.0).
            Letra de la portada: Bebas Neue, de Dharma Type (OFL 1.1).

            Con internet activado, la app consulta android-api.osv.dev y android.googleapis.com. No envía datos tuyos, pero esos servidores ven tu IP, tu versión de Android y que se consulta esa lista.

            «Buscar actualización» se conecta a github.com y a su almacén de archivos (githubusercontent.com), solo cuando lo pulsas. GitHub ve tu IP y que buscas esta app.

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

    private fun noche() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun color(n: Nivel): Int {
        val noche = noche()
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
