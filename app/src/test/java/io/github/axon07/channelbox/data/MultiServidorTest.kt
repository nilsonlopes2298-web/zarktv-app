package io.github.axon07.channelbox.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Servidores simulados (dados sintéticos) com formatos diferentes. Passar aqui NÃO prova compatibilidade com um
 * fornecedor real — só que o app não mistura dados e não quebra quando falta algo.
 */
// Robolectric: o leitor de JSON do Xtream é o do Android (android.util.JsonReader).
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class MultiServidorTest {
    private val servidores = mutableListOf<MockWebServer>()
    @After fun fim() { servidores.forEach { runCatching { it.shutdown() } } }

    /** Servidor Xtream simulado. [respostas]: action → corpo JSON (sem action = login). */
    private fun servidor(respostas: Map<String, String>): MockWebServer = MockWebServer().also { s ->
        s.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val acao = request.requestUrl?.queryParameter("action") ?: ""
                return respostas[acao]?.let { MockResponse().setBody(it) } ?: MockResponse().setBody("[]")
            }
        }
        s.start(); servidores += s
    }

    private val loginOk = """{"user_info":{"auth":1,"status":"Active","exp_date":"1893456000"},"server_info":{"timezone":"America/Sao_Paulo"}}"""
    private fun canais(vararg nomes: Pair<String, String>) = nomes.joinToString(",", "[", "]") { (id, n) -> """{"stream_id":"$id","name":"$n","category_id":"1","epg_channel_id":""}""" }
    private val categorias = """[{"category_id":"1","category_name":"Esportes"}]"""
    private val cliente = XtreamClient(OkHttpClient())
    private fun login(s: MockWebServer) = XtreamClient.Login(s.url("/").toString().trimEnd('/'), "cliente", "s3nh@")

    @Test fun mesmosIdsEmServidoresDiferentesNaoColidem() = runBlocking<Unit> {
        val a = servidor(mapOf("" to loginOk, "get_live_categories" to categorias, "get_live_streams" to canais("101" to "Esporte 1 HD")))
        val b = servidor(mapOf("" to loginOk, "get_live_categories" to categorias, "get_live_streams" to canais("101" to "Esporte 1 HD")))
        val ca = cliente.load(login(a)).channels.single()
        val cb = cliente.load(login(b)).channels.single()
        // O id do canal no app é o endereço do stream: inclui servidor e conta, então o mesmo "101" não colide.
        assertFalse("mesmo stream_id em servidores diferentes não pode virar o mesmo canal", ca.url == cb.url)
        assertTrue(ca.url.contains(a.hostName + ":" + a.port) && cb.url.contains(b.hostName + ":" + b.port))
    }

    @Test fun servidorSomenteComCanaisESemGuia() = runBlocking<Unit> {
        val s = servidor(mapOf("" to loginOk, "get_live_categories" to categorias, "get_live_streams" to canais("1" to "A", "2" to "B")))
        val p = cliente.load(login(s))
        assertEquals(2, p.channels.size)
        assertTrue("sem guia no servidor: o canal fica sem epgId, sem quebrar", p.channels.all { it.epgId == null })
    }

    @Test fun categoriaDesconhecidaNaoQuebra() = runBlocking<Unit> {
        val s = servidor(mapOf("" to loginOk, "get_live_categories" to "[]", "get_live_streams" to canais("1" to "A")))
        assertEquals("Uncategorized", cliente.load(login(s)).channels.single().group)
    }

    @Test fun contaVencidaOuSenhaErradaDizOMotivo() = runBlocking<Unit> {
        val vencida = servidor(mapOf("" to """{"user_info":{"auth":1,"status":"Expired"}}"""))
        try { cliente.load(login(vencida)); fail("devia recusar") } catch (e: XtreamClient.ContaRecusada) { assertTrue(e.message!!.contains("Expired")) }
        val errada = servidor(mapOf("" to """{"user_info":{"auth":0}}"""))
        try { cliente.load(login(errada)); fail("devia recusar") } catch (e: XtreamClient.ContaRecusada) { }
    }

    @Test fun respostaInvalidaViraErroClaro() = runBlocking<Unit> {
        val s = servidor(mapOf("" to "<html>manutenção</html>"))
        try { cliente.load(login(s)); fail("devia falhar") } catch (e: Exception) { assertFalse(e is XtreamClient.ContaRecusada) }
    }

    @Test fun servidorForaDoAr() = runBlocking<Unit> {
        val s = servidor(emptyMap()); val url = login(s); s.shutdown()
        try { cliente.load(url); fail("devia falhar") } catch (e: Exception) { assertFalse("fora do ar não é senha errada", e is XtreamClient.ContaRecusada) }
    }

    @Test fun senhaNuncaApareceNaMensagemDeErro() = runBlocking<Unit> {
        val s = servidor(mapOf("" to """{"user_info":{"auth":0}}"""))
        try { cliente.load(login(s)) } catch (e: Exception) { assertFalse("a mensagem de erro não pode trazer a senha", e.message.orEmpty().contains("s3nh@")) }
    }
}
