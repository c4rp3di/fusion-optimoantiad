package com.optimo.navegador

import android.app.Activity
import android.content.Intent
import android.net.Uri
import org.json.JSONObject

/** Lo que la copia de seguridad necesita de MainActivity. */
interface AnfitrionControlCopia : ConAviso {
    /** Lista de opciones (en el panel lateral): título y (texto, acción). */
    fun opciones(titulo: String?, items: List<Pair<String, () -> Unit>>)
    fun nuevoDialogo(): DialogoHoja
}

/**
 * Copia de seguridad: exporta a un archivo JSON (marcadores, reglas de sitios y anuncios, y ajustes) e importa una copia hecha
 * antes, validándola y pidiendo confirmación. El resultado del selector de archivos llega a MainActivity (`onActivityResult`),
 * que lo entrega a [escribir] o [leer] con el código de petición correspondiente.
 */
class ControlCopia(
    private val act: Activity,
    private val ajustes: Ajustes,
    private val marcadores: Marcadores,
    private val g: AnfitrionControlCopia
) {
    companion object {
        const val REQ_EXPORTAR = 106
        const val REQ_IMPORTAR = 107
    }

    fun mostrar() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(Pair<String, () -> Unit>("Exportar a un archivo…", { confirmarExportar() }))
        items.add(Pair<String, () -> Unit>("Importar desde un archivo…", { elegirArchivoCopia() }))
        g.opciones("Copia de seguridad\nMarcadores, reglas de sitios y anuncios, y ajustes. No incluye historial, cookies ni permisos de sitios.", items)
    }

    private fun confirmarExportar() {
        g.nuevoDialogo()
            .setTitle("Exportar copia")
            .setMessage(
                "El archivo se guarda SIN cifrar (texto legible) con tus marcadores, reglas y ajustes. " +
                    "Guárdalo en un sitio privado y no lo compartas. No incluye historial, cookies, contraseñas ni permisos."
            )
            .setPositiveButton("Exportar") { _, _ ->
                val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
                i.addCategory(Intent.CATEGORY_OPENABLE)
                i.type = "application/json"
                i.putExtra(
                    Intent.EXTRA_TITLE,
                    "optimo-copia-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".json"
                )
                try {
                    act.startActivityForResult(i, REQ_EXPORTAR)
                } catch (e: Exception) {
                    g.avisar("Este móvil no tiene selector de archivos")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun elegirArchivoCopia() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        try {
            act.startActivityForResult(i, REQ_IMPORTAR)
        } catch (e: Exception) {
            g.avisar("Este móvil no tiene selector de archivos")
        }
    }

    fun escribir(uri: Uri) {
        try {
            val j = JSONObject()
            j.put("optimo", 1)
            j.put("fecha", System.currentTimeMillis())
            j.put("ajustes", ajustes.exportarJson())
            j.put("marcadores", marcadores.exportarJson())
            j.put("reglas", ReglasUsuario.exportarJson())
            val bytes = j.toString(2).toByteArray(Charsets.UTF_8)
            val salida = act.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("sin salida")
            salida.use { it.write(bytes) }
            g.avisar("Copia guardada (" + (bytes.size / 1024 + 1) + " KB)")
        } catch (e: Exception) {
            g.avisar("No se pudo guardar la copia")
        }
    }

    /** Lee y valida la copia (máx. 5 MB) y pide confirmación antes de aplicarla. */
    fun leer(uri: Uri) {
        val j: JSONObject? = try {
            val entrada = act.contentResolver.openInputStream(uri) ?: throw java.io.IOException("sin entrada")
            val buf = java.io.ByteArrayOutputStream()
            entrada.use { f ->
                val b = ByteArray(8192)
                while (true) {
                    val n = f.read(b)
                    if (n < 0) break
                    buf.write(b, 0, n)
                    if (buf.size() > 5 * 1024 * 1024) throw java.io.IOException("demasiado grande")
                }
            }
            JSONObject(buf.toString("UTF-8"))
        } catch (e: Exception) {
            null
        }
        if (j == null || j.optInt("optimo", 0) != 1) {
            g.avisar("No es una copia válida de Optimo")
            return
        }
        val nM = j.optJSONObject("marcadores")?.optJSONArray("marcadores")?.length() ?: 0
        val r = j.optJSONObject("reglas")
        val nR = (r?.optJSONArray("ocultar")?.length() ?: 0) + (r?.optJSONArray("estilos")?.length() ?: 0) +
            (r?.optJSONArray("dominios")?.length() ?: 0) + (r?.optJSONArray("scripts")?.length() ?: 0) +
            (r?.optJSONArray("urls")?.length() ?: 0) + (r?.optJSONArray("toques")?.length() ?: 0)
        val nJs = r?.optJSONArray("scripts")?.length() ?: 0
        val nToq = r?.optJSONArray("toques")?.length() ?: 0
        val nA = j.optJSONObject("ajustes")?.optJSONArray("valores")?.length() ?: 0
        g.nuevoDialogo()
            .setTitle("Importar copia")
            .setMessage(
                "La copia tiene " + nM + " marcadores, " + nR + " reglas y " + nA + " ajustes.\n\n" +
                    "Marcadores y reglas se AÑADEN a los que ya tienes (no se borra nada ni se duplican los repetidos). " +
                    "Los ajustes de la copia sustituyen a los actuales. Importa solo copias que hayas hecho tú." +
                    (if (nJs > 0) "\n\nATENCIÓN: incluye " + nJs + (if (nJs == 1) " script propio" else " scripts propios") + " que se ejecutarán en esos sitios." else "") +
                    (if (nToq > 0) "\n\nIncluye " + nToq + (if (nToq == 1) " toque automático" else " toques automáticos") + ": Optimo tocará solo esos elementos." else "")
            )
            .setPositiveButton("Importar") { _, _ ->
                try {
                    val ra = ajustes.importarJson(j.optJSONObject("ajustes") ?: JSONObject())
                    val rm = marcadores.importarJson(j.optJSONObject("marcadores") ?: JSONObject())
                    val rr = ReglasUsuario.importarJson(j.optJSONObject("reglas") ?: JSONObject())
                    g.avisar("Importado: " + rm.second + " marcadores, " + rr + " reglas, " + ra + " ajustes. Reinicia Optimo para aplicarlo todo")
                } catch (e: Exception) {
                    g.avisar("No se pudo importar la copia")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
