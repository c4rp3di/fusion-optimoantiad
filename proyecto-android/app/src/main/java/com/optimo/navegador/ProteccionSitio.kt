package com.optimo.navegador

import android.net.Uri

/** Lo que la protección por sitio necesita de la actividad: volver a instalar los scripts, recargar pestañas, avisar y mostrar listas. */
interface AnfitrionProteccionSitio {
    fun reinstalarAnuncios()

    /** Recarga las pestañas (no privadas o privadas, todas las que tengan página) cuya dirección cumpla [condicion]. */
    fun recargarPestanas(condicion: (String) -> Boolean)
    fun avisar(texto: String)
    fun opciones(titulo: String, items: List<Pair<String, () -> Unit>>)
    fun abrirCentro()
}

/**
 * Protección de cada sitio: pausar o reanudar el bloqueo de anuncios en un dominio (y sus subdominios). Aquí vive la lógica que antes
 * estaba en MainActivity; el almacenamiento sigue en [Ajustes] (`bloqueo_pausado`) y lo leen también el motor de anuncios y las
 * pantallas de privacidad y de personalizar sitio.
 */
class ProteccionSitio(private val ajustes: Ajustes, private val g: AnfitrionProteccionSitio) {

    private fun hostDeUrl(url: String): String =
        (try { Uri.parse(url).host } catch (e: Exception) { null } ?: "").lowercase().removePrefix("www.")

    /** ¿Está pausado el bloqueo en el sitio de [url] (la página, no el recurso que pide)? */
    fun pausadoEn(url: String): Boolean {
        if (url.isEmpty()) return false
        val host = try { Uri.parse(url).host } catch (e: Exception) { null } ?: return false
        return ajustes.bloqueoPausadoEn(host)
    }

    /** Menú ⋮ › «Bloqueo de anuncios en este sitio»: pausa o reanuda el bloqueo solo en ese dominio y recarga. */
    fun alternar(urlPagina: String) {
        val host = hostDeUrl(urlPagina)
        if (host.isEmpty()) return
        val pausar = !ajustes.bloqueoPausadoEn(host)
        ajustes.pausarBloqueoEn(host, pausar)
        g.reinstalarAnuncios()
        g.recargarPestanas { u -> u.isNotEmpty() && pausadoEn(u) == pausar }
        g.avisar(if (pausar) "Bloqueo pausado en $host. Recargando…" else "Bloqueo reanudado en $host. Recargando…")
    }

    /** Lista de sitios con el bloqueo pausado, para reanudar uno a uno. */
    fun mostrarPausados() {
        val sitios = ajustes.sitiosPausados()
        if (sitios.isEmpty()) {
            g.avisar("No hay sitios con el bloqueo pausado")
            g.abrirCentro()
            return
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (sitio in sitios) {
            items.add(Pair<String, () -> Unit>("Reanudar el bloqueo en $sitio", {
                ajustes.pausarBloqueoEn(sitio, false)
                g.reinstalarAnuncios()
                g.avisar("Bloqueo reanudado en $sitio. Recarga sus pestañas")
                mostrarPausados()
            }))
        }
        g.opciones("Bloqueo pausado en estos sitios", items)
    }
}
