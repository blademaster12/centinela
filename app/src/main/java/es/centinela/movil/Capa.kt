package es.centinela.movil

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import es.centinela.nucleo.Nivel
import es.centinela.nucleo.Seccion
import kotlin.math.hypot

/** Cara de arriba, lado izquierdo y lado derecho de una capa. */
enum class Tono(val cara: Int, val izquierda: Int, val derecha: Int) {
    AZUL(0xff8fb4ff.toInt(), 0xff5c86e8.toInt(), 0xff3d63c4.toInt()),
    ROJO(0xffff9c90.toInt(), 0xffe4574a.toInt(), 0xffb93a30.toInt()),
    AMBAR(0xffffdf9e.toInt(), 0xffd9a441.toInt(), 0xffa87820.toInt()),
    VERDE(0xff8ff0e2.toInt(), 0xff3fb9a8.toInt(), 0xff2a8c80.toInt()),
    GRIS(0xff3c538f.toInt(), 0xff2c4079.toInt(), 0xff213264.toInt()),
    BLANCO(0xffffffff.toInt(), 0xffc9d8f7.toInt(), 0xff9db3e0.toInt()),
}

/** El mismo color significa lo mismo en todas las pantallas. Azul: todavía sin mirar. */
fun tono(n: Nivel?): Tono = when (n) {
    Nivel.BIEN -> Tono.VERDE
    Nivel.REVISA -> Tono.AMBAR
    Nivel.RIESGO -> Tono.ROJO
    Nivel.DESCONOCIDO -> Tono.GRIS
    null -> Tono.AZUL
}

/** Dibuja una losa en perspectiva con el relieve de su sección. */
class Losa {
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trazo = Path()
    private val matriz = Matrix()

    /** [x], [y]: centro de la cara; [w]: media anchura; [d]: medio fondo; [g]: grosor. [s] null dibuja una barra con [hecho]. */
    fun dibujar(c: Canvas, x: Float, y: Float, w: Float, d: Float, g: Float, t: Tono, s: Seccion?, hecho: Float = 0f) {
        pincel.style = Paint.Style.FILL
        for ((lado, color) in listOf(-1 to t.izquierda, 1 to t.derecha)) {
            trazo.rewind()
            trazo.moveTo(x + lado * w, y)
            trazo.lineTo(x, y + d)
            trazo.lineTo(x, y + d + g)
            trazo.lineTo(x + lado * w, y + g)
            trazo.close()
            pincel.color = color
            c.drawPath(trazo, pincel)
        }
        pincel.color = t.cara
        c.drawPath(rombo(x, y, w, d, g / 4), pincel)

        // Plano de la cara: de 0 a 100 en cada lado del rombo.
        matriz.setValues(floatArrayOf(w / 100, -w / 100, x, d / 100, d / 100, y - d, 0f, 0f, 1f))
        c.save()
        c.concat(matriz)
        pincel.color = t.derecha
        if (s == null) barra(c, hecho) else relieve(c, s)
        c.restore()
    }

    private fun rombo(x: Float, y: Float, w: Float, d: Float, r: Float): Path {
        val puntos = listOf(x to y - d, x + w to y, x to y + d, x - w to y)
        trazo.rewind()
        for (i in 0..3) {
            val (px, py) = puntos[i]
            fun hacia(otro: Pair<Float, Float>): Pair<Float, Float> {
                val largo = hypot(otro.first - px, otro.second - py)
                return px + (otro.first - px) / largo * r to py + (otro.second - py) / largo * r
            }
            val a = hacia(puntos[(i + 3) % 4])
            val b = hacia(puntos[(i + 1) % 4])
            if (i == 0) trazo.moveTo(a.first, a.second) else trazo.lineTo(a.first, a.second)
            trazo.quadTo(px, py, b.first, b.second)
        }
        trazo.close()
        return trazo
    }

    private fun caja(c: Canvas, x: Int, y: Int, an: Int, al: Int, r: Float = 3f) =
        c.drawRoundRect(x.toFloat(), y.toFloat(), (x + an).toFloat(), (y + al).toFloat(), r, r, pincel)

    private fun barra(c: Canvas, hecho: Float) {
        pincel.alpha = 90
        caja(c, 16, 42, 68, 16, 5f)
        pincel.alpha = 255
        if (hecho > 0f) caja(c, 16, 42, (68 * hecho).toInt().coerceAtLeast(10), 16, 5f)
    }

    private fun relieve(c: Canvas, s: Seccion) {
        when (s) {
            Seccion.AJUSTES -> {
                pincel.alpha = 72
                caja(c, 10, 10, 80, 80, 4f)
                pincel.alpha = 255
                caja(c, 18, 44, 30, 12)
            }
            Seccion.APPS -> for (i in 0..3) for (j in 0..3) caja(c, 13 + i * 20, 13 + j * 20, 14, 14)
            Seccion.PARCHES -> listOf(52, 72, 40, 62).forEachIndexed { i, largo -> caja(c, 14, 17 + i * 18, largo, 8) }
            Seccion.KERNEL -> {
                pincel.style = Paint.Style.STROKE
                pincel.strokeWidth = 16f
                c.drawCircle(50f, 50f, 28f, pincel)
                pincel.style = Paint.Style.FILL
            }
            Seccion.ARRANQUE -> {
                caja(c, 30, 30, 40, 40)
                for (i in 0..3) {
                    caja(c, 33 + i * 10, 12, 4, 14, 0f)
                    caja(c, 33 + i * 10, 74, 4, 14, 0f)
                    caja(c, 12, 33 + i * 10, 14, 4, 0f)
                    caja(c, 74, 33 + i * 10, 14, 4, 0f)
                }
            }
            Seccion.REGISTRO -> {
                caja(c, 38, 66, 24, 22)
                caja(c, 48, 18, 4, 44, 0f)
            }
        }
    }
}

/** Una sola capa, para encabezar una pantalla. Es adorno: el texto de al lado dice lo mismo. */
class VistaCapa(ctx: Context, private val seccion: Seccion, private var tono: Tono) : View(ctx) {
    private val losa = Losa()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun poner(t: Tono) {
        tono = t
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = minOf(width / 2f, height / 1.18f)
        losa.dibujar(c, width / 2f, w * .51f, w, w * .51f, w * .15f, tono, seccion)
    }
}

/** El móvil en capas: cada hija es una fila de texto y a su izquierda se dibuja su losa. Va de arriba abajo. */
class Pila(ctx: Context, private val media: Float) : LinearLayout(ctx) {
    private val losa = Losa()
    private val guia = Paint(Paint.ANTI_ALIAS_FLAG)
    private var capas: List<Triple<Seccion, Tono, Int>> = emptyList()
    private val px = resources.displayMetrics.density

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        clipToPadding = false
    }

    /** Sección, tono y color de la guía de cada fila. */
    fun poner(c: List<Triple<Seccion, Tono, Int>>) {
        capas = c
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        // De abajo arriba, para que cada una tape a la de debajo.
        for (i in minOf(childCount, capas.size) - 1 downTo 0) {
            val fila = getChildAt(i)
            val y = (fila.top + fila.bottom) / 2f
            val (seccion, tono, color) = capas[i]
            losa.dibujar(c, media, y - 6 * px, media, media * .51f, 12 * px, tono, seccion)
            guia.color = color
            guia.strokeWidth = 2 * px
            c.drawCircle(media * 2, y, 4 * px, guia)
            c.drawLine(media * 2, y, media * 2 + 22 * px, y, guia)
        }
    }
}

/** Movimiento de sube y baja que se para con las animaciones del sistema apagadas o fuera de pantalla. */
abstract class VistaViva(ctx: Context) : View(ctx) {
    protected var vaiven = 0f
        private set
    private var animador: ValueAnimator? = null
    var viva = false
        set(v) {
            field = v
            ajustar()
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ajustar()
    }

    override fun onDetachedFromWindow() {
        animador?.cancel()
        animador = null
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(v: Int) {
        super.onWindowVisibilityChanged(v)
        ajustar()
    }

    private fun ajustar() {
        val debe = viva && isAttachedToWindow && windowVisibility == VISIBLE && ValueAnimator.areAnimatorsEnabled()
        if (debe == (animador != null)) return
        animador?.cancel()
        animador = null
        vaiven = 0f
        if (debe) {
            animador = ValueAnimator.ofFloat(-1f, 1f).apply {
                duration = 1500
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    vaiven = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        invalidate()
    }
}

/** Las seis capas mientras se analizan: las hechas abajo con su color, la actual separada en blanco y el resto en gris. */
class VistaEscaneo(ctx: Context) : VistaViva(ctx) {
    private val losa = Losa()
    private var actual = 0
    private var tonos: List<Tono> = emptyList()

    fun poner(actual: Int, tonos: List<Tono>) {
        this.actual = actual
        this.tonos = tonos
        contentDescription = "Capa ${minOf(actual + 1, Analisis.CAPAS.size)} de ${Analisis.CAPAS.size}"
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val n = Analisis.CAPAS.size
        val w = minOf(width * .42f, height * .30f)
        val d = w * .51f
        val g = w * .105f
        // La actual lleva hueco por los dos lados: son n - 1 pasos más dos medios.
        val paso = (height - 2 * d - 2 * g) / n
        for (i in 0 until n) {
            val hueco = if (i < actual) 0f else if (i == actual) .5f else 1f
            val y = height - d - g * 1.5f - (i + hueco) * paso + if (i == actual) vaiven * paso * .12f else 0f
            val t = if (i < actual) tonos.getOrElse(i) { Tono.GRIS } else if (i == actual) Tono.BLANCO else Tono.GRIS
            losa.dibujar(c, width / 2f, y, w, d, g, t, Analisis.CAPAS[i])
        }
    }
}

/** La versión nueva bajando hacia el móvil. */
class VistaPieza(ctx: Context) : VistaViva(ctx) {
    private val losa = Losa()
    private val guia = Paint(Paint.ANTI_ALIAS_FLAG)
    private var hecho: Int? = null

    /** [porcentaje]: null si no se está descargando. */
    fun poner(porcentaje: Int?) {
        hecho = porcentaje
        contentDescription = porcentaje?.let { "Descargado el $it por ciento" }
        importantForAccessibility = if (porcentaje == null) IMPORTANT_FOR_ACCESSIBILITY_NO else IMPORTANT_FOR_ACCESSIBILITY_YES
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val p = hecho
        val w = minOf(width * .41f, height * .40f)
        val d = w * .51f
        val g = w * .115f
        val x = width / 2f
        val quieta = p == null && !viva
        // Sin descarga solo hay dos capas: van centradas.
        val abajo = if (quieta) height / 2f + d * .4f else height - d - g * 1.5f
        val tapa = abajo - d * .75f
        losa.dibujar(c, x, abajo, w, d, g, Tono.AZUL, Seccion.ARRANQUE)
        if (quieta) {
            losa.dibujar(c, x, tapa, w, d, g, Tono.AZUL, Seccion.APPS)
            return
        }
        losa.dibujar(c, x, tapa, w, d, g, if (p == null) Tono.GRIS else Tono.AZUL, Seccion.APPS)
        // Cuanto más se ha descargado, más cerca está de encajar.
        val alto = d + g / 2
        val y = alto + (tapa - g * 3 - alto) * .55f * (p ?: 0) / 100f + vaiven * d * .1f
        guia.color = 0xffb8c9f2.toInt()
        for (lado in listOf(-w, w)) {
            var t = y + g * 1.4f
            while (t < tapa - g) {
                c.drawCircle(x + lado, t, resources.displayMetrics.density, guia)
                t += 9 * resources.displayMetrics.density
            }
        }
        losa.dibujar(c, x, y, w, d, g, if (p == null) Tono.BLANCO else Tono.VERDE, null, (p ?: 0) / 100f)
    }
}
