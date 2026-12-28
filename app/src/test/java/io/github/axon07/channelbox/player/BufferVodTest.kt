package io.github.axon07.channelbox.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferVodTest {
    private val mb = 1024L * 1024

    @Test fun `teto acompanha a memoria do aparelho`() {
        assertEquals(24 * mb, BufferVod.teto(64 * mb))
        assertEquals(48 * mb, BufferVod.teto(192 * mb))
        assertEquals(96 * mb, BufferVod.teto(1024 * mb))
    }

    @Test fun `passa dos 40 s e para no limite de tempo ou memoria`() {
        assertTrue(BufferVod.podeGuardarMais(60_000, 20 * mb, 48 * mb))
        assertFalse(BufferVod.podeGuardarMais(180_000, 20 * mb, 48 * mb))
        assertFalse(BufferVod.podeGuardarMais(60_000, 48 * mb, 48 * mb))
    }
}
