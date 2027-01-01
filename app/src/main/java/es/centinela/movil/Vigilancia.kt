package es.centinela.movil

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.input.InputManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.view.InputDevice
import es.centinela.nucleo.DetectorUsb
import es.centinela.nucleo.Evento
import es.centinela.nucleo.Indicadores
import es.centinela.nucleo.Tipo
import es.centinela.nucleo.buscarFamilia
import es.centinela.nucleo.eventosDeInicio

/** Servicio que apunta conexiones USB, arranques e instalaciones. Funciona antes del primer desbloqueo. */
class Vigilancia : Service() {
    private lateinit var diario: Diario
    private lateinit var hilo: HandlerThread
    private lateinit var mano: Handler
    private val usb = DetectorUsb()
    private var indicadores: Indicadores? = null

    /** Un teclado USB falso no genera aviso de "aparato USB": Android solo lo anuncia por aquí. */
    private val teclados = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) {
            nombreExterno(id)?.let { registrar(Evento(System.currentTimeMillis(), Tipo.TECLADO, bloqueado(), it)) }
        }

        override fun onInputDeviceRemoved(id: Int) = Unit
        override fun onInputDeviceChanged(id: Int) = Unit
    }

    /** En Android 9 no se distingue lo externo de lo propio. */
    private fun nombreExterno(id: Int): String? {
        val d = InputDevice.getDevice(id) ?: return null
        if (d.isVirtual || (Build.VERSION.SDK_INT >= 29 && !d.isExternal)) return null
        return "«${d.name.take(60)}»"
    }

    private val receptor = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            when (i.action) {
                ESTADO_USB -> {
                    val datos = i.getBooleanExtra("connected", false)
                    val ahora = System.currentTimeMillis()
                    if (isInitialStickyBroadcast) {
                        usb.inicial(datos, ahora, bloqueado())?.let(diario::apuntar)
                    } else {
                        val adb = Settings.Global.getInt(contentResolver, Settings.Global.ADB_ENABLED, 0) != 0
                        usb.cambio(datos, ahora, bloqueado(), adb)?.let(::registrar)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED ->
                    registrar(Evento(System.currentTimeMillis(), Tipo.USB_APARATO, bloqueado(), nombreAparato(i)))
                Intent.ACTION_SHUTDOWN -> {
                    diario.apuntar(Evento(System.currentTimeMillis(), Tipo.APAGADO, bloqueado()))
                    diario.apagadoLimpio = true
                }
                Intent.ACTION_PACKAGE_ADDED ->
                    if (!i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) i.data?.schemeSpecificPart?.let(::appNueva)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        diario = Diario(this)
        hilo = HandlerThread("vigilancia").apply { start() }
        mano = Handler(hilo.looper)
        canales()
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        // Android exige mostrar el aviso enseguida, incluso si luego paramos.
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, avisoFijo(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, avisoFijo())
        }
        if (!diario.activada) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!enMarcha) {
            enMarcha = true
            mano.post(::empezar)
        }
        return START_STICKY
    }

    private fun empezar() {
        val ahora = System.currentTimeMillis()
        val cuenta = diario.arranquesDelSistema()
        eventosDeInicio(
            recienActivada = diario.recienActivada,
            cuentaAnterior = diario.cuentaArranques,
            cuentaActual = cuenta,
            apagadoLimpio = diario.apagadoLimpio,
            horaArranque = ahora - SystemClock.elapsedRealtime(),
            ahora = ahora,
            bloqueado = bloqueado(),
            ultimaSenal = diario.ultimaSenal,
        ).forEach(diario::apuntar)
        diario.recienActivada = false
        diario.cuentaArranques = cuenta
        diario.apagadoLimpio = false
        diario.ultimaSenal = ahora
        programarLatido(this)

        val general = IntentFilter().apply {
            addAction(ESTADO_USB)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(Intent.ACTION_SHUTDOWN)
        }
        val paquetes = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply { addDataScheme("package") }
        for (f in listOf(general, paquetes)) {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receptor, f, null, mano, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receptor, f, null, mano)
            }
        }
        getSystemService(InputManager::class.java).registerInputDeviceListener(teclados, mano)
        // Los que ya estaban puestos no vuelven a anunciarse.
        getSystemService(UsbManager::class.java)?.deviceList?.values?.forEach {
            diario.apuntar(Evento(ahora, Tipo.YA_CONECTADO, bloqueado(), identidad(it)))
        }
        if (Build.VERSION.SDK_INT >= 29) {
            InputDevice.getDeviceIds().toList().mapNotNull(::nombreExterno)
                .forEach { diario.apuntar(Evento(ahora, Tipo.YA_CONECTADO, bloqueado(), it)) }
        }
    }

    private fun registrar(e: Evento) {
        diario.apuntar(e)
        if (e.bloqueado) avisar("Algo se conectó con el móvil bloqueado", "Toca y dime si eras tú.")
    }

    private fun appNueva(paquete: String) {
        val app = LectorApps.una(this, paquete) ?: return
        val ind = indicadores ?: LectorApps.indicadores(this).also { indicadores = it }
        val familia = buscarFamilia(app, ind)?.first
        val ahora = System.currentTimeMillis()
        when {
            familia != null -> {
                diario.apuntar(Evento(ahora, if (familia.tipo == "control") Tipo.APP_CONTROL else Tipo.APP_SOSPECHOSA, bloqueado(), "$paquete (${familia.nombre})"))
                avisar("Instalada una app de las listas de vigilancia", "Toca para ver el registro.")
            }
            bloqueado() -> diario.apuntar(Evento(ahora, Tipo.APP_BLOQUEADO, true, paquete))
        }
    }

    private fun bloqueado() = getSystemService(KeyguardManager::class.java).isDeviceLocked

    @Suppress("DEPRECATION") // la variante nueva pide Android 13
    private fun nombreAparato(i: Intent): String {
        val d = i.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return ""
        return identidad(d)
    }

    private fun identidad(d: UsbDevice) = "Aparato USB, fabricante %04x, producto %04x".format(d.vendorId, d.productId)

    private fun canales() {
        val g = getSystemService(NotificationManager::class.java)
        g.createNotificationChannel(NotificationChannel(FIJO, "Vigilancia activa", NotificationManager.IMPORTANCE_LOW))
        g.createNotificationChannel(NotificationChannel(ALERTA, "Alertas", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun abrir(registro: Boolean) = PendingIntent.getActivity(
        this, if (registro) 1 else 0,
        Intent(this, if (registro) PantallaVigilancia::class.java else Pantalla::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun aviso(canal: String, titulo: String, texto: String) = Notification.Builder(this, canal)
        .setSmallIcon(R.drawable.ic_aviso)
        .setContentTitle(titulo)
        .setContentText(texto)
        .setContentIntent(abrir(registro = canal == ALERTA))
        // No se enseña en la pantalla de bloqueo: quien tiene el móvil no debe verlo.
        .setVisibility(Notification.VISIBILITY_SECRET)

    private fun avisoFijo(): Notification = aviso(FIJO, "Centinela vigila el USB", "Apunta conexiones y reinicios.").setOngoing(true).build()

    private fun avisar(titulo: String, texto: String) =
        getSystemService(NotificationManager::class.java).notify(2, aviso(ALERTA, titulo, texto).setAutoCancel(true).build())

    override fun onDestroy() {
        if (enMarcha) {
            enMarcha = false
            getSystemService(InputManager::class.java).unregisterInputDeviceListener(teclados)
            try {
                unregisterReceiver(receptor)
            } catch (_: IllegalArgumentException) {
                // No llegó a registrarse.
            }
        }
        mano.removeCallbacksAndMessages(null)
        hilo.quitSafely()
        super.onDestroy()
    }

    override fun onBind(i: Intent?): IBinder? = null

    companion object {
        private const val FIJO = "fijo"
        private const val ALERTA = "alerta"

        /** Aviso del sistema sin constante pública (UsbManager.ACTION_USB_STATE). */
        private const val ESTADO_USB = "android.hardware.usb.action.USB_STATE"

        @Volatile
        var enMarcha = false
            private set

        fun arrancar(ctx: Context): Boolean =
            try {
                ctx.startForegroundService(Intent(ctx, Vigilancia::class.java))
                true
            } catch (_: IllegalStateException) {
                false // Android no deja lanzarlo ahora mismo desde segundo plano
            }

        /** Si el móvil la paró por su cuenta, la relanza. */
        fun asegurar(ctx: Context) {
            if (!enMarcha && Diario(ctx).activada) arrancar(ctx)
        }

        /** Alarma inexacta: sigue llegando con el móvil en reposo y no pide permisos. */
        fun programarLatido(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 30 * 60_000L, latido(ctx))

        private fun latido(ctx: Context) =
            PendingIntent.getBroadcast(ctx, 0, Intent(ctx, AlEncender::class.java).setAction(LATIDO), PendingIntent.FLAG_IMMUTABLE)

        const val LATIDO = "es.centinela.movil.LATIDO"

        fun activar(ctx: Context) {
            val d = Diario(ctx)
            d.recienActivada = true
            d.activada = true
            arrancar(ctx)
        }

        fun desactivar(ctx: Context) {
            val d = Diario(ctx)
            d.activada = false
            d.apuntar(Evento(System.currentTimeMillis(), Tipo.DESACTIVADA, false))
            // Parar un servicio que aún no ha mostrado su aviso cierra la app; si está arrancando, se para solo.
            if (enMarcha) ctx.stopService(Intent(ctx, Vigilancia::class.java))
            ctx.getSystemService(AlarmManager::class.java).cancel(latido(ctx))
        }
    }
}

class AlEncender : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) recienActualizada(ctx)
        if (i.action == Intent.ACTION_BOOT_COMPLETED) Buscador.programar(ctx) // por si el fabricante lo borró; llega ya desbloqueado
        when (i.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                if (Diario(ctx).activada) Vigilancia.arrancar(ctx)
            Vigilancia.LATIDO -> {
                val d = Diario(ctx)
                if (!d.activada) return
                if (Vigilancia.enMarcha) d.ultimaSenal = System.currentTimeMillis() else Vigilancia.arrancar(ctx)
                Vigilancia.programarLatido(ctx)
            }
        }
    }

    private fun recienActualizada(ctx: Context) {
        if (!ctx.getSystemService(UserManager::class.java).isUserUnlocked) return // lo que sigue está cifrado hasta el primer desbloqueo
        val novedades = Novedades(ctx)
        Buscador.programar(ctx)
        if (!novedades.instalando) return
        novedades.instalando = false
        val version = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        novedades.avisar("Centinela se ha actualizado", "Ya tienes la versión $version.", buscar = false)
    }
}
