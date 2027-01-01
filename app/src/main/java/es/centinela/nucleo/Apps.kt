package es.centinela.nucleo

import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Familia conocida. [tipo]: "espia" (spyware y stalkerware), "forense" o "control" (control parental y remoto). */
data class Familia(val nombre: String, val tipo: String)

class Indicadores(
    val fecha: LocalDate,
    val paquetes: Map<String, Familia>,
    val certificados: Map<String, Familia>,
    val archivos: Map<String, Familia>,
) {
    companion object {
        fun leer(texto: String): Indicadores {
            try {
                val o = JSONObject(texto)
                val familias = o.getJSONArray("familias").let { a ->
                    (0 until a.length()).map { i -> a.getJSONObject(i).let { Familia(it.getString("nombre"), it.getString("tipo")) } }
                }
                fun mapa(clave: String): Map<String, Familia> {
                    val m = o.getJSONObject(clave)
                    return m.keys().asSequence().associateWith { familias[m.getInt(it)] }
                }
                return Indicadores(LocalDate.parse(o.getString("fecha")), mapa("paquetes"), mapa("certificados"), mapa("archivos"))
            } catch (e: JSONException) {
                throw IllegalArgumentException("Listas mal formadas", e)
            }
        }
    }
}

data class AppInstalada(
    val paquete: String,
    val nombre: String,
    val deSistema: Boolean = false,
    val instalador: String? = null,
    /** Lo instaló una app del fabricante autorizada a instalar (copia de seguridad, gestor del reloj...). */
    val instaladorDelMovil: Boolean = false,
    val permisos: Set<String> = emptySet(),
    val accesibilidad: Boolean = false,
    val administrador: Boolean = false,
    val leeNotificaciones: Boolean = false,
    val conIcono: Boolean = true,
    /** SHA-1 y SHA-256 en hexadecimal minúscula de sus certificados de firma. */
    val firmas: Set<String> = emptySet(),
    /** SHA-256 del APK; solo se calcula para apps de fuera de tienda. */
    val hashApk: String? = null,
) {
    val privilegios: List<String>
        get() = listOfNotNull(
            "accesibilidad".takeIf { accesibilidad },
            "administrador".takeIf { administrador },
            "lee notificaciones".takeIf { leeNotificaciones },
        )
}

val TIENDAS = setOf(
    "com.android.vending", "com.google.android.feedback", "org.fdroid.fdroid", "org.fdroid.basic",
    "com.aurora.store", "app.accrescent.client", "app.grapheneos.apps",
    "com.sec.android.app.samsungapps", "com.samsung.android.scloud", "com.xiaomi.mipicks", "com.xiaomi.market",
    "com.huawei.appmarket", "com.oppo.market", "com.heytap.market", "com.vivo.appstore", "com.amazon.venezia",
)

/** Apps del sistema que solo ejecutan una instalación manual: no dicen nada del origen. */
val INSTALACION_MANUAL = setOf(
    "com.android.packageinstaller", "com.google.android.packageinstaller", "com.samsung.android.packageinstaller",
    "com.miui.packageinstaller", "com.android.shell",
)

fun deOrigenConocido(instalador: String?, delMovil: Boolean) =
    instalador != null && instalador !in INSTALACION_MANUAL && (instalador in TIENDAS || delMovil)

/** Permisos que juntos permiten vigilar a alguien. Clave: permiso; valor: cómo se cuenta. */
val PERMISOS_ESPIA = linkedMapOf(
    "android.permission.RECORD_AUDIO" to "micrófono",
    "android.permission.CAMERA" to "cámara",
    "android.permission.ACCESS_FINE_LOCATION" to "ubicación",
    "android.permission.ACCESS_BACKGROUND_LOCATION" to "ubicación en segundo plano",
    "android.permission.READ_SMS" to "leer SMS",
    "android.permission.RECEIVE_SMS" to "recibir SMS",
    "android.permission.READ_CALL_LOG" to "llamadas",
    "android.permission.READ_CONTACTS" to "contactos",
)

fun buscarFamilia(app: AppInstalada, ind: Indicadores): Pair<Familia, String>? =
    app.firmas.firstNotNullOfOrNull { ind.certificados[it] }?.let { it to "firma" }
        ?: app.hashApk?.let { ind.archivos[it] }?.let { it to "archivo" }
        ?: ind.paquetes[app.paquete]?.let { it to "nombre interno" }

fun evaluarApps(apps: List<AppInstalada>, ind: Indicadores, hoy: LocalDate, propia: String): List<Resultado> {
    fun r(n: Nivel, t: String, d: String, c: String = "", app: AppInstalada? = null) =
        Resultado(Seccion.APPS, n, t, d, c, accion = app?.let { Accion.VER_APP }, paquete = app?.paquete)
    if (apps.size < 5) {
        return listOf(r(Nivel.DESCONOCIDO, "No puedo ver las apps", "Android solo me enseña ${apps.size}. Sin la lista no puedo buscar spyware."))
    }
    val salida = ArrayList<Resultado>()
    val senaladas = HashSet<String>()
    val otras = apps.filter { it.paquete != propia }

    for (app in otras) {
        val (familia, via) = buscarFamilia(app, ind) ?: continue
        senaladas += app.paquete
        val que = "«${app.nombre}» (${app.paquete}) coincide por $via con ${familia.nombre}."
        val soloNombre = via == "nombre interno"
        val duda = if (soloNombre) " El nombre interno se puede copiar o coincidir por casualidad." else ""
        salida += when {
            familia.tipo == "control" -> r(
                Nivel.REVISA, "App de control: ${app.nombre}", "$que Sirve para vigilar o manejar un móvil a distancia, también con fines legítimos.$duda",
                "Si no la pusiste tú ni sabes por qué está, pide ayuda antes de borrarla.", app,
            )
            familia.tipo == "forense" -> r(
                Nivel.RIESGO, "Rastro de extracción forense", "$que Lo dejan equipos tipo Cellebrite al copiar los datos de un móvil.$duda",
                "Apunta la fecha y no borres nada: es una prueba. Consulta con un abogado.", app,
            )
            soloNombre && app.deSistema -> r(Nivel.REVISA, "App de sistema con nombre sospechoso: ${app.nombre}", "$que Viene con el móvil, así que lo más probable es una coincidencia.", app = app)
            else -> r(
                Nivel.RIESGO, "Posible app espía: ${app.nombre}", "$que$duda",
                "No la borres sin pensar: quien la puso puede enterarse y pierdes la prueba. Si temes por tu seguridad, pide ayuda desde otro móvil (016 en España si es tu pareja o expareja).", app,
            )
        }
    }

    val coincidencias = senaladas.size

    for (app in otras) {
        if (app.deSistema || app.paquete in senaladas || deOrigenConocido(app.instalador, app.instaladorDelMovil)) continue
        val permisos = PERMISOS_ESPIA.filterKeys { it in app.permisos }.values.toList()
        val poderes = app.privilegios + permisos
        val grave = app.privilegios.isNotEmpty() && (permisos.size >= 2 || !app.conIcono)
        if (!grave && app.privilegios.isEmpty() && permisos.size < 3 && (app.conIcono || permisos.isEmpty())) continue
        senaladas += app.paquete
        val detalle = "${app.paquete} no viene de una tienda conocida${app.instalador?.let { " (la instaló $it)" } ?: ""} y tiene: ${poderes.joinToString()}." +
            if (app.conIcono) "" else " Además no tiene icono en el menú."
        salida += r(
            if (grave) Nivel.RIESGO else Nivel.REVISA,
            if (grave) "App con pinta de espía: ${app.nombre}" else "App de fuera de tienda: ${app.nombre}",
            detalle, "Si no la instalaste tú o no la reconoces, quítale los permisos.", app,
        )
    }

    val conPoder = otras.filter { !it.deSistema && it.paquete !in senaladas && it.privilegios.isNotEmpty() }
    if (conPoder.isNotEmpty()) {
        salida += r(
            Nivel.REVISA, "Apps con permisos delicados: ${conPoder.size}",
            conPoder.joinToString("; ") { "${it.nombre} (${it.privilegios.joinToString()})" } + ".",
            "Es normal en gestores de contraseñas, relojes o bloqueadores. Quita las que no reconozcas.",
        )
    }
    val edad = ChronoUnit.DAYS.between(ind.fecha, hoy)
    if (edad > 90) {
        salida += r(Nivel.REVISA, "Listas de spyware antiguas", "Se consultaron el ${ind.fecha}, hace $edad días. El spyware más nuevo no estará.", "Ejecuta herramientas/actualizar_listas.py y vuelve a compilar la app. Solo compilar no basta.")
    }
    if (coincidencias == 0) {
        salida += r(
            Nivel.BIEN, "Sin coincidencias con spyware conocido",
            "He mirado ${otras.size} apps contra ${ind.paquetes.size} nombres, ${ind.certificados.size} firmas y ${ind.archivos.size} archivos (listas consultadas el ${ind.fecha}). " +
                "El spyware metido en el propio sistema no aparece aquí, y tampoco las apps de otros usuarios o del perfil de trabajo.",
        )
    }
    return salida
}
