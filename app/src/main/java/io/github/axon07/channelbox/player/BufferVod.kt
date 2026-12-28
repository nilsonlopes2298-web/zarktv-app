package io.github.axon07.channelbox.player

/** ZarkTV: quanto de um filme/episódio fica guardado à frente (separado do player para dar para testar). */
internal object BufferVod {
    /** Máximo guardado, mesmo com memória sobrando. */
    const val MAXIMO_MS = 180_000L
    /** Depois de travar, volta só com isto guardado: antes voltava com ~2 s e travava logo de novo. */
    const val VOLTA_MS = 5_000L
    private const val MB = 1024L * 1024

    /** Um quarto da memória do app, entre 24 e 96 MB: folga para a tela e as capas em TV Box fraca. */
    fun teto(memoriaDoApp: Long): Long = (memoriaDoApp / 4).coerceIn(24 * MB, 96 * MB)

    fun podeGuardarMais(guardadoMs: Long, bytes: Long, teto: Long): Boolean = guardadoMs < MAXIMO_MS && bytes < teto
}
