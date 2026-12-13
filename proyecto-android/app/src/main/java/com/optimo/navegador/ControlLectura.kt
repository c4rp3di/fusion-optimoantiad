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
        }
    }

    fun probarVoz() {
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
        w.evaluateJavascript("window.__optimoLectura?window.__optimoLectura.texto():''") { crudo ->
            var texto = ""
            var idioma = ""
            try {
                val v = org.json.JSONTokener(crudo ?: "null").nextValue()
                if (v is String && v.isNotEmpty()) {
                    val o = org.json.JSONObject(v)
                    texto = o.optString("texto")
                    idioma = o.optString("lang")
                }
            } catch (e: Exception) {
                texto = ""
            }
            if (texto.isEmpty()) {
                g.avisar("No hay texto para leer")
            } else {
                pestanaVoz = p
                configurarVoz()
                avisarSiSinVolumen()
                lector.leer(texto, idioma)
                marcarVoz(p, true)
            }
        }
    }
}
