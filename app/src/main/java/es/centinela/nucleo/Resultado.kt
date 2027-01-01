package es.centinela.nucleo

enum class Nivel(val texto: String) {
    BIEN("BIEN"),
    REVISA("REVISA"),
    RIESGO("RIESGO"),
    DESCONOCIDO("NO SE PUEDE SABER"),
}

enum class Seccion(val titulo: String) {
    PARCHES("Parches de seguridad"),
    KERNEL("Kernel"),
    ARRANQUE("Arranque del sistema"),
    AJUSTES("Ajustes"),
    APPS("Aplicaciones"),
    REGISTRO("USB y reinicios"),
}

/** SENAL: apunta a que alguien ha entrado. PUERTA: facilita entrar, pero no dice que haya pasado. */
enum class Clase { SENAL, PUERTA }

private val DE_INTRUSION = setOf(Seccion.APPS, Seccion.ARRANQUE, Seccion.REGISTRO)

data class Resultado(
    val seccion: Seccion,
    val nivel: Nivel,
    val titulo: String,
    val detalle: String,
    val consejo: String = "",
    val clase: Clase = if (seccion in DE_INTRUSION) Clase.SENAL else Clase.PUERTA,
)

data class Resumen(val nivel: Nivel, val frase: String, val corta: String)

/** Nunca afirma que el móvil esté limpio: una app normal no puede saberlo. */
fun resumir(resultados: List<Resultado>): Resumen {
    if (resultados.isEmpty()) return Resumen(Nivel.DESCONOCIDO, "No se ha podido comprobar nada.", "No he podido comprobar nada.")
    val (senales, resto) = resultados.partition { it.clase == Clase.SENAL }
    val graves = senales.count { it.nivel == Nivel.RIESGO }
    val puertas = resto.count { it.nivel == Nivel.RIESGO }
    val dudas = resultados.count { it.nivel == Nivel.REVISA }
    val ciegos = resultados.count { it.nivel == Nivel.DESCONOCIDO }
    // Solo se dice "sin señales" si apps y arranque se miraron de verdad y nada quedó en duda.
    val principales = listOf(Seccion.APPS, Seccion.ARRANQUE).count { s -> senales.any { it.seccion == s && it.nivel == Nivel.BIEN } }
    val sinSenales = graves == 0 && principales == 2 && senales.none { it.nivel == Nivel.REVISA }

    val frase = listOfNotNull(
        when {
            graves > 0 -> "Posibles señales de intrusión: $graves."
            sinSenales -> "No veo señales de intrusión en las apps ni en el arranque."
            else -> null
        },
        "Puertas abiertas que conviene cerrar: $puertas.".takeIf { puertas > 0 },
        "Cosas que revisar: $dudas.".takeIf { dudas > 0 },
        "Sin poder comprobar: $ciegos.".takeIf { ciegos > 0 },
    ).joinToString(" ")
    return when {
        graves > 0 -> Resumen(Nivel.RIESGO, frase, "Hay posibles señales de intrusión. Míralas abajo.")
        puertas > 0 && sinSenales -> Resumen(Nivel.RIESGO, frase, "Hay puertas abiertas. Sin señales de intrusión en apps ni arranque.")
        puertas > 0 -> Resumen(Nivel.RIESGO, frase, "Hay puertas abiertas y cosas por aclarar.")
        dudas > 0 -> Resumen(Nivel.REVISA, frase, "Hay cosas que revisar. Las tienes abajo.")
        principales == 0 -> Resumen(Nivel.DESCONOCIDO, frase, "No he podido comprobar lo principal.")
        principales == 1 -> Resumen(Nivel.DESCONOCIDO, frase, "Me falta por comprobar parte de lo principal.")
        ciegos > 0 -> Resumen(Nivel.DESCONOCIDO, frase, "Sin indicios en lo que he podido mirar. Falta algo por comprobar.")
        else -> Resumen(Nivel.BIEN, frase, "No he encontrado indicios de problemas.")
    }
}
