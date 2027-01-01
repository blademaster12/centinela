package es.centinela.nucleo

/** Lo que puede hacer una app, contado por su efecto. */
enum class Acceso(val titulo: String, val una: String, val varias: String, private val permisos: Set<String>) {
    MICROFONO("Micrófono", "puede oírte", "pueden oírte", setOf("android.permission.RECORD_AUDIO")),
    CAMARA("Cámara", "puede verte", "pueden verte", setOf("android.permission.CAMERA")),
    UBICACION(
        "Ubicación", "sabe dónde estás", "saben dónde estás",
        setOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"),
    ),
    MENSAJES("SMS", "lee tus SMS", "leen tus SMS", setOf("android.permission.READ_SMS", "android.permission.RECEIVE_SMS")),
    LLAMADAS("Llamadas", "ve tus llamadas", "ven tus llamadas", setOf("android.permission.READ_CALL_LOG")),
    PANTALLA("Leer la pantalla", "puede leer tu pantalla", "pueden leer tu pantalla", emptySet()),
    AVISOS("Leer notificaciones", "lee tus notificaciones", "leen tus notificaciones", emptySet());

    fun loTiene(app: AppInstalada): Boolean = when (this) {
        PANTALLA -> app.accesibilidad
        AVISOS -> app.leeNotificaciones
        else -> app.permisos.any { it in permisos }
    }
}

data class AppConAcceso(val paquete: String, val nombre: String, val nota: String, val deSistema: Boolean, val fueraDeTienda: Boolean)

/** Primero las de fuera de tienda, luego las tuyas y al final las que venían con el móvil. */
fun conAcceso(apps: List<AppInstalada>, acceso: Acceso, propia: String): List<AppConAcceso> =
    apps.filter { it.paquete != propia && acceso.loTiene(it) }.map { app ->
        val fuera = !app.deSistema && !deOrigenConocido(app.instalador, app.instaladorDelMovil)
        val origen = when {
            app.deSistema -> null // van bajo su propio título
            fuera -> "Fuera de tienda"
            else -> "De tienda"
        }
        val aproximada = acceso == Acceso.UBICACION && "android.permission.ACCESS_FINE_LOCATION" !in app.permisos
        val siempre = acceso == Acceso.UBICACION && "android.permission.ACCESS_BACKGROUND_LOCATION" in app.permisos
        val nota = listOfNotNull(origen, "ubicación aproximada".takeIf { aproximada }, "también en segundo plano".takeIf { siempre })
            .joinToString(", ").replaceFirstChar { it.uppercase() }
        AppConAcceso(app.paquete, app.nombre, nota, app.deSistema, fuera)
    }.sortedWith(compareBy({ it.deSistema }, { !it.fueraDeTienda }, { it.nombre.lowercase() }))

fun tituloAcceso(acceso: Acceso, cuantas: Int): String = when (cuantas) {
    0 -> "Ninguna app tuya ${acceso.una}"
    1 -> "Una app tuya ${acceso.una}"
    else -> "$cuantas apps tuyas ${acceso.varias}"
}
