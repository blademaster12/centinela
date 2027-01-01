package es.centinela.movil

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import es.centinela.nucleo.Evento
import es.centinela.nucleo.Seccion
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
    private var vistos: List<Evento>? = null

    override fun onStart() {
        super.onStart()
        pintar()
        mirar()
    }

    override fun onStop() {
        reloj.removeCallbacksAndMessages(null)
        super.onStop()
    }

    /** El servicio apunta desde su propio hilo: con la pantalla abierta se mira si hay algo nuevo. */
    private fun mirar() {
        reloj.postDelayed({
            if (Diario(this).leer().eventos != vistos) pintar()
            mirar()
        }, 2000)
    }

    private fun pintar() {
        columna.removeAllViews()
        val diario = Diario(this)
        val eventos = diario.leer().eventos
        vistos = eventos
        val activa = diario.activada
        val sinContestar = pendientes(eventos, System.currentTimeMillis())

        cabecera(
            when {
                sinContestar.size == 1 -> "¿Eras tú?"
                sinContestar.isNotEmpty() -> "¿Eras tú? Hay ${sinContestar.size} avisos"
                activa -> "Vigilo el USB"
                else -> "Vigilancia apagada"
            },
        )
        columna.addView(VistaCapa(this, Seccion.REGISTRO, if (sinContestar.isNotEmpty()) Tono.ROJO else if (activa) Tono.VERDE else Tono.GRIS), ancho(18, dp(132)))

        for (e in sinContestar.take(5)) {
            columna.addView(negrita(nombre(e), tam = 17f), ancho(22))
            columna.addView(parrafo("El ${hora(e.hora)}, con el móvil bloqueado"), ancho(2))
            val fila = android.widget.LinearLayout(this).apply {
                orientation = if (letraGrande) android.widget.LinearLayout.VERTICAL else android.widget.LinearLayout.HORIZONTAL
                addView(boton("Era yo", alto = 50, tam = 16f) { responder(e, true) }, peso(1f))
                addView(boton("No fui yo", CORAL, MARINO, 50, 16f) { responder(e, false) }, peso(1f).apply {
                    if (letraGrande) topMargin = dp(10) else marginStart = dp(10)
                })
            }
            columna.addView(fila, ancho(12))
        }

        columna.addView(
            parrafo(
                if (activa) "Apunto cuándo conectan el móvil a un equipo, qué teclados y ratones se conectan y cuándo se reinicia, aunque esté bloqueado."
                else "Al encenderla, apunto cuándo conectan el móvil a un equipo y cuándo se reinicia, aunque esté bloqueado. Necesita un aviso fijo y gasta algo de batería.",
            ),
            ancho(22),
        )
        if (activa) {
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
        val ultimos = eventos.takeLast(100).asReversed()
        ultimos.forEachIndexed { i, e ->
            val dada = dadas[e.hora to nombre(e)]
            val estado = if (dada == null) "" else if (dada) "Eras tú" else "No fuiste tú"
            val tocar = if (esConexion(e)) ({ preguntar(e) }) else null
            columna.addView(fila(describir(e), estado, if (dada == false) ROSA else SUAVE, tocar), ancho(if (i == 0) 10 else 0))
        }
        if (eventos.size > ultimos.size) columna.addView(parrafo("Se ven las ${ultimos.size} últimas de ${eventos.size}.", tam = 15f), ancho(8))
        columna.addView(hueco("Borrar registro") { borrar() }, ancho(24))
    }

    private fun preguntar(e: Evento) {
        AlertDialog.Builder(this).setTitle("¿Eras tú?").setMessage(describir(e))
            .setPositiveButton("Era yo") { _, _ -> responder(e, true) }
            .setNegativeButton("No fui yo") { _, _ -> responder(e, false) }
            .setNeutralButton("Cerrar", null).show()
    }

    private fun responder(e: Evento, eraYo: Boolean) {
        Diario(this).apuntar(contestar(e, eraYo, System.currentTimeMillis()))
        pintar()
        if (eraYo) return
        AlertDialog.Builder(this).setTitle("Alguien tuvo tu móvil en la mano")
            .setMessage(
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
