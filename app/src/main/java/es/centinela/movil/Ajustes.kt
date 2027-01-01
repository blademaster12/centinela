package es.centinela.movil

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.security.advancedprotection.AdvancedProtectionManager
import es.centinela.nucleo.Accion
import es.centinela.nucleo.Nivel
import es.centinela.nucleo.Resultado
import es.centinela.nucleo.Seccion
import es.centinela.nucleo.evaluarCertificados
import java.security.KeyStore

object Ajustes {
    private fun r(n: Nivel, t: String, d: String, c: String = "", accion: Accion = Accion.SEGURIDAD) =
        Resultado(Seccion.AJUSTES, n, t, d, c, accion = accion.takeIf { n == Nivel.RIESGO || n == Nivel.REVISA })

    fun comprobar(ctx: Context): List<Resultado> = listOfNotNull(
        intentar("Bloqueo de pantalla") { bloqueo(ctx) },
        intentar("Cifrado") { cifrado(ctx) },
        intentar("Depuración") { depuracion(ctx) },
        intentar("Protección avanzada") { proteccionAvanzada(ctx) },
    ) + certificadosOError(ctx)

    private fun certificadosOError(ctx: Context): List<Resultado> =
        try {
            certificados(ctx)
        } catch (e: Exception) {
            listOf(noSeLee("Certificados añadidos", e))
        }

    private fun noSeLee(que: String, e: Exception) =
        r(Nivel.DESCONOCIDO, "$que: no se puede leer", "Este móvil no deja consultarlo (${e.javaClass.simpleName}).")

    private fun intentar(que: String, f: () -> Resultado?): Resultado? =
        try {
            f()
        } catch (e: Exception) {
            noSeLee(que, e)
        }

    private fun bloqueo(ctx: Context): Resultado =
        if (ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            r(Nivel.BIEN, "Pantalla con bloqueo", "Tienes PIN, patrón o contraseña. No puedo ver si es largo: contra equipos de extracción usa una contraseña de letras y números.")
        } else {
            r(Nivel.RIESGO, "Pantalla sin bloqueo", "Quien coja el móvil lo ve todo.", "Ajustes > Seguridad > Bloqueo de pantalla. Pon una contraseña larga.", Accion.BLOQUEO)
        }

    private fun cifrado(ctx: Context): Resultado =
        when (val e = ctx.getSystemService(DevicePolicyManager::class.java).storageEncryptionStatus) {
            DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE,
            DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER,
            -> if (ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                r(Nivel.BIEN, "Datos cifrados", "El almacenamiento está cifrado y depende de tu bloqueo de pantalla: cuanto más largo, mejor.")
            } else {
                r(Nivel.RIESGO, "Cifrado sin clave tuya", "El almacenamiento está cifrado, pero sin bloqueo de pantalla se abre solo.", "Pon un bloqueo de pantalla.", Accion.BLOQUEO)
            }
            DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_DEFAULT_KEY ->
                r(Nivel.RIESGO, "Cifrado sin tu clave", "Los datos están cifrados, pero con una clave de fábrica.", "Pon un bloqueo de pantalla y activa que lo pida al encender.", Accion.BLOQUEO)
            DevicePolicyManager.ENCRYPTION_STATUS_INACTIVE, DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED ->
                r(Nivel.RIESGO, "Datos sin cifrar", "Se pueden copiar los datos del móvil sin tu clave.", "Ajustes > Seguridad > Cifrado, si tu móvil lo ofrece.")
            else -> r(Nivel.DESCONOCIDO, "Cifrado: respuesta desconocida", "El sistema responde $e.")
        }

    private fun depuracion(ctx: Context): Resultado {
        val cr = ctx.contentResolver
        val usb = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) != 0
        // Ajuste sin constante pública; algunos Android no dejan leerlo.
        val wifi = try {
            Settings.Global.getInt(cr, "adb_wifi_enabled", 0) != 0
        } catch (_: SecurityException) {
            null
        }
        val opciones = Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0
        val duda = if (wifi == null) " No he podido ver la depuración por wifi." else ""
        return when {
            usb || wifi == true -> r(
                Nivel.RIESGO, "Depuración activada",
                "Activa por: ${listOfNotNull("USB".takeIf { usb }, "wifi".takeIf { wifi == true }).joinToString(" y ")}. Es la puerta más cómoda para copiar los datos.$duda",
                "Ajustes > Opciones de desarrollador: pulsa «Revocar autorizaciones de depuración USB» y después apágala. Si no la activaste tú, alguien pudo hacerlo con tu móvil desbloqueado.", Accion.DESARROLLADOR,
            )
            opciones -> r(Nivel.REVISA, "Opciones de desarrollador abiertas", "La depuración está apagada, pero se activa con un toque.$duda", "Ciérralas si no las usas.", Accion.DESARROLLADOR)
            wifi == null -> r(Nivel.DESCONOCIDO, "Depuración USB apagada, wifi sin comprobar", "Las opciones de desarrollador están cerradas.$duda")
            else -> r(Nivel.BIEN, "Depuración apagada", "Ni por USB ni por wifi, y las opciones de desarrollador están cerradas.")
        }
    }

    private fun certificados(ctx: Context): List<Resultado> {
        val almacen = KeyStore.getInstance("AndroidCAStore").apply { load(null, null) }
        val nombres = almacen.aliases().toList().filter { it.startsWith("user:") }.map {
            (almacen.getCertificate(it) as? java.security.cert.X509Certificate)?.subjectX500Principal?.name ?: "certificado ilegible"
        }
        return evaluarCertificados(nombres) { paquete ->
            try {
                ctx.packageManager.getPackageInfo(paquete, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }

    private fun proteccionAvanzada(ctx: Context): Resultado? {
        if (Build.VERSION.SDK_INT < 36) return null
        val gestor = ctx.getSystemService(AdvancedProtectionManager::class.java) ?: return null
        return if (gestor.isAdvancedProtectionEnabled) {
            r(Nivel.BIEN, "Protección avanzada activada", "Android aplica sus defensas más duras.")
        } else {
            r(Nivel.REVISA, "Protección avanzada apagada", "Tu Android la tiene y endurece varias defensas de golpe.", "Ajustes > Seguridad y privacidad > Protección avanzada. Ojo: impide instalar apps de fuera de la tienda, también las versiones nuevas de Centinela.")
        }
    }
}
