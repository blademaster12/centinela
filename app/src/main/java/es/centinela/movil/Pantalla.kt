package es.centinela.movil

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import es.centinela.nucleo.Nivel
import es.centinela.nucleo.Resultado
import es.centinela.nucleo.Seccion
import es.centinela.nucleo.peorDe
import es.centinela.nucleo.resumir

/** Inicio: las capas del móvil y la entrada a cada función. */
class Pantalla : Hoja() {
    private lateinit var frase: TextView
    private lateinit var pila: Pila
    private lateinit var analizar: Button
    private lateinit var version: Button
    private lateinit var verResultado: View
    private val estados = ArrayList<TextView>()
    private val alCambiar: () -> Unit = { refrescar() }

    /** De arriba abajo. */
    private val capas: List<Seccion> = Analisis.CAPAS.reversed()

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        val justo = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        verResultado = enlace("Ver resultado") { abrir(PantallaResultado::class.java) }
        columna.addView(LinearLayout(this).apply {
            addView(verResultado, justo())
            addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(enlace("Más") { abrir(PantallaMas::class.java) }.apply { setPadding(dp(14), 0, 0, 0) }, justo())
        }, ancho())
        columna.addView(titulo("Tu móvil, capa por capa"), ancho())
        frase = parrafo("")
        columna.addView(frase, ancho(10))

        val media = if (letraGrande) dp(44) else minOf(dp(86), ((minOf(resources.configuration.screenWidthDp, resources.configuration.screenHeightDp) - 52) * .24f).let { (it * resources.displayMetrics.density).toInt() })
        pila = Pila(this, media.toFloat()).apply { setPadding(0, dp(14), 0, dp(14)) }
        for (s in capas) {
            val estadoCapa = parrafo("", GUIA, 15f).apply { if (!letraGrande) maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }
            estados += estadoCapa
            val fila = vertical().apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(if (resources.configuration.screenHeightDp < 720) 54 else 70)
                setPadding(media * 2 + dp(32), dp(4), 0, dp(4))
                background = pulsable()
                addView(subtitulo(s.capa, 18f).apply { isAccessibilityHeading = false }, ancho())
                addView(estadoCapa, ancho())
                tocar(this) { abrirCapa(s) }
            }
            pila.addView(fila, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        columna.addView(pila, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { topMargin = dp(8) })

        analizar = boton("Analizar") { abrir(PantallaEscaneo::class.java) }
        columna.addView(analizar, ancho(8))
        val enColumna = resources.configuration.let { it.fontScale > if (it.screenWidthDp < 360) 1f else 1.2f } // «Vigilancia» no cabe en un tercio
        val entradas = LinearLayout(this).apply { orientation = if (enColumna) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }
        listOf("Vigilancia" to PantallaVigilancia::class.java, "Permisos" to PantallaPermisos::class.java, "Versión" to PantallaVersion::class.java)
            .forEachIndexed { i, (nombre, destino) ->
                entradas.addView(boton(nombre, TECLA, CLARO, 52, 15f, estrecha = true) { abrir(destino) }.apply {
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    if (destino == PantallaVersion::class.java) version = this
                }, (if (enColumna) ancho() else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)).apply {
                    if (enColumna) topMargin = dp(10) else if (i > 0) marginStart = dp(10)
                })
            }
        columna.addView(entradas, ancho(10))
    }

    private fun abrirCapa(s: Seccion) {
        when {
            Analisis.ultimo != null -> abrir(PantallaCapa::class.java) { putExtra(PantallaCapa.CAPA, s.name) }
            s == Seccion.REGISTRO -> abrir(PantallaVigilancia::class.java)
            else -> abrir(PantallaEscaneo::class.java)
        }
    }

    private fun refrescar() {
        verResultado.visibility = if (Analisis.ultimo == null) View.INVISIBLE else View.VISIBLE
        val hecho = Analisis.ultimo
        val viejo = hecho?.let { antiguo(this, it) }
        frase.text = when {
            Analisis.enCurso -> "Analizando. Puedes seguir usando el móvil."
            hecho == null -> "Aún no lo he mirado. Pulsa Analizar."
            viejo != null -> "Este análisis es antiguo. $viejo"
            else -> resumir(hecho.resultados).corta
        }
        analizar.text = if (Analisis.enCurso) "Ver el análisis" else if (hecho == null) "Analizar" else "Analizar otra vez"
        pila.poner(capas.map { s ->
            val r = hecho?.resultados?.peorDe(s)
            val n = if (viejo == null) r?.nivel else null
            Triple(s, if (hecho != null && viejo != null) Tono.GRIS else tono(n), if (n == Nivel.RIESGO) CORAL else colorTexto(n))
        })
        capas.forEachIndexed { i, s ->
            val r: Resultado? = hecho?.resultados?.peorDe(s)
            estados[i].text = r?.titulo ?: "Sin mirar"
            estados[i].setTextColor(if (viejo == null) colorTexto(r?.nivel) else GUIA)
        }
    }

    override fun onStart() {
        super.onStart()
        Vigilancia.asegurar(this)
        Buscador.programar(this)
        Novedades(this).pendiente().let { nueva ->
            version.text = if (nueva == null) "Versión" else "Hay nueva"
            version.contentDescription = if (nueva == null) null else "Versión. Hay una nueva, la $nueva"
        }
        Analisis.alCambiar = alCambiar
        refrescar()
    }

    override fun onStop() {
        if (Analisis.alCambiar === alCambiar) Analisis.alCambiar = null // puede haberlo cogido ya otra pantalla
        super.onStop()
    }
}
