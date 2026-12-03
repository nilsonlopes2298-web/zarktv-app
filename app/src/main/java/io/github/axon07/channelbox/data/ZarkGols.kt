package io.github.axon07.channelbox.data

import android.content.Context

/**
 * ZarkTV: alerta de gol do time do coração (ideia do IPVIO Stream). Compara o placar dos jogos de hoje
 * (mesma fonte da aba Jogos, ESPN) a cada consulta e avisa quando um time escolhido começa a jogar ou faz gol.
 * Só consulta se o cliente escolheu algum time. A primeira leitura só guarda o placar (não avisa nada).
 */
object ZarkGols {
    private const val PREFS = "zarktv"

    /** Times escolhidos (nomes como aparecem na aba Jogos). */
    fun times(c: Context): Set<String> = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("times_coracao", emptySet()).orEmpty()
    fun alternar(c: Context, time: String): Boolean {
        val s = times(c).toMutableSet()
        val on = if (time in s) { s.remove(time); false } else { s.add(time); true }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("times_coracao", s).apply()
        return on
    }

    data class Alerta(val jogoId: String, val titulo: String, val texto: String)

    /** jogo → "estado|golsCasa|golsFora" da última consulta. */
    private val ultimo = HashMap<String, String>()

    private fun chave(n: String) = java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").lowercase().replace(Regex("[^a-z0-9]"), "")

    /** Novos alertas desde a última consulta. */
    fun comparar(jogos: List<ZarkJogos.Jogo>, favoritos: Set<String>): List<Alerta> {
        if (favoritos.isEmpty()) return emptyList()
        val fav = favoritos.map(::chave).toSet()
        val saida = ArrayList<Alerta>()
        for (j in jogos) {
            val casaFav = chave(j.casa.nome) in fav
            val foraFav = chave(j.fora.nome) in fav
            if (!casaFav && !foraFav) continue
            val gc = j.casa.placar?.toIntOrNull() ?: 0
            val gf = j.fora.placar?.toIntOrNull() ?: 0
            val agora = "${j.estado}|$gc|$gf"
            val antes = ultimo.put(j.id, agora) ?: continue // primeira vez: só guarda
            if (antes == agora) continue
            val (eAntes, cAntes, fAntes) = antes.split('|').let { Triple(it[0], it.getOrNull(1)?.toIntOrNull() ?: 0, it.getOrNull(2)?.toIntOrNull() ?: 0) }
            val placar = "${j.casa.nome} $gc × $gf ${j.fora.nome}"
            when {
                gc > cAntes -> saida += Alerta(j.id, "⚽ GOL do ${j.casa.nome}!", placar)
                gf > fAntes -> saida += Alerta(j.id, "⚽ GOL do ${j.fora.nome}!", placar)
                eAntes == "pre" && j.estado == "in" -> saida += Alerta(j.id, "Começou o jogo!", "${j.casa.nome} × ${j.fora.nome}")
                eAntes == "in" && j.estado == "post" -> saida += Alerta(j.id, "Fim de jogo", placar)
            }
        }
        return saida
    }

    /** Tem jogo de um time escolhido acontecendo ou começando em até 15 min? (então consulta mais vezes) */
    fun temJogoPerto(jogos: List<ZarkJogos.Jogo>, favoritos: Set<String>): Boolean {
        val fav = favoritos.map(::chave).toSet()
        val t = System.currentTimeMillis()
        return jogos.any { j ->
            (chave(j.casa.nome) in fav || chave(j.fora.nome) in fav) &&
                (j.estado == "in" || (j.estado == "pre" && j.inicio - t < 15 * 60_000L))
        }
    }
}
