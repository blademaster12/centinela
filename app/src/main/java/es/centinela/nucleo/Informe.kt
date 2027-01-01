package es.centinela.nucleo

import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/** Los boletines salen cada pocos meses. Más de medio año sin novedades: esa lista ya no se actualiza. */
fun congelada(ultima: LocalDate?, hoy: LocalDate): Boolean = ultima == null || ChronoUnit.DAYS.between(ultima, hoy) > 180

data class GrupoFallos(val cves: List<String>, val severidad: String, val componentes: Set<String>)

/**
 * Informe público de fallos de Android (OSV), el mismo que usa androidx.security.state.
 * Formato: { "vulnerabilities": { "aaaa-mm-dd": [...] }, "kernel_lts_versions": { "aaaa-mm-dd": [...] } }
 */
class Informe(
    val fallos: Map<LocalDate, List<GrupoFallos>>,
    val kernels: List<VersionKernel>,
    /** Última fecha con versiones de kernel publicadas. */
    val ultimoKernel: LocalDate?,
) {
    /** Última fecha de parche publicada que incluye fallos del sistema. */
    val ultimoSistema: LocalDate? = ultima { "system" in it }

    /** Última fecha con fallos en los módulos que actualiza Google Play (sus componentes son nombres de paquete). */
    val ultimoModulos: LocalDate? = ultima { c -> c.any { '.' in it } }

    val masAntiguo: LocalDate? = fallos.keys.minOrNull()

    private fun ultima(filtro: (Set<String>) -> Boolean): LocalDate? =
        fallos.filterValues { grupos -> grupos.any { filtro(it.componentes) } }.keys.maxOrNull()

    fun kernelPublicado(v: VersionKernel): VersionKernel? =
        kernels.filter { it.mayor == v.mayor && it.menor == v.menor }.maxByOrNull { it.parche }

    companion object {
        /** Lanza IllegalArgumentException si el contenido no es un informe válido. */
        fun leer(texto: String): Informe {
            try {
                val raiz = JSONObject(texto)
                val fallos = LinkedHashMap<LocalDate, List<GrupoFallos>>()
                val v = raiz.getJSONObject("vulnerabilities")
                for (clave in v.keys()) {
                    val lista = v.getJSONArray(clave)
                    fallos[LocalDate.parse(clave)] = (0 until lista.length()).map { i ->
                        val g = lista.getJSONObject(i)
                        GrupoFallos(
                            cves = textos(g, "cve_identifiers"),
                            severidad = g.getString("severity").lowercase(),
                            componentes = textos(g, "components").map { it.lowercase() }.toSet(),
                        )
                    }
                }
                val kernels = ArrayList<VersionKernel>()
                var ultimoKernel: LocalDate? = null
                val k = raiz.getJSONObject("kernel_lts_versions")
                for (clave in k.keys()) {
                    val lista = k.getJSONArray(clave)
                    val fecha = LocalDate.parse(clave)
                    if (lista.length() > 0 && (ultimoKernel == null || fecha > ultimoKernel)) ultimoKernel = fecha
                    for (i in 0 until lista.length()) {
                        kernels += VersionKernel.leer(lista.getString(i))
                            ?: throw IllegalArgumentException("Versión de kernel no válida")
                    }
                }
                require(fallos.isNotEmpty()) { "Informe vacío" }
                return Informe(fallos, kernels, ultimoKernel)
            } catch (e: JSONException) {
                throw IllegalArgumentException("Informe mal formado", e)
            } catch (e: DateTimeParseException) {
                throw IllegalArgumentException("Fecha no válida en el informe", e)
            }
        }

        private fun textos(o: JSONObject, clave: String): List<String> {
            val a = o.getJSONArray(clave)
            return (0 until a.length()).map { a.getString(it) }
        }
    }
}
