package io.github.axon07.channelbox.data

import java.text.Normalizer
import java.util.Calendar

/**
 * Jogos do dia a partir da LISTA do servidor: todas as listas têm o grupo "Jogos do dia", com um canal por
 * partida escrito "[11:00] MONZA X COMO". É isso que o servidor libera, então é isso que a aba Jogos mostra.
 * A fonte esportiva (ESPN/central) só completa o que a lista não tem: placar, minuto, escudos e campeonato.
 * Cada jogo já leva o canal dele (o nome exato do canal da lista), então o vídeo abre direto no canal certo.
 */
object JogosDaLista {
    /** Canais da conta atual (preenchido pelo app). */
    @Volatile var canais: () -> List<ChannelEntity> = { emptyList() }

    private val grupo = Regex("""jogos\s*(do|de)?\s*(dia|hoje)|agenda\s*(esportiva|de jogos)|eventos\s*(do dia|de hoje)""", RegexOption.IGNORE_CASE)
    private val formato = Regex("""^\s*[\[(]?\s*(\d{1,2})\s*[:h]\s*(\d{2})\s*[\])]?\s*[-–|•]?\s*(.+?)\s+(?:x|vs\.?|×|versus)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE)
    private val comuns = setOf("club", "clube", "futebol", "football", "esporte", "sport", "sporting", "united", "city", "real", "atletico", "athletic", "the", "fc", "sc", "ec")

    private fun limpa(t: String) = Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase().replace(Regex("[^a-z0-9 ]"), " ").trim()
    private fun palavras(nome: String): List<String> {
        val ws = limpa(nome).split(Regex("\\s+")).filter { it.isNotEmpty() }
        return ws.filter { it.length >= 4 && it !in comuns }.ifEmpty { ws.filter { it.length >= 3 } }
    }
    /** Mesmo time? Compara o começo das palavras (Hamburg = Hamburgo = Hamburger; Union Berlin = Union Berlim). */
    private fun mesmo(a: String, b: String): Boolean {
        val pa = palavras(a); val pb = palavras(b)
        return pa.any { x -> pb.any { y -> val n = minOf(5, x.length, y.length); n >= 3 && x.take(n) == y.take(n) } }
    }
    private fun semDetalhe(t: String) = t.replace(Regex("""\s*[\[(].*?[\])]\s*"""), " ").replace(Regex("""\s+-\s+.*$"""), "").trim()

    private data class Entrada(val canal: ChannelEntity, val inicio: Long, val hora: String, val casa: String, val fora: String)

    private fun entradas(): List<Entrada> {
        val hoje = Calendar.getInstance()
        return canais().filter { grupo.containsMatchIn(it.groupTitle) }.mapNotNull { ch ->
            val m = formato.find(io.github.axon07.channelbox.ui.Qualidades.base(ch.name).ifBlank { ch.name }) ?: formato.find(ch.name) ?: return@mapNotNull null
            val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
            if (h > 23 || mi > 59) return@mapNotNull null
            val c = (hoje.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, mi); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
            Entrada(ch, c.timeInMillis, "%02d:%02d".format(h, mi), semDetalhe(m.groupValues[3]), semDetalhe(m.groupValues[4]))
        }
    }

    /**
     * Junta a lista do servidor com a fonte. Sem grupo "Jogos do dia" na lista, devolve a fonte como está.
     * Com o grupo, a aba mostra só os jogos que o servidor liberou (um por partida, mesmo com FHD/HD/SD).
     */
    fun montar(fonte: List<ZarkJogos.Jogo>): List<ZarkJogos.Jogo> {
        val lista = runCatching { entradas() }.getOrDefault(emptyList())
        if (lista.isEmpty()) return fonte
        val agora = System.currentTimeMillis()
        val porPartida = lista.groupBy { limpa(it.casa) + "|" + limpa(it.fora) + "|" + it.hora }
        return porPartida.values.map { variacoes ->
            val e = variacoes.first()
            val nomes = variacoes.map { it.canal.name }
            val daFonte = fonte.firstOrNull { j -> mesmo(j.casa.nome, e.casa) && mesmo(j.fora.nome, e.fora) }
                ?: fonte.firstOrNull { j -> mesmo(j.casa.nome, e.fora) && mesmo(j.fora.nome, e.casa) }
            if (daFonte != null) daFonte.copy(canaisPainel = (nomes + daFonte.canaisPainel).distinct())
            else {
                val estado = when {
                    agora < e.inicio -> "pre"
                    agora < e.inicio + 135 * 60_000L -> "in"
                    else -> "post"
                }
                ZarkJogos.Jogo(
                    id = "lista:" + e.canal.id.hashCode().toUInt().toString(16),
                    liga = "Jogos do dia", ligaLogo = null, inicio = e.inicio, estado = estado,
                    detalhe = if (estado == "in") "Em andamento" else e.hora,
                    casa = ZarkJogos.Time(e.casa.lowercase().split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.titlecase() } }, null, null),
                    fora = ZarkJogos.Time(e.fora.lowercase().split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.titlecase() } }, null, null),
                    canais = emptyList(), canaisPainel = nomes,
                )
            }
        }.sortedBy { it.inicio }
    }
}
