package es.centinela.nucleo

import org.json.JSONException
import org.json.JSONObject

/** Lo que publica GitHub con cada versión: { "codigo": 13, "nombre": "0.1.13", "sha256": "..." } */
data class Version(val codigo: Int, val nombre: String, val sha256: String) {
    fun esNuevaPara(instalada: Long): Boolean = codigo > instalada

    companion object {
        private val NOMBRE = Regex("""\d{1,4}\.\d{1,4}\.\d{1,9}""")
        private val HUELLA = Regex("[0-9a-f]{64}")

        /** Lanza IllegalArgumentException si no es exactamente lo esperado: el nombre acaba en una dirección. */
        fun leer(texto: String): Version {
            val v = try {
                JSONObject(texto).let { Version(it.getInt("codigo"), it.getString("nombre"), it.getString("sha256")) }
            } catch (e: JSONException) {
                throw IllegalArgumentException("Versión mal formada", e)
            }
            require(v.codigo > 0 && NOMBRE.matches(v.nombre) && HUELLA.matches(v.sha256)) { "Versión no válida" }
            return v
        }
    }
}
