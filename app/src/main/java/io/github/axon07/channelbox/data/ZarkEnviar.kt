package io.github.axon07.channelbox.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.coroutines.resume

/**
 * ZarkTV: "Enviar para o ZarkTV da TV". O app da TV (Fire Stick, TV Box, Android TV) fica ouvindo na rede
 * de casa enquanto está aberto e se anuncia como "_zarktv._tcp" (o mesmo jeito que impressoras e Chromecast
 * aparecem). O celular acha, manda o canal ou o filme (com o ponto em que estava) e a TV começa a tocar.
 *
 * Segurança: só aceita aparelhos da rede de casa (endereços locais), pedidos pequenos e só endereços de vídeo
 * http/https; a TV mostra de onde veio. Nada sai da rede de casa.
 */
object ZarkEnviar {
    private const val TIPO = "_zarktv._tcp."

    /** O que o celular manda. [posicao] em ms (filmes/episódios). [aoVivo] = canal. */
    data class Pedido(val url: String, val titulo: String, val aoVivo: Boolean, val posicao: Long, val capa: String?, val de: String)

    // ------------------------------------------------------------------ TV (recebe)
    private var servidor: ServerSocket? = null
    private var registro: NsdManager.RegistrationListener? = null
    private val main = Handler(Looper.getMainLooper())

    fun ligarReceptor(ctx: Context, onPedido: (Pedido) -> Unit) {
        if (servidor != null) return
        val ss = runCatching { ServerSocket(0, 8, InetAddress.getByName("0.0.0.0")) }.getOrNull() ?: return
        servidor = ss
        thread(name = "zarktv-receptor", isDaemon = true) {
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { atender(s, onPedido) }; runCatching { s.close() } }
            }
        }
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "ZarkTV " + (android.os.Build.MODEL ?: "TV").take(30)
            serviceType = TIPO
            port = ss.localPort
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        registro = l
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    fun desligarReceptor(ctx: Context) {
        registro?.let { l -> runCatching { (ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager)?.unregisterService(l) } }
        registro = null
        runCatching { servidor?.close() }
        servidor = null
    }

    private fun atender(s: Socket, onPedido: (Pedido) -> Unit) {
        s.soTimeout = 10_000
        val de = s.inetAddress
        if (!(de.isSiteLocalAddress || de.isLinkLocalAddress || de.isLoopbackAddress)) return
        val input = BufferedInputStream(s.getInputStream())
        fun linha(): String? {
            val b = java.io.ByteArrayOutputStream()
            while (true) {
                val c = input.read()
                if (c < 0) return if (b.size() == 0) null else b.toString("UTF-8")
                if (c == '\n'.code) return b.toString("UTF-8").trimEnd('\r')
                b.write(c)
                if (b.size() > 4_096) return null
            }
        }
        val req = linha() ?: return
        var tamanho = 0
        while (true) {
            val h = linha() ?: return
            if (h.isEmpty()) break
            if (h.startsWith("Content-Length:", ignoreCase = true)) tamanho = h.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val out = s.getOutputStream()
        fun responder(status: String, corpo: String) {
            val b = corpo.toByteArray()
            out.write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(b); out.flush()
        }
        if (!req.startsWith("POST /enviar ") || tamanho !in 1..16_384) { responder("404 Not Found", "{\"ok\":false}"); return }
        val corpo = ByteArray(tamanho)
        var lido = 0
        while (lido < tamanho) { val n = input.read(corpo, lido, tamanho - lido); if (n < 0) break; lido += n }
        val o = runCatching { Json.parseToJsonElement(String(corpo, 0, lido)) as JsonObject }.getOrNull()
        fun t(k: String) = (o?.get(k) as? JsonPrimitive)?.content
        val url = t("url")?.trim().orEmpty()
        if (!(url.startsWith("http://") || url.startsWith("https://")) || url.length > 2_000) { responder("400 Bad Request", "{\"ok\":false}"); return }
        val p = Pedido(
            url = url, titulo = t("titulo")?.take(120).orEmpty(), aoVivo = t("aoVivo") == "true",
            posicao = t("posicao")?.toLongOrNull()?.coerceAtLeast(0) ?: 0L, capa = t("capa")?.takeIf { it.startsWith("http") },
            de = t("aparelho")?.take(40) ?: "celular",
        )
        main.post { onPedido(p) }
        responder("200 OK", "{\"ok\":true,\"nome\":\"" + (android.os.Build.MODEL ?: "TV").replace("\"", "") + "\"}")
    }

    // ------------------------------------------------------------------ celular (manda)
    data class Tv(val nome: String, val host: String, val porta: Int)

    /** Procura por [ms] os aparelhos com o ZarkTV aberto na mesma rede. */
    suspend fun procurar(ctx: Context, ms: Long = 4_000): List<Tv> {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return emptyList()
        val achados = java.util.concurrent.CopyOnWriteArrayList<NsdServiceInfo>()
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceFound(i: NsdServiceInfo) { achados += i }
            override fun onServiceLost(i: NsdServiceInfo) {}
        }
        if (runCatching { nsd.discoverServices(TIPO, NsdManager.PROTOCOL_DNS_SD, l) }.isFailure) return emptyList()
        delay(ms)
        runCatching { nsd.stopServiceDiscovery(l) }
        // Resolve um por vez (o Android antigo não aceita vários ao mesmo tempo).
        val saida = ArrayList<Tv>()
        for (i in achados.distinctBy { it.serviceName }) {
            val r = withTimeoutOrNull(3_000) {
                suspendCancellableCoroutine<NsdServiceInfo?> { c ->
                    runCatching {
                        @Suppress("DEPRECATION")
                        nsd.resolveService(i, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(s: NsdServiceInfo, e: Int) { if (c.isActive) c.resume(null) }
                            override fun onServiceResolved(s: NsdServiceInfo) { if (c.isActive) c.resume(s) }
                        })
                    }.onFailure { if (c.isActive) c.resume(null) }
                }
            }
            @Suppress("DEPRECATION")
            val host = r?.host?.hostAddress ?: continue
            saida += Tv(r.serviceName.removePrefix("ZarkTV ").ifBlank { "TV" }, host, r.port)
        }
        return saida
    }

    suspend fun enviar(http: OkHttpClient, tv: Tv, url: String, titulo: String, aoVivo: Boolean, posicao: Long, capa: String?): Boolean =
        withContext(Dispatchers.IO) {
            val corpo = buildJsonObject {
                put("url", url); put("titulo", titulo); put("aoVivo", aoVivo.toString()); put("posicao", posicao.toString())
                capa?.let { put("capa", it) }
                put("aparelho", android.os.Build.MODEL ?: "celular")
            }.toString()
            runCatching {
                val host = if (tv.host.contains(':')) "[${tv.host}]" else tv.host
                http.newCall(
                    Request.Builder().url("http://$host:${tv.porta}/enviar").post(corpo.toRequestBody("application/json".toMediaType())).build()
                ).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }
}
