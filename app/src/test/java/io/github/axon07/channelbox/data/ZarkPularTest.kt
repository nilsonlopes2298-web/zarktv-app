package io.github.axon07.channelbox.data

import io.github.axon07.channelbox.data.ZarkPular.Tipo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZarkPularTest {
    private val ep = 45 * 60_000L // episódio de 45 min

    @Test
    fun aberturaNormalPassa() {
        assertEquals(60_000L to 150_000L, ZarkPular.limpar(Tipo.ABERTURA, 60_000, 150_000, ep))
    }

    @Test
    fun aberturaSemFimOuNoMeioDoEpisodioNaoPassa() {
        assertNull(ZarkPular.limpar(Tipo.ABERTURA, 60_000, null, ep))
        assertNull(ZarkPular.limpar(Tipo.ABERTURA, 30 * 60_000L, 31 * 60_000L, ep))
        assertNull(ZarkPular.limpar(Tipo.ABERTURA, 0, 2_000, ep)) // curta demais
        assertNull(ZarkPular.limpar(Tipo.ABERTURA, 0, 5 * 60_000L, ep)) // longa demais
    }

    @Test
    fun creditosSoNoFim() {
        assertEquals(43 * 60_000L to ep, ZarkPular.limpar(Tipo.CREDITOS, 43 * 60_000L, null, ep))
        assertNull(ZarkPular.limpar(Tipo.CREDITOS, 10 * 60_000L, 12 * 60_000L, ep))
    }

    @Test
    fun trechoAtual() {
        val t = listOf(ZarkPular.Trecho(Tipo.ABERTURA, 60_000, 150_000))
        assertNull(ZarkPular.atual(t, 30_000))
        assertEquals(Tipo.ABERTURA, ZarkPular.atual(t, 90_000)?.tipo)
        assertNull(ZarkPular.atual(t, 149_500)) // no último segundo o botão some
    }
}
