package io.github.axon07.channelbox.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * ZarkTV: "Pular abertura", "Pular resumo" e "Próximo episódio" nos créditos.
 *
 * Os tempos vêm do TheIntroDB (api.theintrodb.org), base grátis e comunitária, sem chave — a mesma que o
 * IPVIO Stream (github.com/Emrodev/IPVIO-Stream, GPLv3) usa. A checagem dos tempos ([limpar]) segue a do
 * IPVIO: os dados são enviados por usuários e às vezes vêm errados, então só vale o que fizer sentido.
 *
 * Se a série não tiver código TMDB no servidor, ou o TheIntroDB não conhecer o episódio, não aparece
 * botão nenhum e o app funciona exatamente como antes.
 */
object ZarkPular {
    enum class Tipo { ABERTURA, RESUMO, CREDITOS }

    /** Trecho do episódio, em milissegundos. */
    data class Trecho(val tipo: Tipo, val inicio: Long, val fim: Long)

    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<Trecho>>()

    /** Trechos do episódio [temporada]/[episodio] da série [tmdb]. Lista vazia se não houver dados. */
    suspend fun trechos(http: OkHttpClient, tmdb: Int, temporada: Int, episodio: Int, duracaoMs: Long): List<Trecho> {
        if (tmdb <= 0 || temporada <= 0 || episodio <= 0) return emptyList()
        val chave = "$tmdb|$temporada|$episodio"
        cache[chave]?.let { return it }
        val url = "https://api.theintrodb.org/v3/media?tmdb_id=$tmdb&season=$temporada&episode=$episodio" +
            (if (duracaoMs > 0) "&duration_ms=$duracaoMs" else "")
        val txt = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
            }.getOrNull()
        } ?: return emptyList() // sem internet / fora do ar: tenta de novo no próximo episódio
        val saida = ArrayList<Trecho>()
        runCatching {
            val raiz = Json.parseToJsonElement(txt) as? JsonObject ?: return@runCatching
            fun ler(campo: String, tipo: Tipo) {
                (raiz[campo] as? JsonArray).orEmpty().forEach { e ->
                    val o = e as? JsonObject ?: return@forEach
                    val ini = (o["start_ms"] as? JsonPrimitive)?.longOrNull
                    val fim = (o["end_ms"] as? JsonPrimitive)?.longOrNull
                    limpar(tipo, ini, fim, duracaoMs)?.let { (a, b) -> saida.add(Trecho(tipo, a, b)) }
                }
            }
            ler("intro", Tipo.ABERTURA)
            ler("recap", Tipo.RESUMO)
            ler("credits", Tipo.CREDITOS)
        }
        return saida.also { cache[chave] = it }
    }

    /** Só aceita tempos que façam sentido (abertura no começo, créditos no fim, tamanhos razoáveis). */
    fun limpar(tipo: Tipo, inicio: Long?, fim: Long?, duracao: Long): Pair<Long, Long>? {
        val d = if (duracao > 0) duracao else Long.MAX_VALUE / 4
        return when (tipo) {
            Tipo.ABERTURA, Tipo.RESUMO -> {
                val f = fim ?: return null
                val i = inicio ?: 0L
                val tam = f - i
                if (tam < 5_000 || tam > (if (tipo == Tipo.ABERTURA) 180_000 else 240_000)) return null
                if (f > d + 5_000) return null
                if (duracao > 0 && i > duracao * (if (tipo == Tipo.ABERTURA) 0.5 else 0.35)) return null
                i to minOf(f, d)
            }
            Tipo.CREDITOS -> {
                val i = inicio ?: return null
                val f = fim ?: d
                if (f - i < 5_000) return null
                if (duracao > 0 && (i < duracao * 0.75 || i >= duracao)) return null
                i to minOf(f, d)
            }
        }
    }

    /** O trecho em que [posicao] está agora (null = nenhum botão). */
    fun atual(trechos: List<Trecho>, posicao: Long): Trecho? =
        trechos.firstOrNull { posicao >= it.inicio && posicao < it.fim - 1_000 }
}
