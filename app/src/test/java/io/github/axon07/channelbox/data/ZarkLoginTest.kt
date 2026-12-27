package io.github.axon07.channelbox.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Login pelos DNS do painel e busca da lista de servidores (sem internet: tudo em servidores locais). */
class ZarkLoginTest {
    private val abertos = ArrayList<MockWebServer>()
    private val http = OkHttpClient()
    private val ok = """{"user_info":{"auth":1,"status":"Active","exp_date":"4102444800"}}"""
    private val recusa = """{"user_info":{"auth":0}}"""

    private fun servidor(resposta: () -> MockResponse) = MockWebServer().also {
        it.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = resposta() }
        it.start()
        abertos += it
    }
    private fun MockWebServer.dns() = "http://localhost:$port"
    private fun entrar(vararg dns: String) = runBlocking { ZarkConfig.login(http, ZarkConfig.Server("Teste", dns.toList()), "u", "p") }

    @After fun fechar() = abertos.forEach { runCatching { it.shutdown() } }

    @Test fun `fica com o primeiro do painel mesmo quando o segundo responde antes`() {
        val primeiro = servidor { MockResponse().setBody(ok).setHeadersDelay(700, TimeUnit.MILLISECONDS) }
        val segundo = servidor { MockResponse().setBody(ok) }
        assertEquals(primeiro.dns(), (entrar(primeiro.dns(), segundo.dns()) as ZarkConfig.Login.Ok).dns)
    }

    @Test fun `primeiro fora do ar entra pelo segundo`() {
        val segundo = servidor { MockResponse().setBody(ok) }
        assertEquals(segundo.dns(), (entrar("http://localhost:1", segundo.dns()) as ZarkConfig.Login.Ok).dns)
    }

    @Test fun `primeiro travado nao segura a entrada`() {
        val travado = servidor { MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) }
        val segundo = servidor { MockResponse().setBody(ok) }
        val inicio = System.currentTimeMillis()
        assertEquals(segundo.dns(), (entrar(travado.dns(), segundo.dns()) as ZarkConfig.Login.Ok).dns)
        assertTrue("demorou demais", System.currentTimeMillis() - inicio < 6_000)
    }

    @Test fun `senha errada em todos`() {
        val a = servidor { MockResponse().setBody(recusa) }
        val b = servidor { MockResponse().setBody(recusa) }
        assertEquals(ZarkConfig.Login.SenhaErrada, entrar(a.dns(), b.dns()))
    }

    @Test fun `conta apagada responde 404 em todos`() {
        val a = servidor { MockResponse().setResponseCode(404) }
        val b = servidor { MockResponse().setResponseCode(404).setBody("""{"error":"User not found"}""") }
        assertEquals(ZarkConfig.Login.NaoEncontrada, entrar(a.dns(), b.dns(), "http://localhost:1"))
    }

    @Test fun `404 num DNS e aceito no outro entra normalmente`() {
        val a = servidor { MockResponse().setResponseCode(404) }
        val b = servidor { MockResponse().setBody(ok) }
        assertEquals(b.dns(), (entrar(a.dns(), b.dns()) as ZarkConfig.Login.Ok).dns)
    }

    @Test fun `servidor com defeito ou fora do ar nao vira conta recusada`() {
        val a = servidor { MockResponse().setResponseCode(404) }
        val b = servidor { MockResponse().setResponseCode(502) }
        assertEquals(ZarkConfig.Login.SemResposta, entrar(a.dns(), b.dns()))
        assertEquals(ZarkConfig.Login.SemResposta, entrar(b.dns()))
        assertEquals(ZarkConfig.Login.SemResposta, entrar("http://localhost:1"))
    }

    @Test fun `so bloqueia depois de 3 recusas seguidas e sem nada tocando`() {
        val c = ZarkConfig.ConfirmaRecusa()
        val nao = ZarkConfig.Login.NaoEncontrada
        var min = 0L
        fun passa(r: ZarkConfig.Login, tocando: Boolean = false) = c.registrar(r, tocando, ++min * 60_000)
        assertFalse(passa(nao)); assertFalse(passa(nao))
        assertFalse(passa(ZarkConfig.Login.SemResposta))
        assertFalse(passa(nao)); assertFalse(passa(nao))
        assertFalse(passa(nao, tocando = true))
        assertFalse(passa(nao)); assertTrue(c.confirmando); assertFalse(passa(nao))
        assertTrue(passa(nao))
        assertFalse(passa(ZarkConfig.Login.Ok("http://a", null, "Active"))); assertEquals(0, c.seguidas)
    }

    @Test fun `conferencias juntas contam uma vez so`() {
        val c = ZarkConfig.ConfirmaRecusa()
        repeat(5) { assertFalse(c.registrar(ZarkConfig.Login.NaoEncontrada, false, 1_000L + it)) }
        assertEquals(1, c.seguidas)
    }

    @Test fun `lista vem do segundo endereco quando o primeiro falha ou vem quebrado`() {
        val lista = """{"servidores":[{"nome":"Uniplay","dns":["http://a.teste"]}]}"""
        val erro = servidor { MockResponse().setResponseCode(500) }
        val lixo = servidor { MockResponse().setBody("<html>fora do ar</html>") }
        val bom = servidor { MockResponse().setBody(lista) }
        assertEquals(lista, ZarkConfig.baixarLista(http, listOf("http://localhost:1/c", erro.dns(), lixo.dns(), bom.dns())))
        assertNull(ZarkConfig.baixarLista(http, listOf(erro.dns())))
    }

    @Test fun `lista gravada no app nao tem DNS desativado`() {
        assertFalse(ZarkConfig.PADRAO.flatMap { it.dns }.any { "zarktvqx.top" in it })
        assertEquals("http://zarkuni.shop", ZarkConfig.PADRAO.first { it.name == "Uniplay" }.dns.first())
    }
}
