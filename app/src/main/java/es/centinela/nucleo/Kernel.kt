package es.centinela.nucleo

import java.time.LocalDate

data class VersionKernel(val mayor: Int, val menor: Int, val parche: Int) {
    override fun toString() = "$mayor.$menor.$parche"

    /** Fin de mantenimiento en kernel.org, o null si no conozco la rama. */
    fun finDeRama(): LocalDate? =
        if (mayor < 5 || (mayor == 5 && menor < 10)) LocalDate.of(2025, 12, 31) else FIN["$mayor.$menor"]

    companion object {
        /** Fechas previstas en kernel.org/category/releases.html; a veces las alargan. */
        private val FIN = mapOf(
            "5.10" to LocalDate.of(2026, 12, 1), "5.15" to LocalDate.of(2026, 12, 1),
            "6.1" to LocalDate.of(2027, 12, 31), "6.6" to LocalDate.of(2027, 12, 31),
            "6.12" to LocalDate.of(2028, 12, 31), "6.18" to LocalDate.of(2028, 12, 31),
        )
        private val FORMATO = Regex("""^(\d{1,3})\.(\d{1,4})\.(\d{1,5})(?![\d.])""")

        fun leer(texto: String?): VersionKernel? {
            val m = FORMATO.find(texto?.trim() ?: return null) ?: return null
            val (a, b, c) = m.destructured
            return VersionKernel(a.toInt(), b.toInt(), c.toInt())
        }
    }
}

/**
 * Compara números de versión. Un fabricante puede aplicar arreglos sin subir el número, así que
 * ir por detrás es "posible riesgo", nunca una vulnerabilidad demostrada.
 */
fun evaluarKernel(texto: String?, informe: Informe?, hoy: LocalDate): Resultado {
    fun r(n: Nivel, t: String, d: String, c: String = "") = Resultado(Seccion.KERNEL, n, t, d, c, accion = Accion.ACTUALIZAR_SISTEMA.takeIf { n == Nivel.REVISA })
    val limite = "El número no lo dice todo: el fabricante puede haber arreglado fallos sin cambiarlo."
    val v = VersionKernel.leer(texto)
        ?: return r(Nivel.DESCONOCIDO, "Versión de kernel ilegible", "El sistema devuelve: ${texto?.take(80) ?: "nada"}.")
    val fin = v.finDeRama()
    if (fin != null && hoy > fin) {
        val comparado = informe?.kernelPublicado(v)?.let { " Último número publicado para Android: $it." } ?: ""
        return r(
            Nivel.REVISA, "Kernel $v: rama sin mantenimiento",
            "Según el calendario de kernel.org, la rama ${v.mayor}.${v.menor} dejó de corregirse a finales de ${fin.year}${if (fin.year < 2026) " o antes" else ""}. Dependes de lo que parcheen Google y tu fabricante.$comparado $limite",
            "Si el móvil ya no recibe parches mensuales, plantéate cambiarlo para cosas delicadas.",
        )
    }
    if (informe == null) {
        return r(Nivel.DESCONOCIDO, "Kernel $v: sin comparar", "No he podido descargar las versiones publicadas.", "Conéctate a internet y repite el análisis.")
    }
    val publicado = informe.kernelPublicado(v)
        ?: return r(Nivel.DESCONOCIDO, "Kernel $v: rama sin datos", "La lista de Google no trae la rama ${v.mayor}.${v.menor} para tu versión de Android.")
    if (congelada(informe.ultimoKernel, hoy)) {
        return r(Nivel.DESCONOCIDO, "Kernel $v: lista sin novedades", "Lo último publicado para tu versión de Android es del ${informe.ultimoKernel}. Estar a ese nivel no demuestra nada.")
    }
    return if (v.parche >= publicado.parche) {
        r(Nivel.BIEN, "Kernel $v: al nivel publicado", "Versión mínima publicada para tu rama: $publicado. $limite")
    } else {
        r(
            Nivel.REVISA, "Kernel $v: posible riesgo",
            "Versión publicada para tu rama: $publicado, vas ${publicado.parche - v.parche} por detrás. $limite",
            "Instala la última actualización del sistema.",
        )
    }
}
