package es.centinela.nucleo

import org.json.JSONException
import org.json.JSONObject

/** Lista de Google: { "entries": { "<serie en hexadecimal>": { "status": "REVOKED" } } } */
fun leerRevocados(texto: String): Set<String> =
    try {
        val e = JSONObject(texto).getJSONObject("entries")
        e.keys().asSequence().map { it.lowercase().trimStart('0') }.toSet()
    } catch (x: JSONException) {
        throw IllegalArgumentException("Lista de revocados mal formada", x)
    }
