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

data class Resultado(
    val seccion: Seccion,
    val nivel: Nivel,
    val titulo: String,
    val detalle: String,
    val consejo: String = "",
)

data class Resumen(val nivel: Nivel, val frase: String)

/** Nunca afirma que el móvil esté limpio: una app normal no puede saberlo. */
fun resumir(resultados: List<Resultado>): Resumen {
    if (resultados.isEmpty()) return Resumen(Nivel.DESCONOCIDO, "No se ha podido comprobar nada.")
    val riesgos = resultados.count { it.nivel == Nivel.RIESGO }
    val dudas = resultados.count { it.nivel == Nivel.REVISA }
    val ciegos = resultados.count { it.nivel == Nivel.DESCONOCIDO }
    val cola = if (ciegos > 0) " Sin poder comprobar: $ciegos." else ""
    return when {
        riesgos > 0 -> Resumen(Nivel.RIESGO, "Riesgos encontrados: $riesgos. Cosas que revisar: $dudas.$cola")
        dudas > 0 -> Resumen(Nivel.REVISA, "Cosas que revisar: $dudas.$cola")
        ciegos > 0 -> Resumen(Nivel.DESCONOCIDO, "En lo que he podido mirar no hay indicios.$cola")
        else -> Resumen(Nivel.BIEN, "No he encontrado indicios de problemas.")
    }
}
