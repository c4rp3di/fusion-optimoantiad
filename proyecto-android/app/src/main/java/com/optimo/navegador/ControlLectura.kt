package com.optimo.navegador

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager

/** Lo que el modo lectura y la voz necesitan de MainActivity: solo poder avisar. */
interface AnfitrionControlLectura : ConAviso

/**
 * Modo lectura y lectura en voz alta de la pestaña. Abre y cierra la vista de lectura (assets/lectura/lectura.js), recoge los
 * mensajes «optimo-lectura:…» que envía por la consola de la página (preferencias, voz, cerrar) y maneja el lector de voz
 * ([LectorVoz]). La pantalla de ajustes está en PanelMultimedia; aquí solo «Probar la voz» y el acceso a los ajustes de Android.
 */
class ControlLectura(
    private val act: Activity,
    private val ajustes: Ajustes,
    private val paleta: Paleta,
    private val g: AnfitrionControlLectura
) {
    private val lector = LectorVoz(act)
    private var pestanaVoz: Pestana? = null

    /** Texto de cada bloque de la vista de lectura y su idioma (lo que se está leyendo; los índices son los de la vista). */
    private var bloques: List<String> = emptyList()
    private var idioma = ""

    /** ¿Se está leyendo en voz alta esta pestaña? (no se suspende mientras tanto). */
    fun leyendoVozDe(p: Pestana): Boolean = pestanaVoz === p

    /** Libera el motor de síntesis (al destruirse la actividad). */
    fun cerrar() = lector.cerrar()

    /** La pestaña empieza a cargar otra página: la vista de lectura desaparece con la anterior, y la voz se calla. */
    fun alNavegar(p: Pestana) {
        if (pestanaVoz === p) {
            lector.parar()
            pestanaVoz = null
        }
    }

    fun abrir(p: Pestana) {
        val w = p.web
        if (w == null || p.inicio) {
            g.avisar("Abre primero una página")
            return
        }
        w.evaluateJavascript(Lectura.guion(act, ajustes, paleta.oscuro)) { r ->
            val v = (r ?: "").trim('"')
            if (v == "ok") {
                p.lectura = true
            } else if (v == "cerrado") {
                p.lectura = false
            } else if (v == "vacio") {
                g.avisar("Esta página no parece un artículo")
            } else {
                g.avisar("No se pudo abrir el modo lectura")
            }
        }
    }

    /** Mensajes «optimo-lectura:…» que envía la vista de lectura por la consola de la página. */
    fun alMensaje(p: Pestana, m: String) {
        if (m.startsWith("prefs:")) {
            Lectura.guardarPrefs(ajustes, m.substring(6))
        } else if (m == "cerrar") {
            p.lectura = false
            alNavegar(p)
        } else if (m == "voz" && p.lectura) {
            // Solo si la vista de lectura está abierta de verdad: una página cualquiera no puede hacer hablar a la app.
            alternarVoz(p)
        } else if (m.startsWith("ir:") && p.lectura && pestanaVoz === p) {
            // «ir:<bloque>:<posición>»: se tocó una palabra mientras se lee; se sigue desde ella.
            val partes = m.split(':')
            val b = partes.getOrNull(1)?.toIntOrNull()
            val o = partes.getOrNull(2)?.toIntOrNull()
            if (b != null && o != null && b in bloques.indices && o >= 0) leerDesde(p, b, o)
        }
    }

    fun probarVoz() {
        val q = pestanaVoz
        if (q != null) { // si se estaba leyendo una página, se deja de marcar
            pestanaVoz = null
            marcarVoz(q, false)
        }
        configurarVoz()
        lector.alTerminar = { }
        avisarSiSinVolumen()
        lector.leer("Hola. Así suena la lectura en voz alta de Optimo.", "")
    }

    fun abrirAjustesVoz() {
        try {
            act.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (e: Exception) {
            try {
                act.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
            } catch (e2: Exception) {
                g.avisar("No se pudieron abrir los ajustes de voz")
            }
        }
    }

    /** Pone al lector la velocidad y el tono de Ajustes y los avisos de fin y de fallo. */
    private fun configurarVoz() {
        lector.velocidad = ajustes.vozVelocidad / 100f
        lector.tono = ajustes.vozTono / 100f
        lector.alFallo = { motivo -> g.avisar(motivo) }
        // Marca en la página el bloque y la palabra que se están leyendo (solo con la vista de lectura de esa pestaña).
        lector.alBloque = { i -> ejecutarEnVoz("window.__optimoLectura&&window.__optimoLectura.bloque(" + i + ")") }
        lector.alPalabra = { i, ini, fin ->
            ejecutarEnVoz("window.__optimoLectura&&window.__optimoLectura.palabra(" + i + "," + ini + "," + fin + ")")
        }
        lector.alTerminar = {
            val q = pestanaVoz
            pestanaVoz = null
            if (q != null) marcarVoz(q, false)
        }
    }

    /** La voz sale por el volumen multimedia: a cero parece que «no funciona». */
    private fun avisarSiSinVolumen() {
        try {
            val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) g.avisar("El volumen multimedia está a cero")
        } catch (e: Exception) {
            // Sin aviso: no se pudo consultar el volumen.
        }
    }

    private fun ejecutarEnVoz(js: String) {
        pestanaVoz?.web?.evaluateJavascript(js, null)
    }

    private fun marcarVoz(p: Pestana, activa: Boolean) {
        p.web?.evaluateJavascript("window.__optimoLectura&&window.__optimoLectura.voz(" + activa + ")", null)
    }

    private fun alternarVoz(p: Pestana) {
        if (lector.hablando && pestanaVoz === p) {
            lector.parar()
            pestanaVoz = null
            marcarVoz(p, false)
            return
        }
        val w = p.web ?: return
        w.evaluateJavascript("window.__optimoLectura?window.__optimoLectura.bloques():''") { crudo ->
            val lista = ArrayList<String>()
            var lang = ""
            try {
                val v = org.json.JSONTokener(crudo ?: "null").nextValue()
                if (v is String && v.isNotEmpty()) {
                    val o = org.json.JSONObject(v)
                    lang = o.optString("lang")
                    val arr = o.optJSONArray("bloques")
                    if (arr != null) for (i in 0 until arr.length()) lista.add(arr.optString(i))
                }
            } catch (e: Exception) {
                lista.clear()
            }
            if (lista.isEmpty()) {
                g.avisar("No hay texto para leer")
            } else {
                bloques = lista
                idioma = lang
                leerDesde(p, 0, 0)
            }
        }
    }

    /** Lee la pestaña desde el carácter [posicion] del bloque [bloque] (0, 0 = desde el principio). */
    private fun leerDesde(p: Pestana, bloque: Int, posicion: Int) {
        pestanaVoz = p
        configurarVoz()
        avisarSiSinVolumen()
        lector.leerBloques(bloques, bloque, posicion, idioma)
        marcarVoz(p, true)
    }
}
