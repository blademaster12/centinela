package es.centinela.movil

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.content.ComponentName
import es.centinela.nucleo.AppInstalada
import es.centinela.nucleo.Indicadores
import es.centinela.nucleo.deOrigenConocido
import java.io.File
import java.io.IOException
import java.security.MessageDigest

object LectorApps {
    fun indicadores(ctx: Context): Indicadores =
        Indicadores.leer(ctx.assets.open("indicadores.json").bufferedReader().use { it.readText() })

    @Suppress("DEPRECATION") // las variantes nuevas piden Android 13
    fun todas(ctx: Context, conHuella: Boolean = true): List<AppInstalada> {
        val pm = ctx.packageManager
        val accesibles = componentes(ctx, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val oyentes = componentes(ctx, "enabled_notification_listeners")
        val admins = ctx.getSystemService(DevicePolicyManager::class.java).activeAdmins.orEmpty().map { it.packageName }.toSet()
        val conIcono = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.toSet()
        // Una a una: pedir todo de golpe puede superar el tamaño máximo que admite Android.
        return pm.getInstalledPackages(0).mapNotNull { base ->
            val p = try {
                pm.getPackageInfo(base.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES)
            } catch (_: PackageManager.NameNotFoundException) {
                return@mapNotNull null
            }
            leer(pm, p, conHuella).let {
                it.copy(
                    accesibilidad = it.paquete in accesibles,
                    leeNotificaciones = it.paquete in oyentes,
                    administrador = it.paquete in admins,
                    conIcono = it.paquete in conIcono,
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    fun una(ctx: Context, paquete: String): AppInstalada? =
        try {
            leer(ctx.packageManager, ctx.packageManager.getPackageInfo(paquete, PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES))
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    /** [conHuella]: leer el APK entero de las de fuera de tienda, que tarda. */
    private fun leer(pm: PackageManager, p: PackageInfo, conHuella: Boolean = true): AppInstalada {
        val info = p.applicationInfo
        val deSistema = info != null && info.flags and ApplicationInfo.FLAG_SYSTEM != 0
        val instalador = instalador(pm, p.packageName)
        val delMovil = instalador != null && instalaPorSuCuenta(pm, instalador)
        val permisos = p.requestedPermissions.orEmpty().filterIndexed { i, _ ->
            (p.requestedPermissionsFlags?.getOrNull(i) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
        }.toSet()
        return AppInstalada(
            paquete = p.packageName,
            nombre = info?.let { pm.getApplicationLabel(it).toString().take(60) } ?: p.packageName,
            deSistema = deSistema,
            instalador = instalador,
            instaladorDelMovil = delMovil,
            permisos = permisos,
            firmas = firmas(p),
            hashApk = if (!conHuella || deSistema || deOrigenConocido(instalador, delMovil)) null else info?.sourceDir?.let(::sha256),
        )
    }

    private fun componentes(ctx: Context, ajuste: String): Set<String> =
        Settings.Secure.getString(ctx.contentResolver, ajuste).orEmpty().split(':')
            .mapNotNull { ComponentName.unflattenFromString(it)?.packageName }.toSet()

    @Suppress("DEPRECATION")
    private fun instalador(pm: PackageManager, paquete: String): String? =
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val origen = pm.getInstallSourceInfo(paquete)
                // Por cable se puede declarar cualquier tienda; quien inició la instalación no se falsea igual.
                if (origen.initiatingPackageName == "com.android.shell") "com.android.shell" else origen.installingPackageName
            } else {
                pm.getInstallerPackageName(paquete)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    /** App del sistema con permiso para instalar sin preguntar, como la copia de seguridad del fabricante. */
    private fun instalaPorSuCuenta(pm: PackageManager, paquete: String): Boolean =
        try {
            paquete !in instaladoresManuales(pm) && pm.getApplicationInfo(paquete, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 &&
                pm.checkPermission("android.permission.INSTALL_PACKAGES", paquete) == PackageManager.PERMISSION_GRANTED
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

    /** Las apps que abren un APK tocado a mano, sean del fabricante que sean. */
    private fun instaladoresManuales(pm: PackageManager): Set<String> =
        pm.queryIntentActivities(
            Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://centinela/a.apk"), "application/vnd.android.package-archive"), 0,
        ).map { it.activityInfo.packageName }.toSet()

    private fun firmas(p: PackageInfo): Set<String> {
        val s = p.signingInfo ?: return emptySet()
        val certs = (if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory).orEmpty()
        return certs.flatMap { c -> listOf("SHA-1", "SHA-256").map { hexadecimal(MessageDigest.getInstance(it).digest(c.toByteArray())) } }.toSet()
    }

    private fun sha256(ruta: String): String? =
        try {
            val d = MessageDigest.getInstance("SHA-256")
            File(ruta).inputStream().use { e ->
                val trozo = ByteArray(64 * 1024)
                while (true) {
                    val n = e.read(trozo)
                    if (n < 0) break
                    d.update(trozo, 0, n)
                }
            }
            hexadecimal(d.digest())
        } catch (_: IOException) {
            null
        }

    private fun hexadecimal(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
