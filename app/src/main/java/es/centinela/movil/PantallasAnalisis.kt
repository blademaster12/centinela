package es.centinela.movil

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import es.centinela.nucleo.Clase
import es.centinela.nucleo.Nivel
import es.centinela.nucleo.Resultado
import es.centinela.nucleo.Seccion
import es.centinela.nucleo.peorDe
import es.centinela.nucleo.porGravedad
import es.centinela.nucleo.resumir
import es.centinela.nucleo.tituloResultado
import java.text.DateFormat
import java.util.Date

/** Por qué ya no vale un análisis, o null si sigue siendo reciente. */
fun antiguo(ctx: Context, hecho: Analisis.Hecho): String? = when {
    hecho.caducado -> "Después has abierto los ajustes, y algo puede haber cambiado."
    Diario(ctx).leer().eventos.lastOrNull() != hecho.ultimoEvento -> "Después se han apuntado cosas en el registro."
    System.currentTimeMillis() - hecho.hora !in 0..3_600_000L -> "Las cosas pueden haber cambiado."
    else -> null
}

fun cuando(hora: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(hora))

fun informe(hecho: Analisis.Hecho): String = buildString {
    appendLine("Informe de Centinela. Análisis del ${cuando(hecho.hora)}")
    appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
    appendLine(resumir(hecho.resultados).frase)
    for (r in hecho.resultados) {
        appendLine()
        appendLine("[${r.nivel.texto}] ${r.seccion.titulo}: ${r.titulo}")
        appendLine(r.detalle)
        if (r.consejo.isNotEmpty()) appendLine("Qué hacer: ${r.consejo}")
    }
}

/** Solo el análisis en marcha, capa por capa. */
class PantallaEscaneo : Hoja() {
    private lateinit var titulo: TextView
    private lateinit var vista: VistaEscaneo
    private lateinit var que: TextView
    private lateinit var visto: TextView
    private val reloj = Handler(Looper.getMainLooper())

    /** Capa que se enseña. Algunas duran milésimas: se da tiempo a leer cada una. */
    private var mostrada = -1
    private var esperando = false

    /** El análisis que se está viendo: si ya es otro, esta pantalla no lo repasa. */
    private var mio = 0
    private val alCambiar: () -> Unit = { if (!esperando) avanzar() }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        title = "Análisis"
        titulo = cabecera("", "Parar") {
            Analisis.parar()
            volver()
        }.apply {
            minLines = 2
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        vista = VistaEscaneo(this).apply { minimumHeight = dp(300) }
        columna.addView(vista, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300), 1f).apply { topMargin = dp(8) })
        que = negrita("")
        columna.addView(que, ancho(18))
        visto = parrafo("")
        columna.addView(visto.apply { minLines = 2 }, ancho(4))
        if (estado == null && !Analisis.enCurso) Analisis.lanzar(applicationContext, redPermitida)
        mio = Analisis.turno
    }

    private fun avanzar() {
        if (isFinishing) return
        if (!Analisis.enCurso && (Analisis.parciales.isEmpty() || Analisis.turno != mio)) return volver()
        if (Analisis.turno != mio) {
            mio = Analisis.turno
            mostrada = -1
        }
        if (mostrada < hechas()) mostrada++
        if (mostrada == Analisis.CAPAS.size) {
            abrir(PantallaResultado::class.java)
            finish()
            return
        }
        pintar()
        esperando = true
        reloj.postDelayed({
            esperando = false
            if (mostrada < hechas()) avanzar()
        }, 600)
    }

    private fun hechas() = if (Analisis.enCurso) Analisis.CAPAS.indexOf(Analisis.actual) else Analisis.CAPAS.size

    private fun pintar() {
        val capa = Analisis.CAPAS[mostrada]
        titulo.text = ENTRADA.getValue(capa)
        que.text = "${mostrada + 1} de ${Analisis.CAPAS.size}. ${QUE_MIRA.getValue(capa)}"
        vista.poner(mostrada, Analisis.CAPAS.take(mostrada).map { s ->
            tono(Analisis.parciales.peorDe(s)?.nivel)
        })
        val anterior = Analisis.CAPAS.getOrNull(mostrada - 1)
        val peor = anterior?.let { Analisis.parciales.peorDe(it) }
        visto.text = if (anterior == null || peor == null) "" else "${anterior.capa}: ${peor.titulo}"
        visto.setTextColor(colorTexto(peor?.nivel))
    }

    override fun onStart() {
        super.onStart()
        vista.viva = true
        Analisis.alCambiar = alCambiar
        avanzar()
    }

    override fun onStop() {
        reloj.removeCallbacksAndMessages(null)
        esperando = false
        vista.viva = false
        if (Analisis.alCambiar === alCambiar) Analisis.alCambiar = null
        super.onStop()
    }

    private companion object {
        val ENTRADA = mapOf(
            Seccion.REGISTRO to "Repasando el USB",
            Seccion.ARRANQUE to "Preguntando al chip",
            Seccion.KERNEL to "Mirando el kernel",
            Seccion.PARCHES to "Contando parches",
            Seccion.APPS to "Mirando tus apps",
            Seccion.AJUSTES to "Mirando tus ajustes",
        )
        val QUE_MIRA = mapOf(
            Seccion.REGISTRO to "Conexiones y reinicios",
            Seccion.ARRANQUE to "Si el sistema es el original",
            Seccion.KERNEL to "Versión instalada y publicada",
            Seccion.PARCHES to "Fallos sin corregir",
            Seccion.APPS to "Apps espía y permisos delicados",
            Seccion.AJUSTES to "Bloqueo, cifrado y depuración",
        )
    }
}

/** Lo que hay que arreglar primero y, debajo, el resto. */
class PantallaResultado : Hoja() {
    override fun onStart() {
        super.onStart()
        columna.removeAllViews()
        val hecho = Analisis.ultimo ?: return volver()
        val res = hecho.resultados
        cabecera(tituloResultado(res), "Inicio", ::irAlInicio)
        columna.addView(parrafo(resumir(res).frase), ancho(10))
        val viejo = antiguo(this, hecho)
        if (viejo != null) {
            columna.addView(negrita("Este análisis es antiguo, del ${cuando(hecho.hora)}. $viejo", AMBAR), ancho(10))
            columna.addView(repetir(), ancho(14))
        }

        // Primero las señales de intrusión y después las puertas abiertas.
        res.filter { it.nivel == Nivel.RIESGO }.sortedBy { it.clase != Clase.SENAL }.forEach { columna.addView(grave(it, viejo != null), ancho(26)) }
        grupo("Para revisar", res, Nivel.REVISA, AMBAR)
        grupo("Sin poder comprobar", res, Nivel.DESCONOCIDO, SUAVE)
        grupo("Bien", res, Nivel.BIEN, SUAVE)

        columna.addView(parrafo("Busco indicios. Un spyware metido en el sistema puede engañarme, así que no puedo demostrar que el móvil esté limpio.", tam = 15f), ancho(26))
        columna.addView(View(this), relleno())
        if (viejo == null) columna.addView(repetir(), ancho(22))
        columna.addView(hueco("Compartir informe") { compartir(hecho) }, ancho(10))
    }

    private fun repetir() = boton("Analizar otra vez") {
        abrir(PantallaEscaneo::class.java)
        finish()
    }

    private fun grave(r: Resultado, viejo: Boolean): View = LinearLayout(this).apply {
        orientation = if (letraGrande) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        addView(VistaCapa(this@PantallaResultado, r.seccion, if (viejo) Tono.GRIS else Tono.ROJO), LinearLayout.LayoutParams(dp(122), dp(82)).apply { marginEnd = dp(18); topMargin = dp(4) })
        addView(vertical().apply {
            addView(negrita(r.seccion.capa, ROSA, 15f), ancho())
            addView(subtitulo(r.titulo), ancho(2))
            r.accion?.let { a -> addView(boton(a.texto, CORAL, MARINO, 48, 15f) { hacer(r) }, ajustado(12)) }
            addView(enlace("Ver por qué") { verCapa(r) }, ajustado(2))
        }, peso(1f))
    }

    private fun ajustado(arriba: Int) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(arriba) }

    private fun grupo(nombre: String, res: List<Resultado>, n: Nivel, color: Int) {
        val suyos = res.filter { it.nivel == n }
        if (suyos.isEmpty()) return
        columna.addView(subtitulo(nombre), ancho(30))
        suyos.forEachIndexed { i, r -> columna.addView(fila(r.titulo, r.seccion.capa, color) { verCapa(r) }, ancho(if (i == 0) 10 else 0)) }
    }

    private fun verCapa(r: Resultado) = abrir(PantallaCapa::class.java) { putExtra(PantallaCapa.CAPA, r.seccion.name) }

    private fun compartir(hecho: Analisis.Hecho) {
        AlertDialog.Builder(this)
            .setMessage("El informe incluye el modelo del móvil, nombres de apps y el registro USB. Compártelo solo con quien confíes.")
            .setPositiveButton("Seguir") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, informe(hecho)), null))
            }
            .setNegativeButton("Cancelar", null).show()
    }
}

/** Todo lo que se sabe de una capa. */
class PantallaCapa : Hoja() {
    override fun onStart() {
        super.onStart()
        columna.removeAllViews()
        val s = Seccion.entries.find { it.name == intent.getStringExtra(CAPA) } ?: return volver()
        val hecho = Analisis.ultimo ?: return volver()
        val suyos = hecho.resultados.filter { it.seccion == s }.porGravedad()
        cabecera(s.titulo)
        val viejo = antiguo(this, hecho)
        columna.addView(VistaCapa(this, s, if (viejo != null) Tono.GRIS else tono(suyos.firstOrNull()?.nivel)), ancho(18, dp(132)))
        columna.addView(
            if (viejo == null) parrafo("Análisis del ${cuando(hecho.hora)}.", tam = 15f)
            else negrita("Este análisis es antiguo, del ${cuando(hecho.hora)}. $viejo", AMBAR, 15f),
            ancho(14),
        )
        for (r in suyos) {
            columna.addView(negrita(r.nivel.texto.lowercase().replaceFirstChar { it.uppercase() }, colorTexto(r.nivel), 15f), ancho(26))
            columna.addView(subtitulo(r.titulo), ancho(2))
            columna.addView(parrafo(r.detalle).apply { setTextIsSelectable(true) }, ancho(6))
            if (r.consejo.isNotEmpty()) {
                columna.addView(negrita("Qué hacer"), ancho(12))
                columna.addView(parrafo(r.consejo), ancho(2))
            }
            r.accion?.let { a ->
                val grave = r.nivel == Nivel.RIESGO
                columna.addView(boton(a.texto, if (grave) CORAL else TECLA, if (grave) MARINO else CLARO, 50, 16f) { hacer(r) }, ancho(14))
            }
        }
    }

    companion object {
        const val CAPA = "capa"
    }
}
