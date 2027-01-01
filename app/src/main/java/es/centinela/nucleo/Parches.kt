package es.centinela.nucleo

import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

private const val AVISO_SISTEMA = "Ajustes > Actualización de software (o Sistema > Actualizaciones)."

fun leerFecha(texto: String?): LocalDate? =
    try {
        texto?.trim()?.take(10)?.let(LocalDate::parse)
    } catch (_: DateTimeParseException) {
        null
    }

/** [parche] es la fecha que declara el fabricante; nadie garantiza que aplicara todos los arreglos. */
fun evaluarParche(parche: String?, informe: Informe?, hoy: LocalDate): Resultado {
    fun r(n: Nivel, t: String, d: String, c: String = "") = Resultado(Seccion.PARCHES, n, t, d, c, accion = Accion.ACTUALIZAR_SISTEMA.takeIf { n == Nivel.RIESGO || n == Nivel.REVISA })
    val fecha = leerFecha(parche)
        ?: return r(Nivel.DESCONOCIDO, "Sin fecha de parche", "El sistema no dice qué parche lleva.")
    val edad = ChronoUnit.DAYS.between(fecha, hoy)
    if (edad < -62) {
        return r(
            Nivel.DESCONOCIDO, "Fecha de parche imposible",
            "El móvil declara el parche $fecha y hoy es $hoy. O el reloj está mal o la fecha está manipulada.",
            "Comprueba la fecha y la hora del móvil.",
        )
    }
    val publicado = informe?.ultimoSistema
    if (informe == null || publicado == null) {
        val base = "Parche instalado: $fecha (hace ${maxOf(edad, 0)} días). No he podido compararlo con la lista de Google, así que solo juzgo por antigüedad."
        return when {
            edad <= 60 -> r(Nivel.DESCONOCIDO, "Parche reciente, sin comparar", base, "Conéctate a internet y repite el análisis.")
            edad <= 120 -> r(Nivel.REVISA, "Parche con más de dos meses", base, AVISO_SISTEMA)
            else -> r(Nivel.RIESGO, "Parche muy antiguo", base, AVISO_SISTEMA)
        }
    }
    if (congelada(publicado, hoy)) {
        return r(
            Nivel.RIESGO, "Tu versión de Android ya no recibe arreglos",
            "Parche instalado: $fecha. Lo último que se publicó para tu versión es del $publicado. Los fallos descubiertos después se quedan abiertos.",
            "Mira si hay una versión de Android más nueva para tu móvil. Si no la hay, no lo uses para cosas delicadas.",
        ).copy(accion = null)
    }
    val pendientes = informe.fallos.filterKeys { it > fecha }
    val grupos = pendientes.values.flatten()
    val sistema = grupos.filter { "system" in it.componentes }
    if (sistema.isEmpty() && grupos.isNotEmpty()) {
        val otros = grupos.filter { g -> g.componentes.none { '.' in it } }
        if (otros.isNotEmpty()) {
            val total = otros.flatMap { it.cves }.toSet().size
            val graves = otros.filter { it.severidad == "critical" }.flatMap { it.cves }.toSet().size
            return r(
                Nivel.REVISA, "Sistema al día, puede que falten arreglos de piezas",
                "Parche instalado: $fecha. Fallos de chips y controladores corregidos después: $total" +
                    (if (graves > 0) ", críticos: $graves" else "") + ". Solo cuentan si tu móvil lleva esas piezas.",
                AVISO_SISTEMA,
            )
        }
    }
    if (sistema.isEmpty()) {
        return r(
            Nivel.BIEN, "Parche al día",
            "Parche instalado: $fecha. Último publicado para el sistema: $publicado. " +
                "Es lo que declara el fabricante; no puedo comprobar que aplicara cada arreglo.",
        )
    }
    val cves = sistema.flatMap { it.cves }.toSet()
    val criticos = sistema.filter { it.severidad == "critical" }.flatMap { it.cves }.toSet()
    val chips = grupos.filter { "vendor" in it.componentes }.flatMap { it.cves }.toSet() - cves
    val primero = pendientes.filterValues { gs -> gs.any { "system" in it.componentes } }.keys.min()
    val retraso = ChronoUnit.DAYS.between(primero, hoy)
    val minimo = informe.masAntiguo?.let { fecha < it } == true
    val detalle = buildString {
        append("Parche instalado: $fecha. Último publicado: $publicado. ")
        append("Fallos del sistema corregidos después de tu parche: ")
        if (minimo) append("al menos ")
        append(cves.size)
        if (criticos.isNotEmpty()) append(", críticos: ${criticos.size}")
        append(".")
        val muestra = (criticos.ifEmpty { cves }).sorted().take(5)
        if (muestra.isNotEmpty()) append(" Ejemplos: ${muestra.joinToString()}.")
        if (chips.isNotEmpty()) append(" Fallos de chips concretos, que solo cuentan si tu móvil los lleva: ${chips.size}.")
        append(" Tu fabricante puede haber arreglado alguno por su cuenta.")
    }
    return if (retraso > 45) {
        r(Nivel.RIESGO, "Faltan parches desde hace ${if (retraso < 60) "$retraso días" else "${retraso / 30} meses"}", detalle, "$AVISO_SISTEMA Si no hay nada nuevo, tu fabricante va tarde o ha dejado de actualizar este modelo.")
    } else {
        r(Nivel.REVISA, "Hay un parche más nuevo", detalle, "$AVISO_SISTEMA Muchos fabricantes tardan unas semanas.")
    }
}

/** Módulos que se actualizan por Google Play. [version] es la del paquete "modulemetadata". */
fun evaluarModulos(version: String?, informe: Informe?, hoy: LocalDate): Resultado {
    fun r(n: Nivel, t: String, d: String, c: String = "") = Resultado(Seccion.PARCHES, n, t, d, c, accion = Accion.SEGURIDAD.takeIf { n == Nivel.RIESGO || n == Nivel.REVISA })
    val fecha = leerFecha(version)
        ?: return r(Nivel.DESCONOCIDO, "Módulos de Google Play: sin fecha", "Este móvil no dice la fecha de sus módulos de sistema. Es normal en móviles sin servicios de Google.")
    val publicado = informe?.ultimoModulos
        ?: return r(Nivel.DESCONOCIDO, "Módulos de Google Play: sin comparar", "Versión instalada: $fecha. No tengo con qué compararla.")
    val atraso = ChronoUnit.DAYS.between(fecha, publicado)
    val detalle = "Versión instalada: $fecha. Último arreglo publicado para estos módulos: $publicado."
    return when {
        congelada(publicado, hoy) -> r(Nivel.DESCONOCIDO, "Módulos de Google Play: lista sin novedades", "$detalle La lista lleva meses sin cambios, así que estar al nivel no demuestra nada.")
        atraso <= 0 -> r(Nivel.BIEN, "Módulos de Google Play al día", detalle)
        else -> r(Nivel.REVISA, "Módulos de Google Play atrasados", if (atraso <= 45) "$detalle Ir un mes por detrás es habitual." else detalle, "Ajustes > Seguridad > Actualización del sistema de Google Play, y reinicia.")
    }
}
