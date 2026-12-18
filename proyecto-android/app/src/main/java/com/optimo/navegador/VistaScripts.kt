package com.optimo.navegador

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

class GanchosScripts(
    /** Clave del sitio abierto (vacía si no es http/https). */
    val sitio: () -> String,
    val propios: () -> List<ReglaJs>,
    /** Pausa o reactiva uno de tus scripts (guarda y reinstala). */
    val activar: (ReglaJs, Boolean) -> Unit,
    /** Abre la lista de scripts del sitio (crear, editar, probar, borrar, importar). */
    val gestionar: () -> Unit,
    /** Evalúa JavaScript en la página abierta y entrega el texto devuelto. */
    val evaluar: (String, (String?) -> Unit) -> Unit,
    val reglaDe: (String) -> ReglaUrl?,
    /** Abre el diálogo de «Bloquear esta URL en este sitio». */
    val bloquear: (String) -> Unit,
    val quitarRegla: (ReglaUrl) -> Unit,
    val copiar: (String) -> Unit,
    val avisar: (String) -> Unit
)

/** Un script de la página: [url] vacía si va escrito en la propia página (entonces [tam] son sus caracteres). */
class ScriptPagina(val url: String, val tam: Long, val tipo: String, val asinc: Boolean, val diferido: Boolean, val modulo: Boolean, val dinamico: Boolean)

/**
 * Pestaña «Script» de las herramientas de desarrollo: arriba tus scripts del sitio (pausar, abrir el editor) y debajo los scripts que
 * carga la página, con su dominio y un botón para bloquear los de archivo. Solo lee: la lista sale de document.scripts y de los
 * recursos que la página ya cargó; no descarga nada.
 */
class VistaScripts(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: GanchosScripts
) {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private var cuerpo: LinearLayout? = null
    private var lista: List<ScriptPagina>? = null
    private var urlPagina = ""
    private var cargando = false
    private var firmaPropios = ""

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density + 0.5f).toInt()

    private fun fondo(color: Int, radio: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = radio.toFloat()
        return d
    }

    private fun texto(t: CharSequence, sp: Float, color: Int, negrita: Boolean = false, mono: Boolean = false): TextView {
        val v = TextView(act)
        v.text = t
        v.textSize = sp
        v.setTextColor(color)
        if (mono) v.typeface = Typeface.MONOSPACE
        if (negrita) v.setTypeface(v.typeface, Typeface.BOLD)
        return v
    }

    private fun chip(t: String, color: Int = paleta.texto, accion: () -> Unit): TextView {
        val v = texto(t, 12f, color)
        v.gravity = Gravity.CENTER
        v.setPadding(dp(12), dp(6), dp(12), dp(6))
        v.background = fondo(paleta.campo, dp(8))
        v.isClickable = true
        v.setOnClickListener { accion() }
        return v
    }

    private fun lpm(w: Int, h: Int, l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        p.setMargins(dp(l), dp(t), dp(r), dp(b))
        return p
    }

    fun construir(): View {
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        val barra = LinearLayout(act)
        barra.orientation = LinearLayout.HORIZONTAL
        barra.gravity = Gravity.CENTER_VERTICAL
        barra.setBackgroundColor(paleta.barra)
        barra.setPadding(dp(8), dp(4), dp(8), dp(4))
        barra.addView(chip("＋ / Editar mis scripts") { g.gestionar() }, lpm(0, dp(34), 0, 0, 6, 0).also { it.weight = 1f })
        barra.addView(chip("↻ Releer") { cargar() }, lpm(WRAP, dp(34), 0, 0, 0, 0))
        col.addView(barra, LinearLayout.LayoutParams(MATCH, WRAP))
        val sv = ScrollView(act)
        sv.setBackgroundColor(paleta.fondo)
        val c = LinearLayout(act)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(8), dp(8), dp(8), dp(16))
        sv.addView(c, FrameLayout.LayoutParams(MATCH, WRAP))
        col.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
        cuerpo = c
        pintar()
        return col
    }

    /** Olvida la lista de la página anterior (al cambiar de página o de pestaña del navegador). */
    fun olvidar() {
        lista = null
        cargando = false
    }

    /** Vuelve a pintar solo si cambiaron tus scripts (por ejemplo tras cerrar el editor). */
    fun refrescarPropios() {
        if (cuerpo == null) return
        if (firmaDePropios() != firmaPropios) pintar()
    }

    private fun firmaDePropios(): String = g.sitio() + "|" + g.propios().joinToString(";") { it.titulo + (if (it.activa) "+" else "-") + it.js.length }

    fun cargar() {
        pintar()
        if (cargando) return
        cargando = true
        g.evaluar(EXPR) { s ->
            cargando = false
            val o = DevFormato.objeto(s)
            if (o == null) {
                lista = null
            } else {
                urlPagina = o.optString("u")
                val arr = o.optJSONArray("l")
                val res = ArrayList<ScriptPagina>()
                if (arr != null) for (i in 0 until minOf(arr.length(), 400)) {
                    val x = arr.optJSONObject(i) ?: continue
                    res.add(ScriptPagina(x.optString("u"), x.optLong("n"), x.optString("t"), x.optInt("a") == 1, x.optInt("d") == 1, x.optInt("m") == 1, x.optInt("x") == 1))
                }
                lista = res
            }
            pintar()
        }
    }

    private fun seccion(c: LinearLayout, titulo: String) {
        val t = texto(titulo, 12f, paleta.acento, true)
        c.addView(t, lpm(MATCH, WRAP, 2, 10, 2, 4))
    }

    private fun pintar() {
        val c = cuerpo ?: return
        c.removeAllViews()
        firmaPropios = firmaDePropios()
        val sitio = g.sitio()

        seccion(c, "TUS SCRIPTS" + if (sitio.isEmpty()) "" else " EN $sitio")
        if (sitio.isEmpty()) {
            c.addView(texto("Solo se guardan scripts en páginas http/https.", 12f, paleta.tenue), lpm(MATCH, WRAP, 4, 0, 4, 4))
        } else {
            val propios = g.propios()
            if (propios.isEmpty()) {
                c.addView(texto("Aún no hay ninguno. Usa «＋ / Editar mis scripts» (o 💾 en la consola) para crear uno.", 12f, paleta.tenue), lpm(MATCH, WRAP, 4, 0, 4, 4))
            }
            for (r in propios) {
                val fila = LinearLayout(act)
                fila.orientation = LinearLayout.HORIZONTAL
                fila.gravity = Gravity.CENTER_VERTICAL
                fila.background = fondo(paleta.barra, dp(8))
                fila.setPadding(dp(10), dp(6), dp(6), dp(6))
                val tx = LinearLayout(act)
                tx.orientation = LinearLayout.VERTICAL
                val nombre = texto(r.titulo, 13f, if (r.activa) paleta.texto else paleta.tenue, true)
                nombre.maxLines = 1
                nombre.ellipsize = TextUtils.TruncateAt.END
                tx.addView(nombre, LinearLayout.LayoutParams(MATCH, WRAP))
                val cab = Userscripts.cabecera(r.js)
                val detalle = (if (r.activa) "Activo" else "En pausa") + " · " + r.js.length + " caracteres" +
                    (if (cab.hay) " · " + Userscripts.resumenPaginas(cab) else "")
                tx.addView(texto(detalle, 11f, paleta.tenue), LinearLayout.LayoutParams(MATCH, WRAP))
                tx.isClickable = true
                tx.setOnClickListener { g.gestionar() }
                fila.addView(tx, LinearLayout.LayoutParams(0, WRAP, 1f))
                fila.addView(chip(if (r.activa) "Pausar" else "Activar") {
                    g.activar(r, !r.activa)
                    pintar()
                }, lpm(WRAP, dp(34), 6, 0, 0, 0))
                c.addView(fila, lpm(MATCH, WRAP, 0, 0, 0, 5))
            }
        }

        seccion(c, "SCRIPTS QUE CARGA LA PÁGINA")
        val ls = lista
        if (ls == null) {
            if (cargando) c.addView(texto("Leyendo la página…", 12f, paleta.tenue), lpm(MATCH, WRAP, 4, 0, 4, 4))
            else c.addView(chip("Leer los scripts de esta página") { cargar() }, lpm(WRAP, dp(36), 4, 2, 4, 4))
            return
        }
        val host = hostDe(urlPagina)
        val externos = ls.filter { it.url.isNotEmpty() }
        val enLinea = ls.filter { it.url.isEmpty() }
        val ajenos = externos.count { !esPropio(hostDe(it.url), host) }
        c.addView(
            texto(externos.size.toString() + " de archivo (" + ajenos + " de otros dominios) · " + enLinea.size + " escritos en la propia página", 11f, paleta.tenue),
            lpm(MATCH, WRAP, 4, 0, 4, 6)
        )
        for (s in externos.sortedBy { if (esPropio(hostDe(it.url), host)) 1 else 0 }) filaArchivo(c, s, host)
        if (enLinea.isNotEmpty()) {
            seccion(c, "ESCRITOS EN LA PROPIA PÁGINA")
            c.addView(texto("Forman parte del HTML: no se pueden bloquear por separado (para quitar un efecto, usa Elementos o un script tuyo).", 11f, paleta.tenue), lpm(MATCH, WRAP, 4, 0, 4, 4))
            for (s in enLinea) {
                val t = texto("script " + (if (s.tipo.isEmpty()) "" else "(" + s.tipo + ") ") + "· " + s.tam + " caracteres", 12f, paleta.texto, false, true)
                t.background = fondo(paleta.barra, dp(8))
                t.setPadding(dp(10), dp(6), dp(10), dp(6))
                c.addView(t, lpm(MATCH, WRAP, 0, 0, 0, 4))
            }
        }
    }

    private fun filaArchivo(c: LinearLayout, s: ScriptPagina, host: String) {
        val h = hostDe(s.url)
        val propio = esPropio(h, host)
        val regla = g.reglaDe(s.url)
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.background = fondo(paleta.barra, dp(8))
        fila.setPadding(dp(10), dp(6), dp(6), dp(6))
        val tx = LinearLayout(act)
        tx.orientation = LinearLayout.VERTICAL
        val nombre = texto(DevFormato.nombreUrl(s.url), 12f, paleta.texto, true, true)
        nombre.maxLines = 1
        nombre.ellipsize = TextUtils.TruncateAt.END
        tx.addView(nombre, LinearLayout.LayoutParams(MATCH, WRAP))
        val marcas = ArrayList<String>()
        marcas.add(if (propio) "del propio sitio" else "de otro dominio")
        if (s.modulo) marcas.add("módulo")
        if (s.asinc) marcas.add("async")
        if (s.diferido) marcas.add("defer")
        if (s.dinamico) marcas.add("añadido por otro script")
        val sub = texto(h + " · " + marcas.joinToString(", "), 11f, if (propio) paleta.tenue else paleta.advertencia)
        sub.maxLines = 2
        sub.ellipsize = TextUtils.TruncateAt.END
        tx.addView(sub, LinearLayout.LayoutParams(MATCH, WRAP))
        if (regla != null) {
            tx.addView(texto("⛔ Regla «Bloquear " + regla.patron + "»" + if (regla.activa) "" else " (en pausa)", 11f, paleta.advertencia), LinearLayout.LayoutParams(MATCH, WRAP))
        }
        tx.isClickable = true
        tx.setOnClickListener { g.copiar(s.url); g.avisar("URL copiada") }
        tx.setOnLongClickListener { g.copiar(s.url); g.avisar("URL copiada"); true }
        fila.addView(tx, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (regla != null) {
            fila.addView(chip("Quitar regla") {
                g.quitarRegla(regla)
                pintar()
            }, lpm(WRAP, dp(34), 6, 0, 0, 0))
        } else {
            fila.addView(chip("Bloquear", Color.parseColor("#E53935")) { g.bloquear(s.url) }, lpm(WRAP, dp(34), 6, 0, 0, 0))
        }
        c.addView(fila, lpm(MATCH, WRAP, 0, 0, 0, 5))
    }

    private fun hostDe(url: String): String =
        (try { java.net.URI(url).host } catch (e: Exception) { null } ?: "").lowercase().removePrefix("www.")

    /** «Del propio sitio»: el mismo dominio o un subdominio (y al revés: cdn.sitio.com y sitio.com). */
    private fun esPropio(h: String, pagina: String): Boolean {
        if (h.isEmpty() || pagina.isEmpty()) return true
        return h == pagina || h.endsWith(".$pagina") || pagina.endsWith(".$h")
    }

    companion object {
        /** Lee los scripts de la página: los de document.scripts y los que ya cargó y se quitaron del documento. */
        const val EXPR = "(function(){try{var o=[],v={},ss=document.scripts;" +
            "for(var i=0;i<ss.length&&o.length<400;i++){var s=ss[i],u=s.src||'';o.push({u:u,n:u?0:(s.text||'').length,t:s.type||'',a:s.async?1:0,d:s.defer?1:0,m:s.type==='module'?1:0});if(u)v[u]=1;}" +
            "try{var r=performance.getEntriesByType('resource');for(var j=0;j<r.length&&o.length<400;j++){var e=r[j];" +
            "if(e.initiatorType==='script'&&!v[e.name]){v[e.name]=1;o.push({u:e.name,n:0,t:'',a:0,d:0,m:0,x:1});}}}catch(e){}" +
            "return JSON.stringify({u:location.href,l:o});}catch(e){return '{}';}})()"
    }
}
