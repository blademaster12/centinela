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

/** Adónde llevar al usuario para arreglarlo. */
enum class Accion(val texto: String) {
    ACTUALIZAR_SISTEMA("Buscar parche"),
    DESARROLLADOR("Abrir el ajuste"),
    SEGURIDAD("Abrir Seguridad"),
    BLOQUEO("Poner un bloqueo"),
    VIGILANCIA("Ver la vigilancia"),
    VER_APP("Ver la app"),
}

data class Resultado(
    val seccion: Seccion,
    val nivel: Nivel,
    val titulo: String,
    val detalle: String,
    val consejo: String = "",
    val clase: Clase = if (seccion in DE_INTRUSION) Clase.SENAL else Clase.PUERTA,
    val accion: Accion? = null,
    /** Solo con VER_APP. */
    val paquete: String? = null,
)

private val GRAVEDAD = listOf(Nivel.RIESGO, Nivel.REVISA, Nivel.DESCONOCIDO, Nivel.BIEN)

fun List<Resultado>.porGravedad(): List<Resultado> = sortedBy { GRAVEDAD.indexOf(it.nivel) }

/** Lo peor de una sección, o null si no se ha mirado. */
fun List<Resultado>.peorDe(s: Seccion): Resultado? = filter { it.seccion == s }.porGravedad().firstOrNull()

private val NUMEROS = listOf("cero", "una", "dos", "tres", "cuatro", "cinco", "seis")

/** Título de la pantalla de resultado. Las capas son las secciones. */
fun tituloResultado(res: List<Resultado>): String {
    val riesgos = res.filter { it.nivel == Nivel.RIESGO }
    val capas = riesgos.map { it.seccion }.distinct().size
    return when {
        riesgos.any { it.clase == Clase.SENAL } -> "Puede que alguien haya entrado"
        capas == 1 -> "Esta capa está abierta"
        capas > 1 -> "Estas ${NUMEROS[capas]} capas están abiertas"
        res.any { it.nivel == Nivel.REVISA } -> if (res.any { it.nivel == Nivel.DESCONOCIDO }) "Hay cosas que revisar y otras que no he podido mirar" else "Hay cosas que revisar"
        res.any { it.nivel == Nivel.DESCONOCIDO } -> "Hay partes que no he podido mirar"
        else -> "No veo nada abierto"
    }
}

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
        graves > 0 -> Resumen(Nivel.RIESGO, frase, "Hay posibles señales de intrusión. Míralas.")
        puertas > 0 && sinSenales -> Resumen(Nivel.RIESGO, frase, "Hay puertas abiertas. Sin señales de intrusión en apps ni arranque.")
        puertas > 0 -> Resumen(Nivel.RIESGO, frase, "Hay puertas abiertas y cosas por aclarar.")
        dudas > 0 -> Resumen(Nivel.REVISA, frase, "Hay cosas que revisar.")
        principales == 0 -> Resumen(Nivel.DESCONOCIDO, frase, "No he podido comprobar lo principal.")
        principales == 1 -> Resumen(Nivel.DESCONOCIDO, frase, "Me falta por comprobar parte de lo principal.")
        ciegos > 0 -> Resumen(Nivel.DESCONOCIDO, frase, "Sin indicios en lo que he podido mirar. Falta algo por comprobar.")
        else -> Resumen(Nivel.BIEN, frase, "No he encontrado indicios de problemas.")
    }
}
