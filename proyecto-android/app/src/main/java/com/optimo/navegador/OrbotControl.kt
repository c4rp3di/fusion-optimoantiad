package com.optimo.navegador

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Control básico de Orbot (1.90.1): estado (comprobando los puertos locales de Tor, que es lo único fiable), iniciar, detener y abrir.
 * Iniciar y detener usan los intents públicos de Orbot y son «mejor esfuerzo»: según la versión de Orbot y las restricciones de Android
 * pueden no hacer nada. Si al iniciar no aparece ningún puerto, se abre Orbot para que pulses Conectar.
 */
object OrbotControl {
    const val PAQUETE = "org.torproject.android"
    private const val ACCION_INICIAR = "org.torproject.android.intent.action.START"
    private const val ACCION_PARAR = "org.torproject.android.intent.action.STOP"
    private const val EXTRA_PAQUETE = "org.torproject.android.intent.extra.PACKAGE_NAME"

    /** Puertos habituales de Orbot: HTTP, SOCKS y SOCKS de Tor Browser. */
    private val PUERTOS = intArrayOf(8118, 9050, 9150)
    private val principal = Handler(Looper.getMainLooper())

    fun instalado(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PAQUETE, 0)
        true
    } catch (e: Exception) {
        false
    }

    private fun abierto(puerto: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", puerto), 300) }
        true
    } catch (e: Exception) {
        false
    }

    /** El puerto del proxy configurado si es del propio equipo (para probarlo además de los habituales). */
    private fun puertoLocal(dir: String): Int? {
        val a = Anonimato.parsearProxy(dir)?.address() as? InetSocketAddress ?: return null
        val h = a.hostString ?: return null
        return if (h == "127.0.0.1" || h == "localhost") a.port else null
    }

    /** Puertos de Tor que responden ahora. Bloquea unos ms: usar en un hilo de fondo. */
    fun puertosAbiertos(proxy: String): List<Int> {
        val l = LinkedHashSet<Int>()
        puertoLocal(proxy)?.let { l.add(it) }
        for (p in PUERTOS) l.add(p)
        return l.filter { abierto(it) }
    }

    /** Texto corto del estado para las pantallas. Hilo de fondo. */
    fun textoEstado(ctx: Context, proxy: String): String {
        if (!instalado(ctx)) return "no instalado"
        val p = puertosAbiertos(proxy)
        return if (p.isEmpty()) "parado" else "en marcha (" + p.joinToString(", ") + ")"
    }

    fun iniciar(ctx: Context): Boolean {
        if (!instalado(ctx)) return false
        return try {
            ctx.sendBroadcast(Intent(ACCION_INICIAR).setPackage(PAQUETE).putExtra(EXTRA_PAQUETE, ctx.packageName))
            true
        } catch (e: Exception) {
            false
        }
    }

    fun detener(ctx: Context): Boolean {
        if (!instalado(ctx)) return false
        return try {
            ctx.sendBroadcast(Intent(ACCION_PARAR).setPackage(PAQUETE).putExtra(EXTRA_PAQUETE, ctx.packageName))
            true
        } catch (e: Exception) {
            false
        }
    }

    fun abrir(ctx: Context): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(PAQUETE) ?: return false
        return try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Espera (hasta unos 40 s) a que Tor abra sus puertos y avisa en el hilo principal. Si a los 8 s no hay nada, abre Orbot
     * (el inicio directo no siempre funciona) y sigue esperando.
     */
    fun esperarConexion(ctx: Context, proxy: String, alTerminar: (Boolean) -> Unit) {
        Thread {
            var abiertaOrbot = false
            var ok = false
            for (n in 0 until 40) {
                if (puertosAbiertos(proxy).isNotEmpty()) { ok = true; break }
                if (n == 8 && !abiertaOrbot) {
                    abiertaOrbot = true
                    principal.post { abrir(ctx) }
                }
                try { Thread.sleep(1000) } catch (e: InterruptedException) { break }
            }
            principal.post { alTerminar(ok) }
        }.also { it.isDaemon = true }.start()
    }
}
