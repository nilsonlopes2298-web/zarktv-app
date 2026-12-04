package io.github.axon07.channelbox.data

import android.content.Context

/**
 * ZarkTV Kids — camada central de classificação indicativa e perfil infantil.
 *
 * Regras:
 *  - Perfil normal: nada muda (o bloqueio de adulto por senha continua como antes).
 *  - Perfil infantil: só aparece/toca o que tem classificação CONHECIDA e dentro da faixa escolhida pelo responsável.
 *    Sem classificação = bloqueado (o nome da categoria NUNCA serve de prova de que é infantil).
 *  - A classificação vem da ficha do próprio servidor (get_vod_info / get_series_info: "age", "mpaa_rating"…),
 *    guardada em cache persistente e preenchida aos poucos (nunca milhares de fichas de uma vez).
 *  - Entrar no perfil infantil é livre; sair dele e mudar a faixa pede a senha dos pais (PIN do app).
 *  - Favoritos do perfil infantil são separados dos do perfil normal.
 */
object ZarkKids {
    private fun p(c: Context) = c.getSharedPreferences("zarktv_kids", Context.MODE_PRIVATE)
    private fun cl(c: Context) = c.getSharedPreferences("zarktv_classificacao", Context.MODE_PRIVATE)

    /** Sem classificação na ficha: lembrado por 7 dias para não consultar de novo toda hora. */
    const val SEM_CLASSIFICACAO = -1
    private const val VALIDADE_SEM = 7L * 86_400_000

    fun ativo(c: Context) = p(c).getBoolean("ativo", false)
    fun setAtivo(c: Context, on: Boolean) = p(c).edit().putBoolean("ativo", on).apply()

    /** Idade máxima permitida no perfil infantil: 0 (Livre), 10, 12 ou 14. Padrão: Livre. */
    fun faixa(c: Context) = p(c).getInt("faixa", 0)
    fun setFaixa(c: Context, idade: Int) = p(c).edit().putInt("faixa", idade.coerceIn(0, 14)).apply()
    val FAIXAS = listOf(0 to "Livre", 10 to "Até 10 anos", 12 to "Até 12 anos", 14 to "Até 14 anos")

    /** Idade da classificação de um título (id do filme ou da série), null = ainda não consultado. */
    fun idade(c: Context, id: String): Int? {
        val v = cl(c).getString(id, null) ?: return null
        val (idade, quando) = v.split('|').let { (it.getOrNull(0)?.toIntOrNull() ?: return null) to (it.getOrNull(1)?.toLongOrNull() ?: 0L) }
        if (idade == SEM_CLASSIFICACAO && System.currentTimeMillis() - quando > VALIDADE_SEM) return null
        return idade
    }

    fun guardar(c: Context, id: String, idade: Int?) =
        cl(c).edit().putString(id, "${idade ?: SEM_CLASSIFICACAO}|${System.currentTimeMillis()}").apply()

    /** O título pode aparecer/tocar no perfil atual? [adulto]: a regra de adulto que o app já usa. */
    fun permite(c: Context, item: VodEntity, showId: String? = null, adulto: Boolean = false): Boolean {
        if (!ativo(c)) return true
        if (adulto) return false
        val idade = idade(c, showId ?: item.id) ?: return false
        return idade != SEM_CLASSIFICACAO && idade <= faixa(c)
    }

    /**
     * Canais ao vivo no perfil infantil: TODOS bloqueados por padrão. Só passam os que os pais escolheram um a um
     * (com a senha). O id do canal já inclui o servidor e a conta (é o endereço do stream), então a lista de um
     * servidor não vale para outro.
     */
    fun canaisLiberados(c: Context): Set<String> = p(c).getStringSet("canais", emptySet()).orEmpty()
    fun alternarCanal(c: Context, id: String) {
        val s = canaisLiberados(c).toMutableSet(); if (!s.remove(id)) s.add(id)
        p(c).edit().putStringSet("canais", s).apply()
    }
    fun permiteCanal(c: Context, id: String) = !ativo(c) || id in canaisLiberados(c)

    /**
     * Progresso/histórico do perfil infantil, separado do perfil normal (o que a criança assiste não aparece no
     * "Continuar assistindo" dos pais, e vice-versa). Guardado no aparelho: id|posição|duração|quando|série.
     */
    fun progressos(c: Context): List<VodProgressEntity> = p(c).getStringSet("progresso", emptySet()).orEmpty().mapNotNull { l ->
        val x = l.split('\u0001'); if (x.size < 4) null
        else VodProgressEntity(x[0], x[1].toLongOrNull() ?: 0, x[2].toLongOrNull() ?: 0, x[3].toLongOrNull() ?: 0, x.getOrNull(4)?.ifBlank { null })
    }
    fun salvarProgresso(c: Context, v: VodProgressEntity?, apagarId: String? = null) {
        val atual = progressos(c).filter { it.id != (v?.id ?: apagarId) }.sortedByDescending { it.updated }.take(49)
        val novo = (listOfNotNull(v) + atual).map { "${it.id}\u0001${it.position}\u0001${it.duration}\u0001${it.updated}\u0001${it.showId.orEmpty()}" }.toSet()
        p(c).edit().putStringSet("progresso", novo).apply()
    }

    /** Chave dos favoritos do perfil atual (o infantil tem a sua). */
    fun chaveFavoritos(c: Context) = if (ativo(c)) "vod_fav_kids" else "vod_fav"

    /**
     * Converte o texto de classificação da ficha em idade. Só reconhece sistemas conhecidos; o resto vira null.
     * Brasil (L, 10, 12, 14, 16, 18), EUA cinema (G, PG, PG-13, R, NC-17) e TV (TV-Y … TV-MA). Para os americanos
     * usa a faixa brasileira igual ou MAIS RESTRITIVA (PG-13 → 14), nunca a mais branda.
     */
    fun idadeDoTexto(texto: String?): Int? {
        val t = texto?.trim()?.uppercase()?.removePrefix("RATED ")?.replace(" ", "") ?: return null
        if (t.isEmpty()) return null
        return when (t) {
            "L", "LIVRE", "AL", "ER", "0", "0+" -> 0
            "G", "TV-Y", "TV-G", "TVY", "TVG" -> 0
            "TV-Y7", "TVY7", "TV-Y7-FV", "PG", "TV-PG", "TVPG" -> 10
            "PG-13", "PG13", "TV-14", "TV14" -> 14
            "R", "TV-MA", "TVMA" -> 16
            "NC-17", "NC17", "X", "XXX" -> 18
            else -> Regex("""^A?(\d{1,2})\+?(ANOS)?$""").find(t)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..18 }
        }
    }
}
