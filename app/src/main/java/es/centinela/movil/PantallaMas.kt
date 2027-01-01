package es.centinela.movil

import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.Switch

/** Conexión, fuentes y límites. */
class PantallaMas : Hoja() {
    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        cabecera("Conexión y límites")
        columna.addView(Switch(this).apply {
            text = "Usar internet al analizar"
            textSize = 17f
            typeface = resources.getFont(R.font.archivo_fuerte)
            setTextColor(CLARO)
            minHeight = dp(56)
            val estados = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(estados, intArrayOf(Tono.VERDE.cara, GUIA))
            trackTintList = ColorStateList(estados, intArrayOf(Tono.VERDE.izquierda, RAYA))
            isChecked = redPermitida
            setOnCheckedChangeListener { _, v -> redPermitida = v }
        }, ancho(18))
        columna.addView(parrafo("Sirve para comparar tus parches y certificados con las listas públicas. Consulta android-api.osv.dev y android.googleapis.com. No envía datos tuyos, pero esos servidores ven tu IP, tu versión de Android y que se consulta esa lista."), ancho(2))

        apartado("Lo que no puedo ver", "El spyware metido en el propio sistema, otros usuarios del móvil ni el perfil de trabajo. Que no encuentre nada no demuestra que no haya nada.")
        apartado("Actualizaciones", "«Buscar actualización» se conecta a github.com y a su almacén de archivos (githubusercontent.com), solo cuando lo pulsas. GitHub ve tu IP y que buscas esta app.")
        apartado(
            "Listas de apps espía",
            "Echap, stalkerware-indicators (CC BY 4.0).\nMVT, mvt-indicators (MIT).\nAmnistía Internacional, investigations (CC BY 2.0).\nConvertidas a un solo archivo, sin lo que no se puede buscar desde una app.",
        )
        apartado("Otros", "Certificados de Google: android/keyattestation (Apache 2.0).\nLetra: Archivo, de Omnibus-Type (OFL 1.1).")
    }

    private fun apartado(nombre: String, cuerpo: String) {
        columna.addView(subtitulo(nombre), ancho(28))
        columna.addView(parrafo(cuerpo), ancho(6))
    }
}
