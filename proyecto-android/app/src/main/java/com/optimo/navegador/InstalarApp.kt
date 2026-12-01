package com.optimo.navegador

import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature

/** Perfiles de WebView de las aplicaciones (uno por aplicación: sus datos no se mezclan con nada). */
object PerfilesApps {
    val ok: Boolean by lazy {
        try { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) } catch (e: Throwable) { false }
    }

    /** Cookies y almacenamiento de la aplicación. False si el WebView no admite perfiles. */
    fun borrarDatos(x: AppInstalada): Boolean {
        if (!ok) return false
        return try {
            val p = ProfileStore.getInstance().getOrCreateProfile(x.perfil)
            p.cookieManager.removeAllCookies(null)
            p.cookieManager.flush()
            p.webStorage.deleteAllData()
            true
        } catch (e: Throwable) {
            false
        }
    }

    /** Quita el perfil entero; si sigue en uso (la ventana está abierta) al menos se vacía. */
    fun eliminar(x: AppInstalada) {
        if (!ok) return
        try {
            ProfileStore.getInstance().deleteProfile(x.perfil)
        } catch (e: Throwable) {
            borrarDatos(x)
        }
    }
}

/** Iconos en la pantalla de inicio del móvil (acceso directo fijado, igual que cualquier otra aplicación). */
object AtajosApps {
    /** 1 pedido al sistema, 0 el lanzador no lo admite. El sistema (o el lanzador) puede pedir confirmación al usuario. */
    fun fijar(act: Activity, x: AppInstalada): Boolean {
        return try {
            val sm = act.getSystemService(ShortcutManager::class.java)
            if (sm == null || !sm.isRequestPinShortcutSupported) return false
            val bmp = AppsInstaladas.icono(x) ?: return false
            val info = ShortcutInfo.Builder(act, "app_" + x.id)
                .setShortLabel(x.nombre.take(24))
                .setLongLabel(x.nombre.take(60))
                .setIcon(Icon.createWithAdaptiveBitmap(bmp))
                .setIntent(AppsInstaladas.intentAbrir(act, x))
                .build()
            sm.requestPinShortcut(info, null)
        } catch (e: Throwable) {
            false
        }
    }

    /** Pone al día nombre e icono del acceso directo ya fijado (el lanzador puede ignorarlo). */
    fun actualizar(act: Activity, x: AppInstalada) {
        try {
            val sm = act.getSystemService(ShortcutManager::class.java) ?: return
            val bmp = AppsInstaladas.icono(x) ?: return
            val info = ShortcutInfo.Builder(act, "app_" + x.id)
                .setShortLabel(x.nombre.take(24)).setLongLabel(x.nombre.take(60))
                .setIcon(Icon.createWithAdaptiveBitmap(bmp)).setIntent(AppsInstaladas.intentAbrir(act, x)).build()
            sm.updateShortcuts(listOf(info))
        } catch (e: Throwable) {
        }
    }

    fun quitar(act: Activity, x: AppInstalada) {
        try {
            act.getSystemService(ShortcutManager::class.java)?.disableShortcuts(listOf("app_" + x.id), "Aplicación desinstalada")
        } catch (e: Throwable) {
        }
    }
}

/** Hoja «Instalar como aplicación»: con manifiesto se instala tal cual (se puede cambiar nombre y modo); sin él, la hoja crea uno. */
object InstalarApp {
    const val REQ_GALERIA = 120
    private var alGaleria: ((Uri) -> Unit)? = null

    /** Desde MainActivity.onActivityResult. True si el resultado era de la galería de iconos. */
    fun resultado(act: Activity, req: Int, res: Int, data: Intent?): Boolean {
        if (req != REQ_GALERIA) return false
        val cb = alGaleria
        alGaleria = null
        val u = data?.data
        if (res == Activity.RESULT_OK && u != null && cb != null) cb(u)
        return true
    }

    private fun toast(act: Activity, t: String) = Toast.makeText(act, t, Toast.LENGTH_LONG).show()

    /** Punto de entrada: mira la página si aún no se ha mirado y abre la hoja. [alInstalar] avisa a quien llama (refrescar iconos y avisos). */
    fun iniciar(act: Activity, paleta: Paleta, ajustes: Ajustes, p: Pestana, alInstalar: () -> Unit) {
        val w = p.web
        val url = p.url
        if (w == null || !url.startsWith("http") || p.privada) {
            toast(act, "Esta página no se puede instalar")
            return
        }
        val previo = p.pwa
        if (previo != null && p.pwaUrl == url) {
            hoja(act, paleta, ajustes, url, p.titulo, previo, alInstalar)
            return
        }
        Pwa.sondear(act, w, url) { info ->
            p.pwa = info
            p.pwaUrl = url
            hoja(act, paleta, ajustes, url, p.titulo, info, alInstalar)
        }
    }

    private fun origen(url: String): String = Uri.parse(url).let { (it.scheme ?: "https") + "://" + it.authority + "/" }

    private fun hoja(act: Activity, paleta: Paleta, ajustes: Ajustes, url: String, titulo: String, info: InfoPwa?, alInstalar: () -> Unit) {
        if (act.isFinishing) return
        val host = Omnibox.hostDe(url)
        val existente = AppsInstaladas.paraUrl(url)
        if (existente != null) {
            Dialogos.confirmar(act, paleta, false, "Ya está instalada", "«" + existente.nombre + "» ya cubre esta dirección. ¿Instalarla otra vez con datos nuevos?", "Instalar otra", false) {
                abrirHoja(act, paleta, ajustes, url, titulo, info, alInstalar)
            }
            return
        }
        abrirHoja(act, paleta, ajustes, url, titulo, info, alInstalar)
    }

    private fun abrirHoja(act: Activity, paleta: Paleta, ajustes: Ajustes, url: String, titulo: String, info: InfoPwa?, alInstalar: () -> Unit) {
        val h = Hoja(act, paleta, false)
        val conManifiesto = info != null && info.tieneManifiesto
        val host = Omnibox.hostDe(url)
        var nombre = (info?.nombre ?: "").ifBlank { titulo.ifBlank { host } }.take(40)
        var fuente = if (info != null && info.iconos.isNotEmpty()) 1 else 0 // 0 letra, 1 de la página, 2 galería
        var color = if (info != null && info.colorTema != 0) info.colorTema else AppsInstaladas.COLORES[4]
        var alcance = 0 // 0 esta página, 1 inicio del sitio (solo sin manifiesto)
        var modo = 0
        var bmpPagina: Bitmap? = null
        var bmpGaleria: Bitmap? = null
        var cargandoIcono = false

        fun letra(): String = nombre.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"

        fun vistaPrevia(): Bitmap {
            val fondo = AppsInstaladas.fondoPara(info?.colorTema ?: 0)
            return when {
                fuente == 1 && bmpPagina != null -> AppsInstaladas.iconoDeImagen(bmpPagina!!, fondo)
                fuente == 2 && bmpGaleria != null -> AppsInstaladas.iconoDeImagen(bmpGaleria!!, Color.WHITE)
                else -> AppsInstaladas.iconoDeLetra(letra(), color)
            }
        }

        lateinit var pintar: () -> Unit

        fun cargarIconoPagina() {
            if (bmpPagina != null || cargandoIcono || info == null) return
            cargandoIcono = true
            Thread {
                var b: Bitmap? = null
                for (u in info.iconos.take(3)) {
                    b = Pwa.descargarIcono(u)
                    if (b != null) break
                }
                act.runOnUiThread {
                    cargandoIcono = false
                    bmpPagina = b
                    if (b == null && fuente == 1) {
                        fuente = 0
                        toast(act, "No se pudo bajar el icono de la página: se usa la letra")
                    }
                    pintar()
                }
            }.start()
        }

        pintar = {
            h.limpiar()
            h.encabezado("Instalar como aplicación")
            if (conManifiesto && info != null && info.valido) {
                h.nota("La web trae su manifiesto: se instala tal cual. Puedes cambiar el nombre y el modo.")
            } else if (conManifiesto) {
                h.nota("El manifiesto de esta web está incompleto. Optimo rellena lo que falta con lo que elijas aquí.")
            } else {
                h.nota("Esta página no trae manifiesto. Optimo creará uno con lo que elijas aquí; se guarda en tu móvil y la web no se entera.")
            }
            val previa = ImageView(act)
            previa.setImageBitmap(vistaPrevia())
            previa.scaleType = ImageView.ScaleType.CENTER_CROP
            val d = (64 * act.resources.displayMetrics.density).toInt()
            val marco = GradientDrawable()
            marco.cornerRadius = d / 4f
            previa.background = marco
            previa.clipToOutline = true
            val fila = LinearLayout(act)
            fila.orientation = LinearLayout.HORIZONTAL
            fila.gravity = Gravity.CENTER_VERTICAL
            fila.addView(previa, LinearLayout.LayoutParams(d, d))
            h.agregar(fila)
            h.campo("Nombre", nombre) { t ->
                nombre = t.take(40)
                if (fuente == 0) previa.setImageBitmap(vistaPrevia())
            }

            h.rotulo("Icono")
            val opciones = ArrayList<String>()
            val destinos = ArrayList<Int>()
            opciones.add("Letra y color"); destinos.add(0)
            if (info != null && info.iconos.isNotEmpty()) { opciones.add("De la página"); destinos.add(1) }
            opciones.add("Galería…"); destinos.add(2)
            h.segmentos(opciones, destinos.indexOf(fuente).coerceAtLeast(0)) { i ->
                val f = destinos[i]
                if (f == 2) {
                    alGaleria = { u ->
                        Thread {
                            val b = try {
                                act.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) }
                            } catch (e: Throwable) { null }
                            act.runOnUiThread {
                                if (b != null) { bmpGaleria = b; fuente = 2 } else toast(act, "No se pudo leer esa imagen")
                                pintar()
                            }
                        }.start()
                    }
                    try {
                        act.startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_GALERIA)
                    } catch (e: Exception) {
                        toast(act, "No hay galería disponible")
                    }
                } else {
                    fuente = f
                    if (f == 1) cargarIconoPagina()
                    pintar()
                }
            }
            if (fuente == 0) {
                val colores = LinearLayout(act)
                colores.orientation = LinearLayout.HORIZONTAL
                colores.setPadding(0, 10, 0, 4)
                val t = (32 * act.resources.displayMetrics.density).toInt()
                for (cc in AppsInstaladas.COLORES) {
                    val v = View(act)
                    val g = GradientDrawable()
                    g.shape = GradientDrawable.OVAL
                    g.setColor(cc)
                    if (cc == color) g.setStroke(5, paleta.texto)
                    v.background = g
                    v.setOnClickListener { color = cc; pintar() }
                    val lp = LinearLayout.LayoutParams(t, t)
                    lp.rightMargin = (10 * act.resources.displayMetrics.density).toInt()
                    colores.addView(v, lp)
                }
                h.agregar(colores)
            } else if (fuente == 1) {
                h.nota(if (bmpPagina == null) "Bajando el icono de la página…" else "Icono de la propia web, con margen para que el sistema lo recorte bien.")
            }

            if (!conManifiesto) {
                h.rotulo("Abrir en")
                h.segmentos(listOf("Esta página", "Inicio del sitio"), alcance) { i -> alcance = i; pintar() }
            }
            h.rotulo("Ventana")
            h.segmentos(listOf("Independiente", "Con barra mínima"), modo) { i -> modo = i; pintar() }
            h.nota("Ámbito: " + host + ". Datos aislados, sin la sesión de tus pestañas." + if (!PerfilesApps.ok) " Tu WebView no admite perfiles: los datos se compartirían con Optimo." else "")

            h.boton("Instalar") {
                val nom = nombre.trim().ifEmpty { host }
                val inicio = if (conManifiesto && info != null) info.inicio else if (alcance == 1) origen(url) else url
                val ambito = if (conManifiesto && info != null) info.ambito
                else if (alcance == 1) origen(url) else url.substringBefore('?').substringBefore('#').substringBeforeLast('/') + "/"
                val app = AppInstalada(
                    AppsInstaladas.nuevoId(), nom, inicio, ambito, info?.colorTema ?: 0, modo, !(conManifiesto),
                    color, letra()
                )
                AppsInstaladas.guardarIcono(app, vistaPrevia())
                AppsInstaladas.agregar(app)
                h.cerrar()
                alInstalar()
                if (AtajosApps.fijar(act, app)) {
                    toast(act, "«" + nom + "» instalada. Confirma el icono si tu móvil lo pide (algunos piden el permiso «Acceso directo en pantalla de inicio»).")
                } else {
                    toast(act, "«" + nom + "» instalada. Tu lanzador no deja añadir iconos: ábrela desde la pantalla de inicio de Optimo o desde General › Aplicaciones instaladas.")
                }
            }
            h.boton("Cancelar") { h.cerrar() }
        }
        h.teclado(false)
        pintar()
        h.mostrar()
        if (fuente == 1) cargarIconoPagina()
    }
}
