package io.github.axon07.channelbox.ui

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf

/**
 * ZarkTV: memória dos canais (leve, só no aparelho). Canal que já tocou bem sobe para o começo
 * da lista do jogo; canal que deu erro nas últimas 6 horas vai para o fim. Assim, da próxima vez
 * o jogo já abre direto num canal que funciona.
 */
object MemoriaCanais {
    private fun p(c: Context) = c.getSharedPreferences("zarktv_canais", Context.MODE_PRIVATE)
    fun funcionou(c: Context, id: String) = p(c).edit().putLong("ok_$id", System.currentTimeMillis()).remove("erro_$id").apply()
    fun deuErro(c: Context, id: String) = p(c).edit().putLong("erro_$id", System.currentTimeMillis()).apply()
    /** Ordena: os que funcionaram (mais recente primeiro), depois o resto, e os com erro recente no fim. */
    fun <T> ordenar(c: Context, lista: List<T>, id: (T) -> String): List<T> {
        val pr = p(c); val agora = System.currentTimeMillis()
        fun erroRecente(x: T) = agora - pr.getLong("erro_${id(x)}", 0L) < 6 * 3600_000L
        val bons = lista.filter { pr.getLong("ok_${id(it)}", 0L) > 0 && !erroRecente(it) }.sortedByDescending { pr.getLong("ok_${id(it)}", 0L) }
        val ruins = lista.filter(::erroRecente)
        return bons + lista.filter { it !in bons && it !in ruins } + ruins
    }
}

/** Opções de canal do jogo aberto (mostradas como botões embaixo do vídeo). */
object JogoOpcoes {
    val nomes = mutableStateOf<List<String>>(emptyList())
    val atual = mutableIntStateOf(0)
    var escolher: (Int) -> Unit = {}
}

/**
 * Outras qualidades do mesmo canal (ex.: "BandSports FHD" ↔ "BandSports HD" ↔ "BandSports SD"):
 * compara o nome sem as marcas de qualidade. Rótulo curto para o botão (FHD, HD, SD, 4K…).
 */
object Qualidades {
    private val marcas = Regex("""(?i)\b(fhd|full ?hd|uhd|4k|hd|sd|hevc|h\.?265|h\.?264|60fps|fps|alt\d*|backup|bkp|\d{3,4}p)\b|[\[\]\(\)|¹²³⁴•*★_-]""")
    /** Listas IPTV escrevem a qualidade com letrinhas especiais (ᶠᴴᴰ, ᴴᴰ, ˢᴰ, ⁴ᴷ, ᵁᴴᴰ…): vira texto normal. */
    private val especiais = mapOf('ᶠ' to 'F', 'ᴴ' to 'H', 'ᴰ' to 'D', 'ˢ' to 'S', 'ᵁ' to 'U', '⁴' to '4', 'ᴷ' to 'K', 'ᴬ' to 'A', 'ᴸ' to 'L', 'ᵀ' to 'T')
    private fun normal(nome: String) = buildString { nome.forEach { append(especiais[it] ?: it) } }.replace(Regex("(?<=[A-Za-z0-9])(FHD|UHD|HD|SD|4K)\\b"), " $1")
    fun base(nome: String) = normal(nome).replace(marcas, " ").replace(Regex("\\s+"), " ").trim().lowercase()
    fun rotulo(nome: String): String {
        val m = Regex("""(?i)\b(fhd|full ?hd|uhd|4k|hd|sd|hevc|h\.?265|\d{3,4}p)\b""").findAll(normal(nome)).map { it.value.uppercase().replace("FULL HD", "FHD").replace("FULLHD", "FHD") }.toList()
        return m.joinToString(" ").ifBlank { "Normal" }
    }
    fun <T> variantes(atual: T, todos: List<T>, nome: (T) -> String, id: (T) -> String): List<T> {
        val b = base(nome(atual))
        if (b.length < 2) return emptyList()
        return todos.filter { base(nome(it)) == b }.distinctBy(id).takeIf { it.size > 1 }.orEmpty()
    }
}

/** ZarkTV: canais CONFIRMADOS para um jogo (mesma regra no player e no selo "Transmissão confirmada" da lista). */
object CanalDoJogo {
        fun confirmados(zarkCtxJogo: Context, j: io.github.axon07.channelbox.data.ZarkJogos.Jogo, allChannels: List<io.github.axon07.channelbox.data.ChannelEntity>, servidor: String): List<io.github.axon07.channelbox.data.ChannelEntity> {
            // ZarkTV (Sports Engine): só entra canal com EVIDÊNCIA de que passa ESTE jogo. Nada de "qualquer canal de
            // esportes" nem "canal com o nome do time": um canal no ar não quer dizer que está passando a partida.
            // 1) Definido no painel para o jogo ("SPORTV 2", ou "Five: PREMIERE 2" = só para quem está no Five).
            // 2) Automático: a fonte informa a emissora e ela corresponde a UM canal da lista (com suas qualidades).
            //    Nome genérico que cobre vários canais diferentes (ex.: "Premiere" → Premiere 1…8) não basta.
            // 3) Nada confirmado → lista vazia → a tela mostra "Transmissão ainda não disponível."
            val filme = Regex("""cinemax|hbo|telecine|megapix|warner|tnt series|space|universal|sony|axn|amc|tcm|cine|filmes|series|séries|novela""", RegexOption.IGNORE_CASE)
            fun ehFilme(ch: io.github.axon07.channelbox.data.ChannelEntity) = filme.containsMatchIn(ch.name) || filme.containsMatchIn(ch.groupTitle)
            fun palavra(t: String) = Regex("""(^|[^a-z0-9])""" + Regex.escape(t.lowercase().trim()) + """($|[^a-z0-9])""")
            val servidores = io.github.axon07.channelbox.data.ZarkConfig.cached(zarkCtxJogo).map { it.name.lowercase() }.toSet()
            val servidorAtual = servidor.lowercase()
            val manuais = (j.canaisPainel + ZarkPainelExtras.canaisDoJogo(j.id)).mapNotNull { e ->
                val prefixo = e.substringBefore(':', "").trim().lowercase()
                if (prefixo.isNotEmpty() && prefixo in servidores) e.substringAfter(':').trim().takeIf { prefixo == servidorAtual }
                else e.trim()
            }.filter { it.isNotEmpty() }.distinct()
            val doPainel = manuais.flatMap { nome ->
                val n = nome.lowercase().trim()
                allChannels.filter { ch -> ch.name.lowercase().trim() == n }.ifEmpty { allChannels.filter { ch -> !ehFilme(ch) && palavra(n).containsMatchIn(ch.name.lowercase()) } }
            }.distinctBy { it.id }
            val genericos = setOf("max", "star", "star+", "paramount", "paramount+", "prime", "prime video", "globoplay", "youtube", "app", "disney+", "espn app")
            val transmissao = j.canais.map { it.trim() }.filter { it.length >= 3 && it.lowercase() !in genericos }
            val automaticos = transmissao.flatMap { t ->
                val achados = allChannels.filter { ch -> !ehFilme(ch) && palavra(t).containsMatchIn(ch.name.lowercase()) }
                // Confirmado só se todos os achados são o MESMO canal (variações de qualidade FHD/HD/SD/H265).
                if (achados.map { Qualidades.base(it.name) }.distinct().size == 1) achados else emptyList()
            }.distinctBy { it.id }
            // Memória: dentro das opções confirmadas, o que já funcionou neste aparelho vem antes.
            val confirmados = doPainel + MemoriaCanais.ordenar(zarkCtxJogo, automaticos.filter { ch -> doPainel.none { it.id == ch.id } }) { it.id }
            if (confirmados.isNotEmpty()) return confirmados
            // Nada confirmado (ex.: central de jogos fora do ar e a fonte só diz "ESPN"): igual ao app oficial,
            // oferece os canais da emissora (ESPN, ESPN 2…), os com o nome do time e os de esporte, nessa ordem,
            // com os que já funcionaram neste aparelho na frente. O cliente troca pelos botões embaixo do vídeo.
            fun limpa(t: String) = t.lowercase().replace(Regex("[^a-z0-9]"), "")
            val porTransmissao = allChannels.filter { ch -> !ehFilme(ch) && transmissao.any { palavra(it).containsMatchIn(ch.name.lowercase()) } }
            val times = listOf(j.casa.nome, j.fora.nome).map(::limpa).filter { it.length >= 4 }
            val porTime = allChannels.filter { ch -> !ehFilme(ch) && times.any { limpa(ch.name).contains(it) } }
            val esporte = Regex("""premiere|espn|sportv|tnt ?sports|band ?sports|combate|caz[eé] ?tv|disney ?\+|goat|nosso futebol|onefootball|dazn|eleven|\bsports?\b|futebol|ppv|pay-per-view|jogos""", RegexOption.IGNORE_CASE)
            val esportes = allChannels.filter { !ehFilme(it) && (esporte.containsMatchIn(it.name) || esporte.containsMatchIn(it.groupTitle)) }
            return MemoriaCanais.ordenar(zarkCtxJogo, (porTransmissao + porTime + esportes).distinctBy { it.id }.take(60)) { it.id }
        }
}
