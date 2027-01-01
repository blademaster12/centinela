package es.centinela.nucleo

import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class Tipo(val texto: String) {
    ACTIVADA("Vigilancia activada"),
    DESACTIVADA("Vigilancia desactivada"),
    REANUDADA("Vigilancia reanudada"),
    TARDIA("La vigilancia no empezó hasta este momento tras el arranque"),
    BORRADO("Registro borrado desde la app"),
    APAGADO("Apagado o reinicio ordenado (también ocurre si se agota la batería)"),
    ARRANQUE("El móvil ha arrancado"),
    ARRANQUE_BRUSCO("El móvil ha arrancado sin un apagado ordenado previo"),
    ARRANQUE_DUDOSO("El móvil ha arrancado y no vi un apagado ordenado: o se cortó de golpe o la vigilancia ya estaba parada"),
    ARRANQUES_PERDIDOS("Hubo arranques que no vi"),
    USB_DATOS("Conexión de datos USB"),
    YA_CONECTADO("Ya estaba conectado al empezar a vigilar, no sé desde cuándo"),
    USB_APARATO("Aparato USB conectado al móvil"),
    TECLADO("Teclado, ratón u otro aparato con botones conectado (USB o Bluetooth)"),
    RECONOCIDA("Dijiste que eras tú"),
    NO_RECONOCIDA("Dijiste que no fuiste tú"),
    APP_SOSPECHOSA("Instalada una app de las listas"),
    APP_CONTROL("Instalada una app de control familiar o de empresa"),
    APP_BLOQUEADO("App nueva instalada con el móvil bloqueado"),
}

/** [desde]: última señal de vida antes de un corte de vigilancia, si lo hubo; en una respuesta, la hora del evento contestado. */
data class Evento(val hora: Long, val tipo: Tipo, val bloqueado: Boolean, val detalle: String = "", val desde: Long? = null) {
    fun aLinea(): String = JSONObject().put("h", hora).put("t", tipo.name).put("b", bloqueado).put("d", detalle)
        .apply { if (desde != null) put("s", desde) }.toString()

    companion object {
        fun deLinea(linea: String): Evento? =
            try {
                val o = JSONObject(linea)
                Evento(o.getLong("h"), Tipo.valueOf(o.getString("t")), o.getBoolean("b"), o.getString("d"), if (o.has("s")) o.getLong("s") else null)
            } catch (_: JSONException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
    }
}

private const val HORA = 3_600_000L
private const val DIA = 24 * HORA
private const val MES = 30 * DIA

/** El latido va cada 30 minutos, pero Android lo retrasa con el móvil en reposo. */
const val CORTE = 2 * HORA

/** Lo que puede tardar Android en lanzar el servicio tras arrancar sin que sea raro. */
private const val MARGEN_ARRANQUE = 10 * 60_000L

/** Decide qué apuntar al iniciarse la vigilancia. */
fun eventosDeInicio(
    recienActivada: Boolean,
    cuentaAnterior: Int?,
    cuentaActual: Int?,
    apagadoLimpio: Boolean,
    horaArranque: Long,
    ahora: Long,
    bloqueado: Boolean,
    ultimaSenal: Long?,
): List<Evento> {
    if (recienActivada) return listOf(Evento(ahora, Tipo.ACTIVADA, bloqueado))
    if (cuentaAnterior == null || cuentaActual == null || cuentaActual == cuentaAnterior) {
        return listOf(Evento(ahora, Tipo.REANUDADA, bloqueado, desde = ultimaSenal))
    }
    val salida = ArrayList<Evento>()
    val saltos = cuentaActual - cuentaAnterior - 1
    if (saltos != 0) {
        salida += Evento(
            horaArranque, Tipo.ARRANQUES_PERDIDOS, true,
            if (saltos > 0) "Cantidad: $saltos" else "El contador de arranques ha retrocedido ($cuentaAnterior a $cuentaActual)",
        )
    }
    val viva = ultimaSenal != null && horaArranque - ultimaSenal in -CORTE..CORTE
    val tipo = when {
        apagadoLimpio && saltos == 0 -> Tipo.ARRANQUE
        viva && saltos == 0 -> Tipo.ARRANQUE_BRUSCO
        else -> Tipo.ARRANQUE_DUDOSO
    }
    salida += Evento(horaArranque, tipo, true, "Arranque n.º $cuentaActual", if (tipo == Tipo.ARRANQUE_DUDOSO) ultimaSenal else null)
    if (ahora - horaArranque > MARGEN_ARRANQUE) salida += Evento(ahora, Tipo.TARDIA, bloqueado, desde = horaArranque)
    return salida
}

/** Convierte el goteo de avisos USB de Android en una entrada por conexión. */
class DetectorUsb {
    private var conectado = false
    private var ultimoCorte = Long.MIN_VALUE / 2
    private var ultimoBloqueo = false

    /** Android repite el último estado al apuntarse: no es una conexión nueva. */
    fun inicial(datos: Boolean, ahora: Long, bloqueado: Boolean): Evento? {
        conectado = datos
        ultimoBloqueo = bloqueado
        return if (datos) Evento(ahora, Tipo.YA_CONECTADO, bloqueado, "Datos USB") else null
    }

    fun cambio(datos: Boolean, ahora: Long, bloqueado: Boolean, adb: Boolean): Evento? {
        val sube = datos && !conectado
        if (!datos && conectado) ultimoCorte = ahora
        conectado = datos
        if (!sube) return null
        // Al cambiar de modo, Android corta y vuelve a conectar en un instante.
        val repetida = ahora - ultimoCorte in 0 until 3_000 && bloqueado == ultimoBloqueo
        ultimoBloqueo = bloqueado
        if (repetida) return null
        return Evento(ahora, Tipo.USB_DATOS, bloqueado, if (adb) "Con depuración USB activa" else "")
    }
}

private val FORMATO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
fun hora(t: Long): String = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(FORMATO)

private val FISICOS = setOf(Tipo.USB_DATOS, Tipo.USB_APARATO, Tipo.TECLADO, Tipo.YA_CONECTADO)

fun esConexion(e: Evento): Boolean = e.tipo in FISICOS

/** Apps recién instaladas que piden una mirada. */
val APPS_VIGILAR = setOf(Tipo.APP_SOSPECHOSA, Tipo.APP_CONTROL)

private val RESPUESTAS = setOf(Tipo.RECONOCIDA, Tipo.NO_RECONOCIDA)

fun nombre(e: Evento): String = e.tipo.texto + if (e.detalle.isEmpty()) "" else ". ${e.detalle}"

fun contestar(e: Evento, eraYo: Boolean, ahora: Long): Evento =
    Evento(ahora, if (eraYo) Tipo.RECONOCIDA else Tipo.NO_RECONOCIDA, false, nombre(e), e.hora)

/** Última respuesta a cada conexión: true si eras tú, false si no, ausente si falta contestar. */
fun respuestas(eventos: List<Evento>): Map<Pair<Long, String>, Boolean> =
    eventos.filter { it.tipo in RESPUESTAS && it.desde != null }.associate { (it.desde!! to it.detalle) to (it.tipo == Tipo.RECONOCIDA) }

private fun horaCreible(e: Evento, ahora: Long) = e.hora in ANTES_IMPOSIBLE..ahora + DIA

/** Lo de hora imposible también cuenta: el reloj puede estar mal justo tras arrancar. */
private fun reciente(e: Evento, ahora: Long) = !horaCreible(e, ahora) || ahora - e.hora < MES

/** Conexiones que el usuario dijo que no eran suyas y después cambió a que sí. */
fun cambiadas(eventos: List<Evento>): Set<Pair<Long, String>> {
    val dadas = respuestas(eventos)
    val negadas = eventos.filter { it.tipo == Tipo.NO_RECONOCIDA && it.desde != null }.map { it.desde!! to it.detalle }
    return negadas.filter { dadas[it] == true }.toSet()
}

/** Lo que pide atención aunque ya se haya contestado: apps de las listas y conexiones negadas, lo más nuevo primero. */
fun alertas(eventos: List<Evento>, ahora: Long): List<Evento> {
    val dadas = respuestas(eventos)
    return eventos.filter { reciente(it, ahora) && (it.tipo in APPS_VIGILAR || it.tipo in FISICOS && dadas[it.hora to nombre(it)] == false) }.asReversed()
}

/** Conexiones con el móvil bloqueado que nadie ha contestado, de la más nueva a la más vieja. */
fun pendientes(eventos: List<Evento>, ahora: Long): List<Evento> {
    val dadas = respuestas(eventos)
    return eventos.filter { it.bloqueado && it.tipo in FISICOS && reciente(it, ahora) && (it.hora to nombre(it)) !in dadas }.asReversed()
}

fun describir(e: Evento): String = buildString {
    append(hora(e.hora)).append("  ").append(e.tipo.texto)
    if (e.bloqueado && e.tipo in FISICOS) append(", con el móvil BLOQUEADO")
    if (e.detalle.isNotEmpty()) append(". ").append(e.detalle)
    if (e.tipo in RESPUESTAS && e.desde != null) append(", del ").append(hora(e.desde))
    else if (e.tipo != Tipo.TARDIA && e.desde != null && e.hora - e.desde > CORTE) append(". Última señal antes del corte: ${hora(e.desde)}")
}

/** Tramos sin vigilar, en el orden en que se apuntaron. El final null es "hasta ahora". */
fun huecos(eventos: List<Evento>): List<Pair<Long, Long?>> {
    val salida = ArrayList<Pair<Long, Long?>>()
    var apagada: Long? = null
    for (e in eventos) {
        if (e.tipo in RESPUESTAS) continue
        if (e.tipo == Tipo.DESACTIVADA) {
            if (apagada == null) apagada = e.hora
        } else if (apagada != null && e.tipo == Tipo.ACTIVADA) {
            salida += apagada to e.hora
            apagada = null
        } else if (apagada == null && e.desde != null && (e.tipo == Tipo.TARDIA || e.hora - e.desde > CORTE)) {
            salida += e.desde to e.hora
        }
    }
    apagada?.let { salida += it to null }
    return salida
}

fun evaluarRegistro(eventos: List<Evento>, activada: Boolean, enMarcha: Boolean, ilegibles: Int, ahora: Long): List<Resultado> {
    fun r(n: Nivel, t: String, d: String, c: String = "") = Resultado(Seccion.REGISTRO, n, t, d, c, accion = Accion.VIGILANCIA.takeIf { n != Nivel.BIEN })
    fun lista(es: List<Evento>) = es.takeLast(5).joinToString("\n") { describir(it) }
    val salida = ArrayList<Resultado>()
    if (!activada) {
        salida += r(Nivel.DESCONOCIDO, "Vigilancia apagada", "No sé si alguien conecta o reinicia el móvil.", "Actívala en la pantalla Vigilancia.")
    } else if (!enMarcha) {
        salida += r(Nivel.REVISA, "La vigilancia estaba parada", "He pedido a Android que la relance. Lo que pasara mientras no está apuntado.", "Quita a Centinela el ahorro de batería en Ajustes > Aplicaciones y repite el análisis.")
    }
    if (ilegibles > 0) salida += r(Nivel.REVISA, "Registro dañado", "Líneas que no se pueden leer: $ilegibles. Puede ser un corte de batería o que alguien lo tocara.")

    val (creibles, raros) = eventos.partition { horaCreible(it, ahora) }
    val ultimos = eventos.filter { reciente(it, ahora) }
    if (raros.isNotEmpty()) salida += r(Nivel.REVISA, "Eventos con hora imposible: ${raros.size}", lista(raros), "El reloj estaba mal al apuntarlos o alguien lo cambió.")

    val malas = ultimos.filter { it.tipo == Tipo.APP_SOSPECHOSA }
    if (malas.isNotEmpty()) salida += r(Nivel.RIESGO, "Se instaló una app de las listas: ${malas.size}", lista(malas), "Mira la capa Apps. Aunque ya no esté, apunta la fecha.")
    val control = ultimos.filter { it.tipo == Tipo.APP_CONTROL }
    if (control.isNotEmpty()) salida += r(Nivel.REVISA, "Se instaló una app de control: ${control.size}", lista(control), "También se usan con permiso. Si no la pusiste tú, mira la capa Apps.")
    val dadas = respuestas(eventos)
    val ajenas = ultimos.filter { it.tipo in FISICOS && dadas[it.hora to nombre(it)] == false }
    if (ajenas.isNotEmpty()) salida += r(
        Nivel.RIESGO, "Conexiones que no reconoces: ${ajenas.size}", lista(ajenas),
        "Puede que alguien tuviera tu móvil en la mano, o que un aparato Bluetooth se conectara solo. Si no lo aclaras, cambia el bloqueo de pantalla por una contraseña larga, apaga la depuración USB y mira si hay apps que no conozcas. Si puede acabar en denuncia, no restablezcas el móvil: borrarías las pruebas.",
    )
    val fisicos = ultimos.filter { it.bloqueado && it.tipo in FISICOS && (it.hora to nombre(it)) !in dadas }
    if (fisicos.isNotEmpty()) salida += r(
        Nivel.REVISA, "Conexiones con el móvil bloqueado: ${fisicos.size}", lista(fisicos),
        "Contesta en Vigilancia si eras tú. Puede ser tu ordenador, tu coche o tus accesorios. Si a esa hora no tenías tú el móvil, alguien le conectó algo. No puedo saber qué equipo era.",
    )
    val tuyas = ultimos.filter { it.tipo in FISICOS && dadas[it.hora to nombre(it)] == true }
    val rectificadas = cambiadas(eventos)
    val (dudosas, claras) = tuyas.partition { (it.hora to nombre(it)) in rectificadas }
    if (dudosas.isNotEmpty()) salida += r(
        Nivel.REVISA, "Respuestas cambiadas: ${dudosas.size}", lista(dudosas),
        "Primero se dijo que no eras tú y después que sí. Si no lo cambiaste tú, alguien usó Centinela en tu móvil.",
    )
    val instaladas = ultimos.filter { it.tipo == Tipo.APP_BLOQUEADO }
    if (instaladas.isNotEmpty()) salida += r(
        Nivel.REVISA, "Apps instaladas con el móvil bloqueado: ${instaladas.size}", lista(instaladas),
        "Las tiendas también instalan solas. Mira si reconoces las apps.",
    )
    val bruscos = ultimos.filter { it.tipo in setOf(Tipo.ARRANQUE_BRUSCO, Tipo.ARRANQUE_DUDOSO, Tipo.ARRANQUES_PERDIDOS) }
    if (bruscos.isNotEmpty()) salida += r(
        Nivel.REVISA, "Reinicios que no cuadran: ${bruscos.size}", lista(bruscos),
        "Pasa si el móvil se cuelga, si fuerzas el reinicio con los botones, si la batería falla de golpe o si Android había parado la vigilancia. Si no fue nada de eso, desconfía.",
    )
    val otros = ultimos.filter { it.tipo == Tipo.ARRANQUE }
    if (otros.isNotEmpty()) salida += r(Nivel.REVISA, "Otros reinicios: ${otros.size}", lista(otros), "Comprueba que los hiciste tú o una actualización.")

    val sinVer = huecos(eventos).filter { (_, fin) -> fin == null || ahora - fin < MES }.filter { activada || it.second != null }
    if (sinVer.isNotEmpty()) salida += r(
        Nivel.REVISA, "Ratos sin vigilar: ${sinVer.size}",
        sinVer.takeLast(5).joinToString("\n") { (a, b) -> "De ${hora(a)} a ${b?.let(::hora) ?: "ahora"}" },
        "En esos ratos pudo pasar algo sin que yo lo viera. Si se repite tras cada reinicio, permite a Centinela el «inicio automático» (Xiaomi, Huawei, Oppo) y quítale el ahorro de batería.",
    )
    if (ultimos.any { it.tipo == Tipo.BORRADO }) salida += r(Nivel.REVISA, "El registro se borró", lista(ultimos.filter { it.tipo == Tipo.BORRADO }), "Si no fuiste tú, alguien usó Centinela en tu móvil.")

    if (activada && enMarcha && salida.isEmpty()) {
        val inicio = creibles.minOfOrNull { it.hora }
        val cortes = ultimos.count { it.tipo == Tipo.REANUDADA }
        salida += when {
            inicio == null -> r(Nivel.DESCONOCIDO, "Registro vacío", "No sé desde cuándo vigilo. Apaga y enciende la vigilancia.")
            ahora - inicio < DIA -> r(Nivel.DESCONOCIDO, "Vigilancia recién activada", "Solo apunto desde el ${hora(inicio)}. De antes no sé nada.")
            else -> r(Nivel.BIEN, if (claras.isEmpty()) "Nada raro apuntado" else "Nada más apuntado", "Desde el ${hora(maxOf(inicio, ahora - MES))}${if (cortes > 0) ", con cortes de menos de 2 horas: $cortes" else ""}. No veo los concentradores USB ni los cargadores que no usan datos.")
        }
    }
    if (claras.isNotEmpty()) salida += r(
        Nivel.BIEN, "Conexiones que diste por tuyas: ${claras.size}",
        claras.takeLast(5).joinToString("\n") { e ->
            val dicho = eventos.last { it.tipo == Tipo.RECONOCIDA && it.desde == e.hora && it.detalle == nombre(e) }
            "${describir(e)}. Contestado el ${hora(dicho.hora)}"
        },
        "Si no lo contestaste tú, alguien usó Centinela en tu móvil. Puedes cambiarlo en Vigilancia.",
    )
    return salida
}

/** 1 de enero de 2026: la app no existía antes. */
private const val ANTES_IMPOSIBLE = 1_767_225_600_000L
