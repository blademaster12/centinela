package es.centinela.movil

import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import es.centinela.nucleo.Accion
import es.centinela.nucleo.Nivel
import es.centinela.nucleo.Resultado
import es.centinela.nucleo.Seccion

const val MARINO = 0xff0d1a40.toInt()
const val CLARO = 0xffeaf2ff.toInt()
const val SUAVE = 0xffcfdcfa.toInt()
const val GUIA = 0xffb8c9f2.toInt()
const val CORAL = 0xffff7466.toInt()
const val ROSA = 0xffffb1a8.toInt()
const val AMBAR = 0xffffd98a.toInt()
const val RAYA = 0xff4761b0.toInt()
const val TECLA = 0xff2b4494.toInt()

/** Nombre corto de cada capa. */
val Seccion.capa: String
    get() = when (this) {
        Seccion.PARCHES -> "Parches"
        Seccion.KERNEL -> "Kernel"
        Seccion.ARRANQUE -> "Arranque"
        Seccion.AJUSTES -> "Ajustes"
        Seccion.APPS -> "Apps"
        Seccion.REGISTRO -> "USB"
    }

fun colorTexto(n: Nivel?): Int = when (n) {
    Nivel.RIESGO -> ROSA
    Nivel.REVISA -> AMBAR
    Nivel.BIEN -> Tono.VERDE.cara
    else -> GUIA
}

/** Lo común a todas las pantallas: fondo, márgenes, letra y piezas. */
abstract class Hoja : Activity() {
    protected lateinit var columna: LinearLayout
    private val titular: Typeface by lazy { resources.getFont(R.font.archivo_titulo) }
    private val normal: Typeface by lazy { resources.getFont(R.font.archivo_texto) }
    private val fuerte: Typeface by lazy { resources.getFont(R.font.archivo_fuerte) }

    /** Con letra muy grande, lo que va en fila pasa a columna. */
    protected val letraGrande: Boolean get() = resources.configuration.fontScale > 1.3f

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        columna = vertical().apply { setPadding(0, dp(12), 0, dp(20)) } // dentro, para que nada pase bajo el reloj ni los botones
        val desliza = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(columna, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        pantallaCompleta(desliza)
        setContentView(desliza)
    }

    override fun onStart() {
        super.onStart()
        aLaVista++
    }

    override fun onStop() {
        aLaVista--
        super.onStop()
    }

    /** Dibuja hasta los bordes y se aparta de lo que ocupan las barras del sistema. */
    @Suppress("DEPRECATION") // lo nuevo pide Android 11
    private fun pantallaCompleta(v: View) {
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        v.setOnApplyWindowInsetsListener { _, i ->
            v.setPadding(
                i.systemWindowInsetLeft + dp(26), i.systemWindowInsetTop,
                i.systemWindowInsetRight + dp(26), i.systemWindowInsetBottom,
            )
            i
        }
    }

    protected fun abrir(pantalla: Class<out Activity>, preparar: Intent.() -> Unit = {}) =
        startActivity(Intent(this, pantalla).apply(preparar))

    /** Vuelve al inicio aunque haya otras pantallas en medio. */
    protected fun irAlInicio() {
        startActivity(Intent(this, Pantalla::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    /** Desde un aviso no hay pantalla anterior: se abre el inicio. */
    protected fun volver() {
        if (isTaskRoot) abrir(Pantalla::class.java)
        finish()
    }

    /** Enlace de vuelta y título. Devuelve el título. */
    protected fun cabecera(titulo: String, vuelta: String = "Volver", alVolver: () -> Unit = ::volver): TextView {
        if (titulo.isNotEmpty()) title = titulo // lo que anuncia TalkBack al entrar
        columna.addView(enlace(vuelta, alVolver).apply {
            val flecha = resources.getDrawable(R.drawable.ic_vuelta, theme)
            flecha.setBounds(0, 0, dp(20), dp(20))
            setCompoundDrawablesRelative(flecha, null, null, null)
            compoundDrawablePadding = dp(8)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return titulo(titulo).also { columna.addView(it, ancho(4)) }
    }

    protected fun titulo(t: String) = texto(t, 34f, CLARO, titular).apply {
        setLineSpacing(0f, .98f)
        hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NORMAL
        marcarTitulo(this)
    }

    protected fun subtitulo(t: String, tam: Float = 20f) = texto(t, tam, CLARO, titular).also(::marcarTitulo)

    protected fun parrafo(t: String, color: Int = SUAVE, tam: Float = 16f) = texto(t, tam, color, normal).apply { setLineSpacing(0f, 1.12f) }

    protected fun negrita(t: String, color: Int = CLARO, tam: Float = 16f) = texto(t, tam, color, fuerte)

    private fun marcarTitulo(v: View) {
        if (Build.VERSION.SDK_INT >= 28) v.isAccessibilityHeading = true
    }

    private fun texto(t: String, tam: Float, color: Int, letra: Typeface) = TextView(this).apply {
        text = t
        textSize = tam
        setTextColor(color)
        typeface = letra
    }

    protected fun boton(t: String, fondo: Int = CLARO, tinta: Int = MARINO, alto: Int = 58, tam: Float = 18f, estrecha: Boolean = false, f: () -> Unit) = Button(this).apply {
        text = t
        textSize = tam
        isAllCaps = false
        typeface = if (estrecha) fuerte else titular
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(if (tinta == MARINO) 0xff4a5a86.toInt() else GUIA, tinta)))
        minHeight = dp(alto)
        minimumHeight = dp(alto)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(16), dp(8), dp(16), dp(8))
        stateListAnimator = null
        background = tecla(fondo)
        setOnClickListener { f() }
    }

    protected fun hueco(t: String, f: () -> Unit) = boton(t, 0, CLARO, f = f).apply {
        background = tecla(0, borde = true)
    }

    protected fun enlace(t: String, f: () -> Unit) = negrita(t).apply {
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        background = pulsable()
        setPadding(0, 0, dp(10), 0)
        tocar(this, f)
    }

    protected fun tocar(v: View, f: () -> Unit) {
        v.setOnClickListener { f() }
        v.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        })
    }

    private fun tecla(color: Int, borde: Boolean = false): Drawable {
        val forma = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(color)
            if (borde) setStroke(dp(2), CLARO)
        }
        val mascara = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(MARINO)
        }
        return RippleDrawable(ColorStateList.valueOf(0x40808fb0), forma, mascara)
    }

    protected fun pulsable(): Drawable = RippleDrawable(ColorStateList.valueOf(0x33ffffff), null, ColorDrawable(MARINO))

    /** Fila de dos textos con raya encima. Con [f] se puede tocar. */
    protected fun fila(izquierda: String, derecha: String, color: Int = SUAVE, f: (() -> Unit)? = null): View = LinearLayout(this).apply {
        orientation = if (letraGrande) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = if (letraGrande) Gravity.START else Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        setPadding(0, dp(12), 0, dp(12))
        background = raya(f != null)
        addView(negrita(izquierda), peso(1f))
        if (derecha.isNotEmpty()) addView(parrafo(derecha, color, 15f).apply {
            if (!letraGrande) {
                maxWidth = dp(150)
                gravity = Gravity.END
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = if (letraGrande) 0 else dp(14) })
        if (f != null) tocar(this, f)
    }

    private fun raya(toca: Boolean): Drawable {
        val linea = android.graphics.drawable.LayerDrawable(arrayOf(ColorDrawable(RAYA))).apply {
            setLayerGravity(0, Gravity.TOP)
            setLayerHeight(0, dp(1))
        }
        return if (toca) RippleDrawable(ColorStateList.valueOf(0x33ffffff), linea, ColorDrawable(MARINO)) else linea
    }

    protected fun interruptor(t: String, puesto: Boolean, alCambiar: (Boolean) -> Unit) = Switch(this).apply {
        text = t
        textSize = 17f
        typeface = fuerte
        setTextColor(CLARO)
        minHeight = dp(56)
        val estados = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(estados, intArrayOf(Tono.VERDE.cara, GUIA))
        trackTintList = ColorStateList(estados, intArrayOf(Tono.VERDE.izquierda, RAYA))
        isChecked = puesto
        setOnCheckedChangeListener { _, v -> alCambiar(v) }
    }

    protected fun vertical() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    protected fun peso(p: Float) = if (letraGrande) ancho() else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, p)

    protected fun ancho(arriba: Int = 0, alto: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, alto).apply { topMargin = dp(arriba) }

    /** Ocupa lo que sobre, para empujar los botones abajo. */
    protected fun relleno() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)

    protected fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    /** Abre el primer ajuste que exista en este móvil. */
    protected fun abrirAjuste(vararg intentos: Intent) {
        for (i in intentos.toList() + Intent(Settings.ACTION_SETTINGS)) {
            try {
                startActivity(i)
                return
            } catch (_: ActivityNotFoundException) {
                // se prueba el siguiente
            } catch (_: SecurityException) {
                // algunos fabricantes lo tienen cerrado
            }
        }
        AlertDialog.Builder(this).setMessage("Este móvil no deja abrir sus ajustes desde aquí. Ábrelos tú.").setPositiveButton("Cerrar", null).show()
    }

    protected fun verApp(paquete: String) {
        Analisis.caducar()
        abrirAjuste(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$paquete")))
    }

    protected fun abrirAjustePorNombre(accion: String) {
        Analisis.caducar()
        abrirAjuste(Intent(accion))
    }

    protected fun hacer(r: Resultado) {
        if (r.accion != Accion.VIGILANCIA) Analisis.caducar()
        when (r.accion) {
            Accion.ACTUALIZAR_SISTEMA -> abrirAjuste(Intent("android.settings.SYSTEM_UPDATE_SETTINGS"), Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
            Accion.DESARROLLADOR -> abrirAjuste(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            Accion.SEGURIDAD -> abrirAjuste(Intent(Settings.ACTION_SECURITY_SETTINGS))
            Accion.BLOQUEO -> abrirAjuste(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD), Intent(Settings.ACTION_SECURITY_SETTINGS))
            Accion.VIGILANCIA -> abrir(PantallaVigilancia::class.java)
            Accion.VER_APP -> r.paquete?.let(::verApp)
            null -> Unit
        }
    }

    companion object {
        /** Pantallas de Centinela visibles. Solo se cambia en el hilo principal. */
        @Volatile
        var aLaVista = 0
            private set
    }
}

/** Mismo nombre que usaban las versiones anteriores, para no perder lo que eligió el usuario. */
private fun opciones(ctx: Context) = ctx.getSharedPreferences("Pantalla", Context.MODE_PRIVATE)

var Context.redPermitida: Boolean
    get() = opciones(this).getBoolean("red", true)
    set(v) = opciones(this).edit().putBoolean("red", v).apply()
