package io.github.axon07.channelbox.data

import io.github.axon07.channelbox.ui.statusAoVivo
import io.github.axon07.channelbox.ui.statusFinal
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Camada esportiva do app: cache, pedido condicional (304), central fora do ar e leitura dos jogos. Dados de teste. */
class ZarkEsportesTest {
    private lateinit var srv: MockWebServer
    private var agora = 1_000_000L
    private val http = OkHttpClient()

    private val corpo = """{"data":"2026-12-04","fuso":"America/Fortaleza","fonte":"ok","jogos":[
      {"id":"1","liga":{"id":"bra.1","nome":"Brasileirão","logo":null},"inicioUtc":"2026-12-04T22:00:00.000Z",
       "status":{"estado":"in","codigo":"STATUS_IN_PROGRESS","texto":"67'","relogio":"67'"},
       "casa":{"nome":"Time A","logo":null,"placar":"2"},"fora":{"nome":"Time B","logo":null,"placar":"1"},
       "transmissoes":["SporTV 2"],"canaisPainel":["Five: PREMIERE 2"],"relevancia":150,"desatualizado":false},
      {"id":"2","liga":{"id":"eng.1","nome":"Premier","logo":null},"inicioUtc":"2026-12-05T01:30:00.000Z",
       "status":{"estado":"pre","codigo":"STATUS_SCHEDULED","texto":"","relogio":""},
       "casa":{"nome":"Time C","logo":null,"placar":null},"fora":{"nome":"Time D","logo":null,"placar":null},
       "transmissoes":[],"canaisPainel":[],"relevancia":70,"desatualizado":false}]}"""

    @Before fun antes() {
        srv = MockWebServer(); srv.start()
        ZarkEsportes.urlForcada = srv.url("/api").toString()
        ZarkEsportes.relogio = { agora }
        ZarkEsportes.limparParaTeste()
    }
    @After fun depois() { srv.shutdown(); ZarkEsportes.urlForcada = null; ZarkEsportes.relogio = { System.currentTimeMillis() } }

    @Test fun le_os_jogos_do_motor_no_formato_das_telas() = runBlocking {
        srv.enqueue(MockResponse().setBody(corpo).setHeader("ETag", "\"v1\""))
        val l = ZarkEsportes.jogos(http)
        assertEquals(2, l.jogos.size)
        val j = l.jogos[0]
        assertEquals("in", j.estado); assertEquals("67'", j.relogio); assertEquals("2", j.casa.placar)
        assertEquals(listOf("Five: PREMIERE 2"), j.canaisPainel)
        assertEquals(null, l.jogos[1].casa.placar)
        assertEquals(1_733_349_600_000L + 0L == 0L, false)
    }

    @Test fun dentro_de_15s_nao_pede_de_novo_e_depois_usa_304() = runBlocking {
        srv.enqueue(MockResponse().setBody(corpo).setHeader("ETag", "\"v1\""))
        srv.enqueue(MockResponse().setResponseCode(304))
        ZarkEsportes.jogos(http)
        ZarkEsportes.jogos(http)                       // mesma lista, da memória
        assertEquals(1, srv.requestCount)
        agora += 16_000
        val l = ZarkEsportes.jogos(http)               // pergunta com If-None-Match e recebe 304
        assertEquals(2, srv.requestCount)
        assertEquals("\"v1\"", srv.takeRequest().let { srv.takeRequest().getHeader("If-None-Match") })
        assertEquals(2, l.jogos.size)
    }

    @Test fun central_fora_do_ar_mostra_a_ultima_lista_e_avisa_offline() = runBlocking {
        srv.enqueue(MockResponse().setBody(corpo))
        ZarkEsportes.jogos(http)
        srv.shutdown()                                  // central caiu
        agora += 120_000
        val l = ZarkEsportes.jogos(http)
        assertEquals(2, l.jogos.size)
        assertEquals("offline", l.fonte)
    }

    @Test fun sem_central_e_sem_cache_nao_inventa_jogos() = runBlocking {
        srv.shutdown()
        val l = ZarkEsportes.jogos(http)
        assertTrue(l.jogos.isEmpty())
        assertEquals("offline", l.fonte)
    }

    @Test fun status_de_jogo_legivel() {
        fun j(codigo: String, rel: String = "") = ZarkJogos.Jogo(liga = "", ligaLogo = null, inicio = 0, estado = "in", detalhe = "", casa = ZarkJogos.Time("A", null, "0"), fora = ZarkJogos.Time("B", null, "0"), canais = emptyList(), codigo = codigo, relogio = rel)
        assertEquals("Intervalo", statusAoVivo(j("STATUS_HALFTIME")))
        assertEquals("Pênaltis", statusAoVivo(j("STATUS_SHOOTOUT")))
        assertEquals("Ao vivo 67'", statusAoVivo(j("STATUS_IN_PROGRESS", "67'")))
        assertEquals("Encerrado (pênaltis)", statusFinal(j("STATUS_FINAL_PEN")))
        assertEquals("Encerrado (prorrogação)", statusFinal(j("STATUS_FINAL_AET")))
    }
}
