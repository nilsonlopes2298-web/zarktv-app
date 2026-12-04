package io.github.axon07.channelbox.ui

import android.app.ActivityManager
import android.content.Context

/**
 * Modo leve: TV Box/aparelho fraco (pouca memória ou processador simples).
 * Tira as animações de zoom no foco, troca os banners mais devagar e carrega
 * as imagens em qualidade mais leve. Detectado sozinho na abertura do app.
 */
object ZarkLeve {
    /**
     * Perfil de desempenho. Os três usam as MESMAS telas e funções; muda só o processamento visual:
     *  LEVE        — TV Box 1–2 GB / low-RAM: sem zoom no foco, sem transições, imagens RGB565, menos downloads ao
     *                mesmo tempo, cache de imagens menor (10% da memória do app).
     *  EQUILIBRADO — padrão: animações leves, cache de 20%.
     *  AVANCADO    — aparelhos fortes: mesmas animações, cache de 25%.
     * Automático pelo aparelho (memória total, low-RAM do Android, núcleos, limite de memória por app); o cliente
     * pode fixar um no Perfil/Configurações. Se o Android avisar falta de memória, cai para LEVE até reabrir o app.
     */
    enum class Perfil(val nome: String) { LEVE("Leve"), EQUILIBRADO("Equilibrado"), AVANCADO("Avançado") }

    @Volatile var perfil = Perfil.EQUILIBRADO
        private set
    @Volatile var automatico = Perfil.EQUILIBRADO
        private set

    /** Mantido por compatibilidade: todo o app já consulta "ativo" para o modo leve. */
    val ativo: Boolean get() = perfil == Perfil.LEVE

    private fun p(c: Context) = c.getSharedPreferences("zarktv", Context.MODE_PRIVATE)

    fun detectar(ctx: Context) {
        automatico = runCatching {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val gb = mem.totalMem / (1024.0 * 1024 * 1024)
            val nucleos = Runtime.getRuntime().availableProcessors()
            when {
                am.isLowRamDevice || gb < 2.5 || (nucleos <= 4 && gb < 3.5) || am.memoryClass <= 192 -> Perfil.LEVE
                gb >= 6 && nucleos >= 8 && am.memoryClass >= 384 -> Perfil.AVANCADO
                else -> Perfil.EQUILIBRADO
            }
        }.getOrDefault(Perfil.EQUILIBRADO)
        val manual = p(ctx).getString("desempenho", null)?.let { n -> Perfil.values().firstOrNull { it.name == n } }
        perfil = manual ?: automatico
    }

    /** Escolha do cliente: null = automático. Vale ao reabrir o app (o carregador de imagens é criado na abertura). */
    fun escolher(ctx: Context, novo: Perfil?) {
        p(ctx).edit().apply { if (novo == null) remove("desempenho") else putString("desempenho", novo.name) }.apply()
        detectar(ctx)
    }
    fun escolhaManual(ctx: Context): Perfil? = p(ctx).getString("desempenho", null)?.let { n -> Perfil.values().firstOrNull { it.name == n } }

    /** O Android avisou pouca memória: fica leve até o app ser reaberto. */
    fun pressaoDeMemoria() { perfil = Perfil.LEVE }

    /** Parte da memória do app usada pelo cache de imagens. */
    val fracaoCacheImagens: Double get() = when (perfil) { Perfil.LEVE -> 0.10; Perfil.EQUILIBRADO -> 0.20; Perfil.AVANCADO -> 0.25 }

    /** Zoom do foco: no modo leve fica parado (sem animação). */
    fun escala(f: Float): Float = if (ativo) 1f else f
}

/**
 * Layout da tela inicial: "unitv" (abas, prévia, catálogo) ou "leve" (4 cartões e canais em 3 colunas,
 * estilo Zplay 2). Vem do painel (campo "layout" no config.json: unitv, leve ou auto) e o cliente pode
 * trocar no Perfil. "auto" = leve só em aparelho fraco.
 */
object ZarkLayout {
    val leve = androidx.compose.runtime.mutableStateOf(false)
    private fun p(c: Context) = c.getSharedPreferences("zarktv", Context.MODE_PRIVATE)

    fun escolha(c: Context): String =
        p(c).getString("layout_local", null) ?: io.github.axon07.channelbox.data.ZarkPainel.extras(c).layout ?: "padrao"

    fun atualizar(c: Context) {
        // Uma vez só: quem trocou o layout nos testes volta para o padrão UniTV.
        if (!p(c).getBoolean("layout_reset_v1", false)) {
            p(c).edit().remove("layout_local").putBoolean("layout_reset_v1", true).apply()
        }
        leve.value = when (escolha(c).lowercase()) {
            "leve", "lite", "lista", "zplay", "simples" -> true
            "auto" -> ZarkLeve.ativo
            // Padrão (sem nada no painel): visual UniTV (abas, prévia e catálogo).
            else -> false
        }
    }

    /** Perfil: Automático → Leve → Completo → Automático. */
    fun proximo(c: Context) {
        val atual = p(c).getString("layout_local", null) ?: "padrao"
        val novo = when (atual) { "padrao", "unitv" -> "leve"; "leve" -> "auto"; else -> "padrao" }
        p(c).edit().putString("layout_local", novo).apply()
        atualizar(c)
    }

    fun nome(c: Context): String = when (p(c).getString("layout_local", null) ?: "padrao") {
        "leve" -> "Leve (4 cartões)"
        "auto" -> "Automático"
        else -> "UniTV (padrão)"
    }
}
