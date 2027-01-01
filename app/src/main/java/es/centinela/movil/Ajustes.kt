package es.centinela.movil

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.security.advancedprotection.AdvancedProtectionManager
import es.centinela.nucleo.Nivel
import es.centinela.nucleo.Resultado
import es.centinela.nucleo.Seccion
import java.security.KeyStore

object Ajustes {
    private fun r(n: Nivel, t: String, d: String, c: String = "") = Resultado(Seccion.AJUSTES, n, t, d, c)

    fun comprobar(ctx: Context): List<Resultado> = listOfNotNull(
        intentar("Bloqueo de pantalla") { bloqueo(ctx) },
        intentar("Cifrado") { cifrado(ctx) },
        intentar("Depuración") { depuracion(ctx) },
        intentar("Certificados añadidos") { certificados() },
        intentar("Protección avanzada") { proteccionAvanzada(ctx) },
    )

    private fun intentar(que: String, f: () -> Resultado?): Resultado? =
        try {
            f()
        } catch (e: Exception) {
            r(Nivel.DESCONOCIDO, "$que: no se puede leer", "Este móvil no deja consultarlo (${e.javaClass.simpleName}).")
        }

    private fun bloqueo(ctx: Context): Resultado =
        if (ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            r(Nivel.BIEN, "Pantalla con bloqueo", "Tienes PIN, patrón o contraseña. No puedo ver si es largo: contra equipos de extracción usa una contraseña de letras y números.")
        } else {
            r(Nivel.RIESGO, "Pantalla sin bloqueo", "Quien coja el móvil lo ve todo.", "Ajustes > Seguridad > Bloqueo de pantalla. Pon una contraseña larga.")
        }

    private fun cifrado(ctx: Context): Resultado =
        when (val e = ctx.getSystemService(DevicePolicyManager::class.java).storageEncryptionStatus) {
            DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE,
            DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER,
            -> if (ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                r(Nivel.BIEN, "Datos cifrados", "El almacenamiento está cifrado y depende de tu bloqueo de pantalla: cuanto más largo, mejor.")
            } else {
                r(Nivel.RIESGO, "Cifrado sin clave tuya", "El almacenamiento está cifrado, pero sin bloqueo de pantalla se abre solo.", "Pon un bloqueo de pantalla.")
            }
            DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_DEFAULT_KEY ->
                r(Nivel.RIESGO, "Cifrado sin tu clave", "Los datos están cifrados, pero con una clave de fábrica.", "Pon un bloqueo de pantalla y activa que lo pida al encender.")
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
                "Ajustes > Opciones de desarrollador > desactívala y revoca las autorizaciones.",
            )
            opciones -> r(Nivel.REVISA, "Opciones de desarrollador abiertas", "La depuración está apagada, pero se activa con un toque.$duda", "Ciérralas si no las usas.")
            wifi == null -> r(Nivel.DESCONOCIDO, "Depuración USB apagada, wifi sin comprobar", "Las opciones de desarrollador están cerradas.$duda")
            else -> r(Nivel.BIEN, "Depuración apagada", "Ni por USB ni por wifi, y las opciones de desarrollador están cerradas.")
        }
    }

    private fun certificados(): Resultado {
        val almacen = KeyStore.getInstance("AndroidCAStore").apply { load(null, null) }
        val puestos = almacen.aliases().toList().filter { it.startsWith("user:") }
        if (puestos.isEmpty()) return r(Nivel.BIEN, "Sin certificados añadidos", "No hay autoridades añadidas por el usuario para leer tu tráfico. Las metidas en el propio sistema no las distingo.")
        val nombres = puestos.mapNotNull { (almacen.getCertificate(it) as? java.security.cert.X509Certificate)?.subjectX500Principal?.name?.take(80) }
        return r(
            Nivel.RIESGO, "Certificados añadidos: ${puestos.size}",
            "Permiten leer parte de tu tráfico cifrado: ${nombres.take(5).joinToString("; ")}.",
            "Solo es normal si los puso tu empresa o una app de filtrado. Ajustes > Seguridad > Credenciales de confianza > Usuario.",
        )
    }

    private fun proteccionAvanzada(ctx: Context): Resultado? {
        if (Build.VERSION.SDK_INT < 36) return null
        val gestor = ctx.getSystemService(AdvancedProtectionManager::class.java) ?: return null
        return if (gestor.isAdvancedProtectionEnabled) {
            r(Nivel.BIEN, "Protección avanzada activada", "Android aplica sus defensas más duras.")
        } else {
            r(Nivel.REVISA, "Protección avanzada apagada", "Tu Android la tiene y endurece varias defensas de golpe.", "Ajustes > Seguridad y privacidad > Protección avanzada.")
        }
    }
}
