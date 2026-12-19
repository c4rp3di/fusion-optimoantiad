package com.optimo.navegador

import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.Charset
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject

/**
 * Red para los scripts propios (GM_xmlhttpRequest), con permisos:
 *  - solo a los dominios que el script nombra en @connect (y sus subdominios); «*», IPs y nombres sin punto no valen;
 *  - el script debe declarar @grant GM_xmlhttpRequest / GM.xmlHttpRequest y estar instalado (activo) en ese sitio;
 *  - cada petición lleva un testigo que solo conoce el código del script (no la web): la web no puede usar el canal;
 *  - nunca a la red local (RedSegura + ClienteSeguro, que también vigila el DNS rebinding), sin cookies, sin tu sesión;
 *  - solo GET, POST y HEAD; cuerpo de hasta 200 KB; respuesta de hasta 2 MB; 30 s; 4 peticiones a la vez;
 *  - cada redirección se vuelve a comprobar contra @connect.
 */
object RedScripts {
    const val MAX_PETICION = 200_000
    const val MAX_RESPUESTA = 2_000_000
    private const val MAX_CABECERAS = 30
    private val SIN_PERMITIR = setOf("host", "cookie", "cookie2", "content-length", "connection", "transfer-encoding", "upgrade", "expect", "te", "trailer")

    private val secreto = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private val enCurso = AtomicInteger(0)
    private val pool = Executors.newFixedThreadPool(3)

    /** Testigo de un script: depende del código y de un secreto que solo vive en esta ejecución de la app. */
    fun token(js: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(secreto)
        md.update(js.toByteArray(Charsets.UTF_8))
        return md.digest().joinToString("") { "%02x".format(it) }.take(32)
    }

    fun coincide(host: String, dominio: String): Boolean = host == dominio || host.endsWith(".$dominio")

    /** Sitios (hosts de las reglas) con algún script activo que pide red con dominios válidos: ahí se abre el canal. */
    fun hostsConRed(): List<String> = ReglasUsuario.hostsConReglas().filter { h ->
        ReglasUsuario.jsDe(h).any { val c = Userscripts.cabecera(it.js); Userscripts.pideRed(c) && Userscripts.dominiosRed(c).isNotEmpty() }
    }

    /** Mensaje de una página. [responder] puede llamarse desde cualquier hilo. */
    fun alMensaje(texto: String?, hostPagina: String, esPrincipal: Boolean, ua: String?, responder: (String) -> Unit) {
        if (!esPrincipal || texto == null || texto.length > MAX_PETICION + 20_000) return
        val o = try { JSONObject(texto) } catch (e: Exception) { return }
        val id = o.optString("id").take(80)
        if (id.isEmpty()) return
        fun err(m: String) = responder(JSONObject().put("id", id).put("error", m).toString())
        val host = hostPagina.lowercase()
        val tok = o.optString("t")
        val script = ReglasUsuario.jsPara(host).firstOrNull { token(it.js) == tok }
            ?: return err("este script no tiene permiso de red: instálalo con @grant GM_xmlhttpRequest y @connect, y abre la página otra vez")
        val cab = Userscripts.cabecera(script.js)
        if (!Userscripts.pideRed(cab)) return err("el script no declara @grant GM_xmlhttpRequest")
        val dominios = Userscripts.dominiosRed(cab).map { if (it == "self") host else it }
        if (dominios.isEmpty()) return err("el script no declara @connect con dominios válidos")
        val metodo = o.optString("m", "GET").uppercase()
        if (metodo != "GET" && metodo != "POST" && metodo != "HEAD") return err("método no permitido (solo GET, POST y HEAD)")
        val url = o.optString("u")
        val destinoHost = try {
            if (!(url.startsWith("https://") || url.startsWith("http://"))) return err("solo direcciones http o https")
            URL(url).host.lowercase()
        } catch (e: Exception) { return err("dirección no válida") }
        if (dominios.none { coincide(destinoHost, it) }) return err("«$destinoHost» no está en los @connect del script")
        val cuerpo = if (o.isNull("d")) null else o.optString("d")
        if (cuerpo != null && cuerpo.length > MAX_PETICION) return err("el cuerpo de la petición pasa de 200 KB")
        val cabeceras = LinkedHashMap<String, String>()
        o.optJSONObject("h")?.let { hj ->
            val it = hj.keys()
            while (it.hasNext() && cabeceras.size < MAX_CABECERAS) {
                val k = it.next()
                val v = hj.optString(k)
                if (!Regex("^[A-Za-z0-9-]{1,60}$").matches(k) || k.lowercase() in SIN_PERMITIR) continue
                if (v.length > 2000 || v.contains('\r') || v.contains('\n')) continue
                cabeceras[k] = v
            }
        }
        val espera = o.optLong("to", 0).let { if (it <= 0) 20000L else it.coerceIn(1000L, 30000L) }
        if (enCurso.incrementAndGet() > 4) {
            enCurso.decrementAndGet()
            return err("demasiadas peticiones a la vez")
        }
        pool.execute {
            try {
                responder(hacer(id, url, metodo, cabeceras, cuerpo, espera.toInt(), host, dominios, ua))
            } catch (e: Exception) {
                responder(JSONObject().put("id", id).put("error", "falló la petición").toString())
            } finally {
                enCurso.decrementAndGet()
            }
        }
    }

    private fun error(id: String, m: String) = JSONObject().put("id", id).put("error", m).toString()

    private fun hacer(
        id: String, url: String, metodoIni: String, cab: Map<String, String>, cuerpoIni: String?, espera: Int,
        hostPagina: String, dominios: List<String>, ua: String?
    ): String {
        var destino = url
        var metodo = metodoIni
        var cuerpo = cuerpoIni
        try {
            for (salto in 0..5) {
                val h = URL(destino).host.lowercase()
                if (dominios.none { coincide(h, it) }) return error(id, "redirección a «$h», que no está en @connect")
                if (!RedSegura.permitido(RedSegura.hostDe(destino), hostPagina)) return error(id, "es una dirección de red local y la página no lo es")
                val c = ClienteSeguro.abrir(destino, hostPagina)
                try {
                    c.connectTimeout = 10000
                    c.readTimeout = espera
                    c.instanceFollowRedirects = false
                    c.requestMethod = metodo
                    c.setRequestProperty("User-Agent", ua ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                    c.setRequestProperty("Accept", "*/*")
                    for ((k, v) in cab) c.setRequestProperty(k, v)
                    if (cuerpo != null && metodo == "POST") {
                        val bytes = cuerpo.toByteArray(Charsets.UTF_8)
                        c.doOutput = true
                        c.setFixedLengthStreamingMode(bytes.size)
                        c.outputStream.use { it.write(bytes) }
                    }
                    val cod = c.responseCode
                    if (cod == 301 || cod == 302 || cod == 303 || cod == 307 || cod == 308) {
                        val sig = c.getHeaderField("Location") ?: return error(id, "redirección sin destino")
                        destino = URL(URL(destino), sig).toString()
                        if (cod != 307 && cod != 308) {
                            if (metodo == "POST") metodo = "GET"
                            cuerpo = null
                        }
                        continue
                    }
                    val sal = java.io.ByteArrayOutputStream()
                    if (metodo != "HEAD") {
                        val ins = (if (cod >= 400) c.errorStream else c.inputStream)
                        ins?.use { s ->
                            val buf = ByteArray(16384)
                            while (true) {
                                val n = s.read(buf)
                                if (n < 0) break
                                sal.write(buf, 0, n)
                                if (sal.size() > MAX_RESPUESTA) return error(id, "la respuesta pasa de 2 MB")
                            }
                        }
                    }
                    val cs = charsetDe(c.contentType)
                    val cabs = StringBuilder()
                    for ((k, vs) in c.headerFields) {
                        if (k == null) continue
                        for (v in vs) cabs.append(k).append(": ").append(v).append("\r\n")
                    }
                    return JSONObject().put("id", id).put("status", cod).put("statusText", c.responseMessage ?: "")
                        .put("headers", cabs.toString()).put("url", destino).put("text", String(sal.toByteArray(), cs)).toString()
                } finally {
                    c.disconnect()
                }
            }
            return error(id, "demasiadas redirecciones")
        } catch (e: SocketTimeoutException) {
            return error(id, "timeout")
        } catch (e: Exception) {
            return error(id, e.message?.take(120) ?: "falló la petición")
        }
    }

    private fun charsetDe(tipo: String?): Charset {
        val m = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(tipo ?: "") ?: return Charsets.UTF_8
        return try { Charset.forName(m.groupValues[1]) } catch (e: Exception) { Charsets.UTF_8 }
    }
}
