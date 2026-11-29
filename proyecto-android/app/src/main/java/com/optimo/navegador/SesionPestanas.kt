package com.optimo.navegador

import android.content.Context
import org.json.JSONArray

/**
 * Sesión de pestañas: qué pestañas normales se reabren al volver a Optimo. Guarda, cifradas, las direcciones y los identificadores de las
 * pestañas (con ellos se reencuentran sus miniaturas en disco, ver [Miniaturas]) y cuál estaba activa.
 */
object SesionPestanas {
    private const val PREFS = "optimo_sesion"
    private const val MAX = 10

    /** Una pestaña guardada: su identificador (0 si la sesión es de una versión antigua) y su dirección ("" = pantalla de inicio). */
    class Entrada(val id: Int, val url: String)

    class Guardada(val entradas: List<Entrada>, val activa: Int)

    fun borrar(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        Miniaturas.borrarDisco()
    }

    fun guardar(ctx: Context, ajustes: Ajustes, pestanas: List<Pestana>, actual: Pestana?) {
        if (!ajustes.guardarSesion) {
            borrar(ctx)
            return
        }
        val urls = JSONArray()
        val ids = JSONArray()
        val idsLista = ArrayList<Int>()
        var activa = 0
        var n = 0
        for (p in pestanas) {
            if (p.privada || p.sinConexion || p.appWeb) continue
            if (p === actual) activa = n
            urls.put(if (p.inicio) "" else p.url)
            ids.put(p.id)
            idsLista.add(p.id)
            n++
        }
        val cifrada = AlmacenSeguro.cifrarTexto(urls.toString(), "sesion")
        val ed = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        ed.remove("urls") // formato antiguo, en texto plano
        if (cifrada != null) ed.putString("urls_c", cifrada) else ed.remove("urls_c")
        ed.putString("ids", ids.toString())
        ed.putInt("activa", activa)
        ed.apply()
        Miniaturas.guardar(idsLista)
    }

    /** La sesión guardada, o null si no hay (o no se guarda). Como mucho [MAX] pestañas. */
    fun leer(ctx: Context, ajustes: Ajustes): Guardada? {
        if (!ajustes.guardarSesion) return null
        return try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val cifrada = sp.getString("urls_c", null)
            val texto = (if (cifrada != null) AlmacenSeguro.descifrarTexto(cifrada, "sesion") else sp.getString("urls", null)) ?: return null
            val arr = JSONArray(texto)
            val ids = try { JSONArray(sp.getString("ids", "[]")) } catch (e: Exception) { JSONArray() }
            val lista = ArrayList<Entrada>()
            for (i in 0 until minOf(arr.length(), MAX)) lista.add(Entrada(if (ids.length() == arr.length()) ids.optInt(i, 0) else 0, arr.getString(i)))
            if (lista.isEmpty()) null else Guardada(lista, sp.getInt("activa", 0))
        } catch (e: Exception) {
            null
        }
    }
}
