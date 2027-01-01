package es.centinela.nucleo

/** Lector DER mínimo y estricto con los límites. Solo lo que hace falta para la atestación. */
class DerInvalido(mensaje: String) : Exception(mensaje)

class Der private constructor(
    private val datos: ByteArray,
    val clase: Int,
    val construido: Boolean,
    val etiqueta: Int,
    private val inicio: Int,
    private val fin: Int,
) {
    val contenido: ByteArray get() = datos.copyOfRange(inicio, fin)

    fun hijos(): List<Der> {
        if (!construido) throw DerInvalido("No es un elemento compuesto")
        val salida = ArrayList<Der>()
        var pos = inicio
        while (pos < fin) {
            val (e, sig) = leer(datos, pos, fin)
            salida += e
            pos = sig
        }
        return salida
    }

    fun entero(): Long {
        exige(UNIVERSAL, ENTERO, ENUMERADO)
        val n = fin - inicio
        if (n !in 1..8) throw DerInvalido("Entero fuera de rango")
        var v = datos[inicio].toLong()
        for (i in inicio + 1 until fin) v = (v shl 8) or (datos[i].toLong() and 0xff)
        return v
    }

    fun booleano(): Boolean {
        exige(UNIVERSAL, BOOLEANO)
        if (fin - inicio != 1) throw DerInvalido("Booleano mal formado")
        return when (datos[inicio].toInt() and 0xff) {
            0x00 -> false
            0xff -> true
            else -> throw DerInvalido("Booleano no canónico")
        }
    }

    fun octetos(): ByteArray {
        exige(UNIVERSAL, OCTETOS)
        return contenido
    }

    fun secuencia(): List<Der> {
        exige(UNIVERSAL, SECUENCIA)
        return hijos()
    }

    private fun exige(c: Int, vararg etiquetas: Int) {
        if (clase != c || etiqueta !in etiquetas) throw DerInvalido("Etiqueta inesperada $clase/$etiqueta")
    }

    companion object {
        const val UNIVERSAL = 0
        const val CONTEXTO = 2
        const val BOOLEANO = 1
        const val ENTERO = 2
        const val OCTETOS = 4
        const val ENUMERADO = 10
        const val SECUENCIA = 16

        fun leerTodo(bytes: ByteArray): Der {
            val (e, sig) = leer(bytes, 0, bytes.size)
            if (sig != bytes.size) throw DerInvalido("Sobran datos al final")
            return e
        }

        private fun leer(d: ByteArray, desde: Int, limite: Int): Pair<Der, Int> {
            var pos = desde
            fun octeto(): Int {
                if (pos >= limite) throw DerInvalido("Datos cortados")
                return d[pos++].toInt() and 0xff
            }
            val primero = octeto()
            var etiqueta = primero and 0x1f
            if (etiqueta == 0x1f) {
                etiqueta = 0
                var n = 0
                do {
                    val b = octeto()
                    if (++n > 4) throw DerInvalido("Etiqueta demasiado larga")
                    etiqueta = (etiqueta shl 7) or (b and 0x7f)
                } while (b and 0x80 != 0)
            }
            val l = octeto()
            val largo = when {
                l < 0x80 -> l
                l == 0x80 || l > 0x84 -> throw DerInvalido("Longitud no admitida")
                else -> {
                    var v = 0L
                    repeat(l and 0x7f) { v = (v shl 8) or octeto().toLong() }
                    if (v > limite - pos) throw DerInvalido("Longitud fuera de rango")
                    v.toInt()
                }
            }
            if (largo > limite - pos) throw DerInvalido("Longitud fuera de rango")
            return Der(d, primero shr 6, primero and 0x20 != 0, etiqueta, pos, pos + largo) to pos + largo
        }
    }
}
