package es.centinela.movil

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import es.centinela.nucleo.Nivel
import kotlin.math.min

/** Portada: una torre vigía cuyo farol enseña cómo ha ido el análisis. El texto dice siempre lo mismo que el color. */
class Portada(ctx: Context, noche: Boolean, alAnalizar: () -> Unit) : FrameLayout(ctx) {
    val cielo = if (noche) AZUL else ORO
    private val tinta = if (noche) CAL else AZUL
    private val haz = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (noche) 0xff2b4470.toInt() else 0xffffd969.toInt() }
    private val suelo = Paint().apply { color = if (noche) 0xff0c172b.toInt() else 0xffd99a0b.toInt() }
    private val luz = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AZUL }
    private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = resources.getFont(R.font.bebas_neue)
        color = tinta
    }
    private val torre = requireNotNull(ctx.getDrawable(R.drawable.torre))
    private val caja = Rect()
    private val trazo = Path()
    private val hueco = Path().apply {
        moveTo(62f, 75f)
        lineTo(62f, 45f)
        arcTo(62f, 31f, 90f, 59f, 180f, 180f, false)
        lineTo(90f, 75f)
        close()
    }
    private var encendida = false
    private var analizando = false
    private var vaiven = 0f
    private var barrido: ValueAnimator? = null

    private val estado = TextView(ctx).apply {
        textSize = 20f
        setTextColor(tinta)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val analizar = Button(ctx).apply {
        textSize = 18f
        isAllCaps = false
        stateListAnimator = null
        minHeight = dp(56).toInt()
        setTextColor(if (noche) AZUL else CAL)
        val fondo = GradientDrawable().apply {
            cornerRadius = dp(6)
            setColor(if (noche) ORO else AZUL)
        }
        background = RippleDrawable(ColorStateList.valueOf(0x55ffffff), fondo, null)
        setOnClickListener { alAnalizar() }
    }

    init {
        setBackgroundColor(cielo)
        setWillNotDraw(false)
        addView(estado, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        addView(analizar, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.LEFT))
    }

    /** [nivel] null: todavía no hay resultado. */
    fun poner(texto: String, boton: String, analizando: Boolean, nivel: Nivel?) {
        this.analizando = analizando
        if (estado.text.toString() != texto) estado.text = texto
        analizar.text = boton
        analizar.isEnabled = !analizando
        analizar.alpha = if (analizando) 0.6f else 1f
        encendida = analizando || nivel != null
        luz.color = when {
            analizando -> CAL
            nivel == null -> AZUL
            else -> when (nivel) {
                Nivel.BIEN -> 0xff7be0a6.toInt()
                Nivel.REVISA -> 0xffffd34d.toInt()
                Nivel.RIESGO -> 0xffff5a47.toInt()
                Nivel.DESCONOCIDO -> 0xffc9d2e0.toInt()
            }
        }
        if (analizando) barrer() else parar()
        invalidate()
    }

    private fun barrer() {
        if (barrido != null || windowVisibility != View.VISIBLE || !ValueAnimator.areAnimatorsEnabled()) return
        barrido = ValueAnimator.ofFloat(0f, 1f, 0f, -1f, 0f).apply {
            duration = 3200
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                vaiven = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun parar() {
        barrido?.cancel()
        barrido = null
        vaiven = 0f
    }

    /** Se llama al aparecer y al irse a segundo plano: no gasta batería cuando no se ve. */
    override fun onWindowVisibilityChanged(visible: Int) {
        super.onWindowVisibilityChanged(visible)
        if (visible == View.VISIBLE && analizando) barrer() else parar()
    }

    override fun onDetachedFromWindow() {
        parar()
        super.onDetachedFromWindow()
    }

    private var izquierda = 0f
    private var util = 0f
    private var altoLetra = 0f
    private var altoSuelo = 0f

    override fun onMeasure(anchoSpec: Int, altoSpec: Int) {
        val ancho = MeasureSpec.getSize(anchoSpec)
        // En apaisado o tableta no crece sin fin: se centra.
        util = min(ancho.toFloat(), dp(460)) - 2 * dp(MARGEN)
        izquierda = (ancho - util) / 2
        letra.textSize = 100f
        letra.getTextBounds(NOMBRE, 0, NOMBRE.length, caja)
        letra.textSize = 100f * util / caja.width()
        letra.getTextBounds(NOMBRE, 0, NOMBRE.length, caja)
        altoLetra = caja.height().toFloat()

        (estado.layoutParams as LayoutParams).apply {
            width = (util - dp(ALTO_TORRE) * 100 / 340 - dp(16)).toInt() // la torre ocupa 100 de sus 160 de ancho
            leftMargin = izquierda.toInt()
            topMargin = (arribaTorre() + dp(104)).toInt()
        }
        (analizar.layoutParams as LayoutParams).apply {
            width = util.toInt()
            leftMargin = izquierda.toInt()
            bottomMargin = dp(14).toInt()
        }
        // Con la letra del sistema muy grande, la portada crece para que el botón no tape el texto.
        val exacto = MeasureSpec.makeMeasureSpec(util.toInt(), MeasureSpec.EXACTLY)
        val libre = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        estado.measure(MeasureSpec.makeMeasureSpec(estado.layoutParams.width, MeasureSpec.EXACTLY), libre)
        analizar.measure(exacto, libre)
        altoSuelo = analizar.measuredHeight + 2 * dp(14)
        val finTexto = (estado.layoutParams as LayoutParams).topMargin + estado.measuredHeight + dp(12)
        val alto = maxOf(arribaTorre() + dp(ALTO_TORRE), finTexto) + altoSuelo
        super.onMeasure(anchoSpec, MeasureSpec.makeMeasureSpec(alto.toInt(), MeasureSpec.EXACTLY))
    }

    private fun arribaTorre() = dp(16) + altoLetra + dp(18)

    override fun onDraw(c: Canvas) {
        val escala = dp(ALTO_TORRE) / 340f
        val x = izquierda + util - 130 * escala // su borde derecho cae en el margen
        val y = height - altoSuelo - dp(ALTO_TORRE)
        if (encendida) {
            val fx = x + 76 * escala
            val fy = y + 52 * escala
            val mueve = vaiven * dp(60)
            trazo.rewind()
            trazo.moveTo(fx, fy)
            trazo.lineTo(0f, fy + dp(10) + mueve)
            trazo.lineTo(0f, fy + dp(215) + mueve)
            trazo.close()
            c.drawPath(trazo, haz)
        }
        c.drawRect(0f, height - altoSuelo, width.toFloat(), height.toFloat(), suelo)
        c.drawText(NOMBRE, izquierda - caja.left, dp(16) - caja.top, letra)
        c.save()
        c.translate(x, y)
        c.scale(escala, escala)
        torre.setBounds(0, 0, 160, 340)
        torre.draw(c)
        c.drawPath(hueco, luz)
        c.restore()
    }

    private fun dp(n: Int) = n * resources.displayMetrics.density

    private companion object {
        const val NOMBRE = "CENTINELA"
        const val MARGEN = 20
        const val ALTO_TORRE = 300
        const val ORO = 0xfff4b81c.toInt()
        const val AZUL = 0xff14233f.toInt()
        const val CAL = 0xfffff1cc.toInt()
    }
}
