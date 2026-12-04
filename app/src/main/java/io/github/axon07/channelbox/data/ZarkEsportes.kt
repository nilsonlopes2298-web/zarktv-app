package io.github.axon07.channelbox.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * ZarkTV — camada de dados esportivos compartilhada (Zark Sports Engine).
 *
 * Ligada (chave): todos os apps (ZarkTV, ZarkTV TV, ZarkTV Mobile, ZarkPlay) leem os jogos do motor central
 * no painel — uma lista pronta para todo mundo — em vez de cada aparelho consultar a ESPN 15 vezes.
 *  - Pedido condicional (ETag): se nada mudou, o painel responde "304" e nada é baixado.
 *  - Cache na memória (todas as telas dividem a mesma lista; no máximo 1 pedido a cada 15 s) e no disco
 *    (abre na hora com o último dado e atualiza por trás).
 *  - Painel fora do ar: mostra a última lista guardada, com a hora; NUNCA volta a consultar a ESPN direto.
 *
 * Chave: campo "esportes" no config.json do Web Play (URL da API) ou, no APK de homologação, o endereço
 * de teste embutido. Sem chave = comportamento antigo (ZarkJogos consulta a ESPN), sem mudança nenhuma.
 */
object ZarkEsportes {
    private const val PREFS = "zarktv"
    @Volatile private var app: Context? = null

    fun iniciar(ctx: Context) { app = ctx.applicationContext }

    /** Só para testes: endereço fixo e relógio controlado. */
    @Volatile internal var urlForcada: String? = null
    @Volatile internal var relogio: () -> Long = { System.currentTimeMillis() }

    /** Endereço da API do motor, ou null = motor desligado para este aparelho. */
    fun url(): String? {
        urlForcada?.let { return it.trimEnd('/') }
        val c = app ?: return null
        // Homologação: endereço de teste embutido (o APK de homologação não depende do config.json).
        io.github.axon07.channelbox.BuildConfig.ESPORTES_URL.takeIf { it.startsWith("http") }?.let { return it.trimEnd('/') }
        val txt = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("config_json", null) ?: return null
        return runCatching {
            ((Json.parseToJsonElement(txt) as? JsonObject)?.get("esportes") as? JsonPrimitive)?.content?.takeIf { it.startsWith("http") }?.trimEnd('/')
        }.getOrNull()
    }

    fun ativo(): Boolean = url() != null

    /** Resultado de uma leitura: a lista e de onde ela veio. */
    data class Lista(
        val jogos: List<ZarkJogos.Jogo>,
        /** "ok" | "falhando" | "sem-dados" (situação da fonte no painel) | "offline" (painel não respondeu). */
        val fonte: String,
        /** Quando esta lista foi recebida do painel (ms); para mostrar "atualizado às HH:mm" quando offline. */
        val recebidaEm: Long,
    )

    private val trava = Mutex()
    private data class Guardado(val etag: String?, val corpo: String, val recebidaEm: Long, val consultadoEm: Long)
    private val memoria = HashMap<String, Guardado>()
    internal fun limparParaTeste() { memoria.clear() }

    private fun arquivo(chave: String): File? = app?.let { File(it.cacheDir, "esportes-" + chave.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json") }

    private fun lerDisco(chave: String): Guardado? = runCatching {
        val f = arquivo(chave) ?: return null
        if (!f.exists()) return null
        val o = Json.parseToJsonElement(f.readText()) as JsonObject
        Guardado(o.s("etag"), o.s("corpo") ?: return null, o.s("recebidaEm")?.toLongOrNull() ?: 0L, 0L)
    }.getOrNull()

    private fun gravarDisco(chave: String, g: Guardado) = runCatching {
        val f = arquivo(chave) ?: return@runCatching
        val o = JsonObject(mapOf("etag" to (g.etag?.let { JsonPrimitive(it) } ?: JsonNull), "corpo" to JsonPrimitive(g.corpo), "recebidaEm" to JsonPrimitive(g.recebidaEm.toString())))
        val tmp = File(f.path + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(f)
    }

    /**
     * Pega um caminho da API com cache. `validadeMs` = quanto tempo a cópia da memória vale sem nem perguntar ao painel.
     * Devolve o corpo (JSON) e se veio do painel agora ou de uma cópia guardada.
     */
    private suspend fun pegar(http: OkHttpClient, caminho: String, validadeMs: Long): Pair<Guardado?, Boolean> = withContext(Dispatchers.IO) {
        val base = url() ?: return@withContext null to false
        trava.withLock {
            val agora = relogio()
            val mem = memoria[caminho] ?: lerDisco(caminho)?.also { memoria[caminho] = it }
            if (mem != null && agora - mem.consultadoEm < validadeMs) return@withContext mem to true
            val req = Request.Builder().url(base + caminho).header("Accept-Encoding", "gzip").apply { mem?.etag?.let { header("If-None-Match", it) } }.build()
            val cliente = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
            val novo = runCatching {
                cliente.newCall(req).execute().use { r ->
                    when {
                        r.code == 304 && mem != null -> mem.copy(recebidaEm = agora, consultadoEm = agora)
                        r.isSuccessful -> Guardado(r.header("ETag"), r.body?.string() ?: return@use null, agora, agora).also { gravarDisco(caminho, it) }
                        else -> null
                    }
                }
            }.getOrNull()
            if (novo != null) { memoria[caminho] = novo; return@withContext novo to false }
            // Painel não respondeu: fica com a cópia guardada (sem perguntar de novo por 30 s) e NÃO vai à ESPN.
            if (mem != null) memoria[caminho] = mem.copy(consultadoEm = agora - validadeMs + 30_000)
            mem to true
        }
    }

    /** Jogos de um dia (AAAA-MM-DD no fuso do aparelho; null = hoje). */
    suspend fun jogos(http: OkHttpClient, data: String? = null): Lista {
        val tz = java.util.TimeZone.getDefault().id.takeIf { it.contains('/') } ?: "America/Fortaleza"
        val caminho = "/matches?tz=" + java.net.URLEncoder.encode(tz, "UTF-8") + (data?.let { "&date=$it" } ?: "")
        val (g, guardado) = pegar(http, caminho, 15_000)
        if (g == null) return Lista(emptyList(), "offline", 0L)
        val o = runCatching { Json.parseToJsonElement(g.corpo) as JsonObject }.getOrNull() ?: return Lista(emptyList(), "offline", g.recebidaEm)
        val lista = (o["jogos"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::jogo) }
        val fonte = if (guardado && relogio() - g.recebidaEm > 60_000) "offline" else o.s("fonte") ?: "ok"
        return Lista(lista, fonte, g.recebidaEm)
    }

    /** Calendário: (data, quantidade de jogos, ao vivo) de ontem até daqui a 7 dias. */
    suspend fun calendario(http: OkHttpClient): List<Triple<String, Int, Int>> {
        val tz = java.util.TimeZone.getDefault().id.takeIf { it.contains('/') } ?: "America/Fortaleza"
        val (g, _) = pegar(http, "/calendar?tz=" + java.net.URLEncoder.encode(tz, "UTF-8"), 5 * 60_000)
        val o = g?.let { runCatching { Json.parseToJsonElement(it.corpo) as JsonObject }.getOrNull() } ?: return emptyList()
        return (o["dias"] as? JsonArray).orEmpty().mapNotNull { e ->
            val d = e as? JsonObject ?: return@mapNotNull null
            Triple(d.s("data") ?: return@mapNotNull null, d.s("jogos")?.toIntOrNull() ?: 0, d.s("aoVivo")?.toIntOrNull() ?: 0)
        }
    }

    /** Detalhes da partida (lances, escalações, estatísticas, classificação) vindos do motor. */
    suspend fun detalhes(http: OkHttpClient, id: String, aoVivo: Boolean): Pair<ZarkJogos.Jogo?, ZarkJogoDetalhes.Detalhes?> {
        if (!Regex("^[A-Za-z0-9_-]{1,40}$").matches(id)) return null to null
        val (g, _) = pegar(http, "/matches/$id", if (aoVivo) 30_000 else 5 * 60_000)
        val o = g?.let { runCatching { Json.parseToJsonElement(it.corpo) as JsonObject }.getOrNull() } ?: return null to null
        val jogo = (o["jogo"] as? JsonObject)?.let(::jogo)
        val d = o["detalhes"] as? JsonObject ?: return jogo to null
        val tipos = mapOf("gol" to "Gol", "vermelho" to "Cartão vermelho", "amarelo" to "Cartão amarelo", "substituicao" to "Substituição")
        val lances = (d["lances"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject) }.mapNotNull { l ->
            ZarkJogoDetalhes.Lance(l.s("minuto").orEmpty(), tipos[l.s("tipo")] ?: return@mapNotNull null, l.s("jogador").orEmpty(), l.s("casa") == "true")
        }
        fun escal(e: JsonElement?): ZarkJogoDetalhes.Escalacao? = (e as? JsonObject)?.let { x ->
            ZarkJogoDetalhes.Escalacao(x.s("esquema").orEmpty(), (x["jogadores"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { p ->
                ZarkJogoDetalhes.Jogador(p.s("numero").orEmpty(), p.s("nome").orEmpty(), p.s("titular") == "true", p.s("posicao").orEmpty())
            })
        }
        val esc = d["escalacoes"] as? JsonObject
        val estat = (d["estatisticas"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
            val nome = NOMES_ESTAT[e.s("nome")] ?: return@mapNotNull null
            ZarkJogoDetalhes.Estat(nome, e.s("casa") ?: "-", e.s("fora") ?: "-")
        }
        val tabela = (d["classificacao"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { t ->
            ZarkJogoDetalhes.Linha(t.s("pos")?.toIntOrNull() ?: 0, t.s("time") ?: "?", null, t.s("j") ?: "-", t.s("v") ?: "-", t.s("e") ?: "-", t.s("d") ?: "-", t.s("sg") ?: "-", t.s("pts") ?: "-")
        }
        return jogo to ZarkJogoDetalhes.Detalhes(lances, escal(esc?.get("casa")), escal(esc?.get("fora")), estat, tabela)
    }

    private val NOMES_ESTAT = mapOf(
        "possessionPct" to "Posse de bola (%)", "totalShots" to "Finalizações", "shotsOnTarget" to "Chutes no gol",
        "wonCorners" to "Escanteios", "foulsCommitted" to "Faltas", "yellowCards" to "Cartões amarelos",
        "redCards" to "Cartões vermelhos", "offsides" to "Impedimentos", "saves" to "Defesas", "accuratePasses" to "Passes certos",
        "totalPasses" to "Passes", "effectiveTackles" to "Desarmes",
    )

    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    /** Converte um jogo do motor para o formato que as telas já usam (ZarkJogos.Jogo). */
    private fun jogo(o: JsonObject): ZarkJogos.Jogo? {
        val liga = o["liga"] as? JsonObject
        val st = o["status"] as? JsonObject
        fun time(e: JsonElement?): ZarkJogos.Time? = (e as? JsonObject)?.let { t -> ZarkJogos.Time(t.s("nome") ?: "?", t.s("logo"), t.s("placar"), t.s("penaltis")) }
        val inicio = o.s("inicioUtc")?.let { parseUtc(it) } ?: return null
        val estado = st?.s("estado") ?: "pre"
        return ZarkJogos.Jogo(
            id = o.s("id") ?: return null,
            ligaSlug = liga?.s("id").orEmpty(),
            liga = liga?.s("nome").orEmpty(), ligaLogo = liga?.s("logo"), inicio = inicio,
            estado = estado,
            detalhe = st?.s("texto").orEmpty(),
            casa = time(o["casa"]) ?: return null, fora = time(o["fora"]) ?: return null,
            canais = (o["transmissoes"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
            codigo = st?.s("codigo").orEmpty(),
            relogio = st?.s("relogio").orEmpty(),
            canaisPainel = (o["canaisPainel"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
            desatualizado = o.s("desatualizado") == "true",
            relevancia = o.s("relevancia")?.toIntOrNull() ?: 0,
        )
    }

    /** "2026-12-04T22:00:00.000Z" → ms (sem java.time: funciona no Android 5). */
    internal fun parseUtc(s: String): Long? = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(s.take(19))!!.time
    }.getOrNull()
}
