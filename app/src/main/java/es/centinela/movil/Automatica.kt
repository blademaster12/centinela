package es.centinela.movil

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

/** Lo que se recuerda entre búsquedas. No tocar antes del primer desbloqueo: está cifrado con la clave del usuario. */
class Novedades(private val ctx: Context) {
    private val datos = ctx.getSharedPreferences("novedades", Context.MODE_PRIVATE)

    /** Buscar e instalar sin que nadie pulse. */
    var automatica: Boolean
        get() = datos.getBoolean("automatica", true)
        set(v) {
            datos.edit().putBoolean("automatica", v).apply()
            if (v) Buscador.programar(ctx) else Buscador.quitar(ctx)
        }

    /** Última vez que GitHub contestó. */
    var ultimaBusqueda: Long
        get() = datos.getLong("busqueda", 0)
        set(v) = datos.edit().putLong("busqueda", v).apply()

    fun apuntarPendiente(codigo: Int, nombre: String) =
        datos.edit().putInt("codigo", codigo).putString("nombre", nombre).apply()

    /** Versión encontrada que aún no está instalada. */
    fun pendiente(): String? =
        datos.getString("nombre", null)?.takeIf { datos.getInt("codigo", 0) > ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode }

    /** La versión no se ha podido instalar sola: no se vuelve a bajar sin que alguien lo pida, y se cuenta por qué. */
    fun fallar(codigo: Int, nombre: String, motivo: String) {
        datos.edit().putInt("fallida", codigo).putString("motivo", motivo).apply()
        if (primeraVez("fallo $nombre")) avisar("Centinela no ha podido actualizarse", "Versión $nombre. $motivo Toca para verlo.", buscar = false)
    }

    fun motivoDeFallo(codigo: Int): String? = datos.getString("motivo", null)?.takeIf { datos.getInt("fallida", 0) == codigo }

    /** Lo que impidió instalar la versión pendiente, si se intentó. */
    fun motivoPendiente(): String? = motivoDeFallo(datos.getInt("codigo", 0))

    /** La instalación en marcha: al abandonar una vieja, Android también avisa, y ese aviso no cuenta. */
    var sesion: Int
        get() = datos.getInt("sesion", -1)
        set(v) { datos.edit().putInt("sesion", v).commit() } // la respuesta puede llegar a un proceso nuevo

    val puedeAvisar: Boolean get() = ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    /** Se avisa una vez por versión y motivo, no cada día. Si no hay permiso para avisar, no cuenta como avisado. */
    private fun primeraVez(aviso: String): Boolean {
        if (!puedeAvisar) return false
        if (datos.getString("avisado", null) == aviso) return false
        datos.edit().putString("avisado", aviso).apply()
        return true
    }

    fun avisarLista(nombre: String, texto: String) {
        if (primeraVez("$nombre: $texto")) avisar("Centinela $nombre está lista", texto, buscar = true)
    }

    /** True desde que se entrega a Android hasta que se cuenta. */
    var instalando: Boolean
        get() = datos.getBoolean("instalando", false)
        set(v) { datos.edit().putBoolean("instalando", v).commit() } // la instalación mata la app al momento

    fun avisar(titulo: String, texto: String, buscar: Boolean) {
        val g = ctx.getSystemService(NotificationManager::class.java)
        g.createNotificationChannel(NotificationChannel(CANAL, "Versiones nuevas", NotificationManager.IMPORTANCE_DEFAULT))
        val abrir = Intent(ctx, PantallaVersion::class.java).putExtra(PantallaVersion.BUSCAR, buscar)
        g.notify(
            3,
            Notification.Builder(ctx, CANAL)
                .setSmallIcon(R.drawable.ic_aviso)
                .setContentTitle(titulo)
                .setContentText(texto)
                .setStyle(Notification.BigTextStyle().bigText(texto))
                .setContentIntent(PendingIntent.getActivity(ctx, if (buscar) 11 else 10, abrir, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setAutoCancel(true)
                .build(),
        )
    }

    private companion object {
        const val CANAL = "version"
    }
}

/** Android lo llama una vez al día, cuando hay conexión. */
class Buscador : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        if (!Novedades(this).automatica) return false
        return Actualizador.lanzar(applicationContext, sola = true) { repetir -> jobFinished(p, repetir) }
    }

    override fun onStopJob(p: JobParameters): Boolean {
        Actualizador.cancelar()
        return true
    }

    companion object {
        private const val TRABAJO = 7
        private const val DIA = 24 * 3_600_000L

        /** Desde Android 12 una app puede actualizarse a sí misma sin preguntar. */
        val puedeSola: Boolean get() = Build.VERSION.SDK_INT >= 31

        fun programar(ctx: Context) {
            val planificador = ctx.getSystemService(JobScheduler::class.java)
            if (planificador.getPendingJob(TRABAJO) != null || !Novedades(ctx).automatica) return
            planificador.schedule(
                JobInfo.Builder(TRABAJO, ComponentName(ctx, Buscador::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(DIA)
                    .setPersisted(true)
                    .setBackoffCriteria(30 * 60_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .build(),
            )
        }

        fun quitar(ctx: Context) = ctx.getSystemService(JobScheduler::class.java).cancel(TRABAJO)
    }
}
