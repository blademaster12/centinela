package es.centinela.movil

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.LinearLayout
import es.centinela.nucleo.Evento
import es.centinela.nucleo.Seccion
import es.centinela.nucleo.Tipo
import es.centinela.nucleo.alertas
import es.centinela.nucleo.APPS_VIGILAR
import es.centinela.nucleo.cambiadas
import es.centinela.nucleo.contestar
import es.centinela.nucleo.esConexion
import es.centinela.nucleo.describir
import es.centinela.nucleo.nombre
import es.centinela.nucleo.pendientes
import es.centinela.nucleo.respuestas
import es.centinela.nucleo.hora

/** Encender la vigilancia, contestar a los avisos y leer el registro. */
class PantallaVigilancia : Hoja() {
    private val reloj = Handler(Looper.getMainLooper())
    private var pintado: Any? = null

    override fun onStart() {
        super.onStart()
        if (Diario(this).activada && !Vigilancia.enMarcha) esperar()
        Vigilancia.asegurar(this)
        pintar()
        mirar()
    }

    override fun onStop() {
        reloj.removeCallbacksAndMessages(null)
        super.onStop()
    }

    /** El servicio apunta y arranca por su cuenta: con la pantalla abierta se mira si algo ha cambiado. */
    private fun mirar() {
        reloj.postDelayed({
            if (estado() != pintado) pintar()
            mirar()
        }, 1000)
    }

    private var margen = 0L

    /** El servicio tarda un instante en arrancar: hasta entonces no se dice que esté parada. */
    private fun esperar() {
        margen = SystemClock.elapsedRealtime() + 5000
    }

    private fun estado() = listOf(Diario(this).marca(), Diario(this).activada, Vigilancia.enMarcha, SystemClock.elapsedRealtime() < margen)

    private fun pintar() {
        val ahora = System.currentTimeMillis()
        pintado = estado()
        val eventos = Diario(this).leer().eventos
        val activada = Diario(this).activada
        val enMarcha = Vigilancia.enMarcha
        val arrancando = activada && !enMarcha && SystemClock.elapsedRealtime() < margen
        columna.removeAllViews()
        val alertas = alertas(eventos, ahora)
        // Lo que se llama igual se pregunta junto.
        val preguntas = pendientes(eventos, ahora).groupBy(::nombre).values.toList()

        cabecera(
            when {
                alertas.isNotEmpty() -> "Mira esto primero"
                preguntas.size == 1 -> "¿Eras tú?"
                preguntas.isNotEmpty() -> "¿Eras tú? Hay ${preguntas.size} avisos"
                activada && enMarcha -> "Vigilo el USB"
                arrancando -> "Encendiendo la vigilancia"
                activada -> "La vigilancia está parada"
                else -> "Vigilancia apagada"
            },
        )
        val tono = when {
            alertas.any { it.tipo != Tipo.APP_CONTROL } -> Tono.ROJO
            alertas.isNotEmpty() -> Tono.AMBAR
            preguntas.isNotEmpty() -> Tono.AMBAR
            activada && enMarcha -> Tono.VERDE
            else -> Tono.GRIS
        }
        columna.addView(VistaCapa(this, Seccion.REGISTRO, tono), ancho(18, dp(132)))

        if (alertas.isNotEmpty()) {
            alertas.take(5).forEach { e ->
                columna.addView(negrita(if (e.tipo in APPS_VIGILAR) nombre(e) else "Dijiste que no eras tú: ${nombre(e)}", if (e.tipo == Tipo.APP_CONTROL) AMBAR else ROSA, 17f), ancho(20))
                columna.addView(parrafo("El ${hora(e.hora)}"), ancho(2))
            }
            if (alertas.size > 5) columna.addView(parrafo("Hay ${alertas.size - 5} más en el registro."), ancho(10))
            columna.addView(boton("Analizar el móvil", CORAL) { abrir(PantallaEscaneo::class.java) }, ancho(16))
        }
        preguntas.forEach(::ponerPregunta)

        val rectificadas = cambiadas(eventos).size
        if (rectificadas > 0) columna.addView(negrita("Respuestas que pasaron de «No fui yo» a «Era yo»: $rectificadas. Si no las cambiaste tú, alguien usó Centinela.", AMBAR), ancho(22))

        if (activada && !enMarcha && !arrancando) {
            columna.addView(negrita("Ahora mismo no estoy apuntando nada.", AMBAR), ancho(22))
            columna.addView(parrafo("He pedido a Android que la vuelva a poner en marcha. Si sigue parada, quita a Centinela el ahorro de batería en Ajustes, en Aplicaciones."), ancho(4))
        } else {
            columna.addView(
                parrafo(
                    if (activada) "Apunto cuándo conectan el móvil a un equipo, qué teclados y ratones se conectan y cuándo se reinicia, aunque esté bloqueado."
                    else "Al encenderla, apunto cuándo conectan el móvil a un equipo y cuándo se reinicia, aunque esté bloqueado. Necesita un aviso fijo y gasta algo de batería.",
                ),
                ancho(22),
            )
        }
        if (activada) {
            columna.addView(hueco("Apagar vigilancia") {
                Vigilancia.desactivar(this)
                pintar()
            }, ancho(16))
        } else {
            columna.addView(boton("Encender vigilancia") { encender() }, ancho(16))
        }

        columna.addView(subtitulo("Registro"), ancho(32))
        if (eventos.isEmpty()) {
            columna.addView(parrafo("Todavía no hay nada apuntado."), ancho(8))
            return
        }
        val dadas = respuestas(eventos)
        val ultimos = eventos.takeLast(200).asReversed()
        ultimos.forEachIndexed { i, e ->
            val dada = dadas[e.hora to nombre(e)]
            val estado = if (dada == null) "" else if (dada) "Eras tú" else "No fuiste tú"
            val tocar = if (esConexion(e)) ({ preguntar(e) }) else null
            columna.addView(fila(describir(e), estado, if (dada == false) ROSA else SUAVE, tocar), ancho(if (i == 0) 10 else 0))
        }
        if (eventos.size > ultimos.size) columna.addView(parrafo("Se ven las ${ultimos.size} últimas de ${eventos.size}.", tam = 15f), ancho(8))
        columna.addView(hueco("Borrar registro") { borrar() }, ancho(24))
    }

    private fun ponerPregunta(veces: List<Evento>) {
        val e = veces.first()
        val cuales = if (veces.size == 1) "El ${hora(e.hora)}, con el móvil bloqueado"
        else "${veces.size} veces con el móvil bloqueado: ${veces.take(4).joinToString(", ") { hora(it.hora) }}${if (veces.size > 4) " y ${veces.size - 4} más" else ""}"
        columna.addView(negrita(nombre(e), tam = 17f), ancho(22))
        columna.addView(parrafo(cuales), ancho(2))
        columna.addView(LinearLayout(this).apply {
            orientation = if (letraGrande) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            addView(boton("Era yo", alto = 50, tam = 16f) { confirmar(veces) }.apply { contentDescription = "Era yo: ${nombre(e)}. $cuales" }, peso(1f))
            addView(boton("No fui yo", CORAL, MARINO, 50, 16f) { negar(veces) }.apply { contentDescription = "No fui yo: ${nombre(e)}. $cuales" }, peso(1f).apply {
                if (letraGrande) topMargin = dp(10) else marginStart = dp(10)
            })
        }, ancho(12))
    }

    /** Dar algo por bueno quita una alerta: se confirma viendo qué es y cuándo fue. */
    private fun confirmar(veces: List<Evento>) {
        AlertDialog.Builder(this).setTitle(if (veces.size == 1) "¿Seguro que eras tú?" else "¿Eras tú las ${veces.size} veces?")
            .setMessage(veces.joinToString("\n\n") { describir(it) } + if (veces.size == 1) "" else "\n\nSi alguna no te suena, cancela y contesta cada una en el registro.")
            .setPositiveButton("Sí, era yo") { _, _ -> responder(veces, true) }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun negar(veces: List<Evento>) {
        if (veces.size == 1) return responder(veces, false)
        AlertDialog.Builder(this).setTitle("¿Ninguna de las ${veces.size} era tuya?")
            .setMessage("No distingo un equipo de otro: todas salen con el mismo nombre.\n\n" + veces.joinToString("\n\n") { describir(it) } + "\n\nSi solo es alguna, cancela y contesta cada una en el registro.")
            .setPositiveButton("Ninguna era mía") { _, _ -> responder(veces, false) }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun preguntar(e: Evento) {
        AlertDialog.Builder(this).setTitle("¿Eras tú?").setMessage(describir(e))
            .setPositiveButton("Era yo") { _, _ -> responder(listOf(e), true) }
            .setNegativeButton("No fui yo") { _, _ -> responder(listOf(e), false) }
            .setNeutralButton("Cerrar", null).show()
    }

    private fun responder(veces: List<Evento>, eraYo: Boolean) {
        Diario(this).apuntar(veces.map { contestar(it, eraYo, System.currentTimeMillis()) })
        pintar()
        if (eraYo) return
        val teclado = veces.first().tipo == Tipo.TECLADO
        AlertDialog.Builder(this)
            .setTitle(if (teclado) "Un aparato que no conoces" else "Puede que alguien tuviera tu móvil")
            .setMessage(
                (if (teclado) "Puede ser un mando o teclado Bluetooth que emparejaste y se conectó solo. Míralo en Ajustes, en Bluetooth, y olvida los que no conozcas.\n\nSi no lo aclaras:\n" else "Si de verdad no fuiste tú:\n") +
                    "1. Cambia el bloqueo de pantalla por una contraseña larga.\n" +
                    "2. Apaga la depuración USB y revoca sus autorizaciones.\n" +
                    "3. Analiza el móvil y mira si hay apps que no conozcas.\n\n" +
                    "Si puede acabar en denuncia, no restablezcas el móvil: borrarías las pruebas.",
            )
            .setPositiveButton("Analizar ahora") { _, _ -> abrir(PantallaEscaneo::class.java) }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun encender() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        esperar()
        Vigilancia.activar(this) // funciona aunque se nieguen los avisos
        pintar()
    }

    private fun borrar() {
        AlertDialog.Builder(this).setMessage("¿Borrar todo el registro? No se puede recuperar.")
            .setPositiveButton("Borrar") { _, _ ->
                Diario(this).borrar()
                pintar()
            }
            .setNegativeButton("Cancelar", null).show()
    }
}
