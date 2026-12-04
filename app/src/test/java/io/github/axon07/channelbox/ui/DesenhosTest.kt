package io.github.axon07.channelbox.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quais categorias do servidor entram na aba Desenhos. */
class DesenhosTest {
    private fun entra(nome: String) = REGEX_KIDS.containsMatchIn(nome)

    @Test fun categoriasInfantisEntram() {
        listOf("Filmes | Infantis", "INFANTIL", "Infanto Juvenil", "Kids", "Desenhos", "Desenhos Animados", "Animação",
            "ANIMACAO", "Animações 2024", "Disney", "Pixar", "Cartoon Network", "DreamWorks", "Crianças", "Discovery Kids", "Gloob")
            .forEach { assertTrue("deveria entrar: $it", entra(it)) }
    }

    @Test fun adultoAnimeEFranquiasNaoEntram() {
        listOf("Desenhos Adultos", "Animação +18", "ANIMAÇÃO 18+", "Hentai", "Animes", "Anime Dublado", "Disney+ Marvel",
            "Disney Star Wars", "Animação Terror", "Filmes | Ação", "Séries | Drama", "Adultos XXX")
            .forEach { assertFalse("não deveria entrar: $it", entra(it)) }
    }
}
