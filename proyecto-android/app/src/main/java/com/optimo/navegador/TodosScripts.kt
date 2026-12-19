package com.optimo.navegador

import android.app.Activity

/**
 * «Todos mis scripts»: los scripts de todos los sitios en una sola lista, agrupados por sitio, con buscador, interruptor para
 * pausar y un toque para editarlos. Es solo una vista; guardar y borrar lo hace el editor de ScriptsSitio.
 */
class TodosScripts(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionScripts,
    private val p: Pestana
) {
    private var filtro = ""

    fun mostrar() {
        val h = Hoja(act, paleta, p.privada)
        val total = ReglasUsuario.listaJs().size
        h.teclado(true)
        h.encabezado("Todos mis scripts ($total)")
        if (total == 0) {
            h.nota("Aún no hay ningún script. Se crean desde el panel de desarrollo › Script, o con el asistente de recetas.")
        } else {
            var zonaRef: android.widget.LinearLayout? = null
            h.etiqueta("Buscar (nombre o sitio)")
            h.campo("ej. songsterr", "") { t ->
                filtro = t.trim().lowercase()
                zonaRef?.let { pintar(h, it) }
            }
            val zona = h.zona()
            zonaRef = zona
            pintar(h, zona)
        }
        h.boton("Cerrar") { h.cerrar() }
        h.mostrar()
    }

    private fun pintar(h: Hoja, zona: android.widget.LinearLayout) {
        h.llenar(zona) {
            val todos = ReglasUsuario.listaJs()
                .filter { filtro.isEmpty() || it.host.contains(filtro) || it.titulo.lowercase().contains(filtro) }
                .sortedWith(compareBy({ it.host }, { it.titulo.lowercase() }))
            if (todos.isEmpty()) {
                h.nota("Nada coincide con la búsqueda.")
                return@llenar
            }
            var sitioActual = ""
            for (r in todos) {
                if (r.host != sitioActual) {
                    sitioActual = r.host
                    h.rotulo(sitioActual + " (" + todos.count { it.host == sitioActual } + ")")
                }
                val cab = Userscripts.cabecera(r.js)
                h.interruptor(r.titulo, Userscripts.resumenPaginas(cab) + " · " + r.js.length + " caracteres", r.activa) { v ->
                    ReglasUsuario.activarJs(r, v)
                    g.reinstalar()
                    g.avisar(if (v) "Script activado" else "Script pausado")
                    pintar(h, zona)
                }
                h.fila("Editar «" + r.titulo + "»", null, null, false, "🧩") {
                    h.cerrar()
                    ScriptsSitio(act, paleta, g, p, r.host).editar(r)
                }
            }
        }
    }
}
