package es.centinela.nucleo

private const val INTERMEDIO = "CN=AdGuard Intermediate CA,"

/** Apps de filtrado que necesitan certificados propios: nombre exacto del certificado y paquete de la app. */
private val FILTROS = mapOf(
    "CN=AdGuard Personal CA," to "com.adguard.android",
    INTERMEDIO to "com.adguard.android",
)

/** [nombres]: autoridades añadidas por el usuario. El nombre se puede copiar, así que lo conocido es "revisa", nunca "bien". */
fun evaluarCertificados(nombres: List<String>, instaladas: (String) -> Boolean): List<Resultado> {
    fun r(n: Nivel, t: String, d: String, c: String = "", clase: Clase = Clase.PUERTA) = Resultado(Seccion.AJUSTES, n, t, d, c, clase, Accion.SEGURIDAD.takeIf { n != Nivel.BIEN })
    if (nombres.isEmpty()) {
        return listOf(r(Nivel.BIEN, "Sin certificados añadidos", "No hay autoridades añadidas por el usuario para leer tu tráfico. Las metidas en el propio sistema no las distingo."))
    }
    val donde = "Ajustes > Seguridad > Credenciales de confianza > Usuario."
    fun filtro(n: String) = FILTROS.keys.firstOrNull { "$n,".startsWith(it) && instaladas(FILTROS.getValue(it)) }
    val raros = nombres.filter { filtro(it) == null }
    val porFiltro = nombres.mapNotNull(::filtro).groupingBy { it }.eachCount()
    return listOfNotNull(
        if (raros.isEmpty()) null else r(
            Nivel.RIESGO, "Certificados desconocidos: ${raros.size}",
            "Permiten leer parte de tu tráfico cifrado: ${raros.take(5).joinToString("; ") { it.take(80) }}.",
            "Solo es normal si los puso tu empresa o una app de filtrado. Si no los reconoces, bórralos en $donde", Clase.SENAL,
        ),
        when {
            porFiltro.isEmpty() -> null
            porFiltro.values.any { it > 1 } -> r(
                Nivel.RIESGO, "Certificados de AdGuard: ${porFiltro.values.sum()}, con nombres repetidos",
                "Hay varios con el mismo nombre. Puede quedar uno viejo de otra instalación, o alguien ha puesto uno falso con el nombre copiado.",
                "Borra todos los de AdGuard en $donde Después vuelve a instalar el suyo desde la propia app de AdGuard.", Clase.SENAL,
            )
            else -> r(
                Nivel.REVISA, "Certificados de AdGuard: ${porFiltro.size}",
                "${porFiltro.keys.joinToString(" y ") { it.removePrefix("CN=").removeSuffix(",") }}. Tienes AdGuard instalado y usa certificados propios para filtrar webs cifradas. A cambio puede leer parte de tu tráfico. Solo compruebo el nombre, que se podría copiar.",
                when {
                    INTERMEDIO !in porFiltro -> "Si activaste tú el filtrado HTTPS, es normal. Si no, o si ya no lo usas, bórralo en $donde"
                    porFiltro.size == 1 -> "Este solo hace falta en móviles con root: si el tuyo no lo tiene, bórralo en $donde"
                    else -> "El «Intermediate» solo hace falta en móviles con root: si el tuyo no lo tiene, bórralo. El otro es normal si activaste tú el filtrado HTTPS. Están en $donde"
                },
            )
        },
    )
}
