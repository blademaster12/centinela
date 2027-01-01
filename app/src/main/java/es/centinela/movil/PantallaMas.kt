package es.centinela.movil

import android.os.Bundle

/** Conexión, fuentes y límites. */
class PantallaMas : Hoja() {
    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        cabecera("Conexión y límites")
        columna.addView(interruptor("Usar internet al analizar", redPermitida) { redPermitida = it }, ancho(18))
        columna.addView(parrafo("Sirve para comparar tus parches y certificados con las listas públicas. Consulta android-api.osv.dev y android.googleapis.com. No envía datos tuyos, pero esos servidores ven tu IP, tu versión de Android y que se consulta esa lista."), ancho(2))

        apartado("Lo que no puedo ver", "El spyware metido en el propio sistema, otros usuarios del móvil ni el perfil de trabajo. Que no encuentre nada no demuestra que no haya nada.")
        apartado("Actualizaciones", "Busco versiones nuevas una vez al día en github.com y en su almacén de archivos (githubusercontent.com). GitHub ve tu IP y que buscas esta app. Puedes apagarlo en la pantalla Versión: entonces solo me conecto cuando pulsas «Buscar actualización».")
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
