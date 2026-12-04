package io.github.axon07.channelbox.ui

import io.github.axon07.channelbox.App
import io.github.axon07.channelbox.data.VodEntity
import io.github.axon07.channelbox.data.VodKind
import io.github.axon07.channelbox.data.ZarkKids
import io.github.axon07.channelbox.data.ZarkPrefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Perfil infantil: classificação, bloqueio por padrão e proteção em catálogo, busca, favoritos, histórico e reprodução. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class ZarkKidsTest {
    private val app get() = RuntimeEnvironment.getApplication() as App
    private fun v(id: String, t: String, cat: String = "Filmes") =
        VodEntity(id, "p1", VodKind.MOVIE, t, cat, null, "http://x/$id.mp4", null, null, 0, 0, System.currentTimeMillis() / 1000, 0, null, null, "2024")

    /**
     * Lê o primeiro valor de um Flow sem travar: o ViewModel usa a linha principal (que o Robolectric só anda quando
     * mandamos), então a leitura vai para outra linha e a principal fica "andando" enquanto espera (máx. 15 s).
     */
    private fun <T> primeiro(f: kotlinx.coroutines.flow.Flow<T>): T {
        var r: Result<T>? = null
        val t = kotlin.concurrent.thread { r = runCatching { runBlocking { kotlinx.coroutines.withTimeout(15_000) { f.first() } } } }
        val fim = System.currentTimeMillis() + 16_000
        while (t.isAlive && System.currentTimeMillis() < fim) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20) }
        return r!!.getOrThrow()
    }

    @Test fun textoDeClassificacao() {
        assertEquals(0, ZarkKids.idadeDoTexto("L")); assertEquals(0, ZarkKids.idadeDoTexto("Livre")); assertEquals(0, ZarkKids.idadeDoTexto("TV-Y"))
        assertEquals(10, ZarkKids.idadeDoTexto("PG")); assertEquals(12, ZarkKids.idadeDoTexto("12")); assertEquals(14, ZarkKids.idadeDoTexto("PG-13"))
        assertEquals(16, ZarkKids.idadeDoTexto("R")); assertEquals(18, ZarkKids.idadeDoTexto("18+")); assertEquals(14, ZarkKids.idadeDoTexto("A14"))
        assertNull(ZarkKids.idadeDoTexto("")); assertNull(ZarkKids.idadeDoTexto("Desenhos")); assertNull(ZarkKids.idadeDoTexto(null))
    }

    @Test fun regraDoPerfilInfantil() {
        val c = app
        ZarkKids.setAtivo(c, false)
        assertTrue("perfil normal não muda nada", ZarkKids.permite(c, v("a", "Qualquer")))
        ZarkKids.setAtivo(c, true); ZarkKids.setFaixa(c, 0)
        assertFalse("sem classificação = bloqueado", ZarkKids.permite(c, v("b", "Desenho X", "Desenhos Infantis")))
        ZarkKids.guardar(c, "c", null)
        assertFalse("servidor sem classificação = bloqueado", ZarkKids.permite(c, v("c", "Y")))
        ZarkKids.guardar(c, "d", 0); ZarkKids.guardar(c, "e", 10)
        assertTrue(ZarkKids.permite(c, v("d", "Livre")))
        assertFalse("10 anos com faixa Livre", ZarkKids.permite(c, v("e", "Dez")))
        ZarkKids.setFaixa(c, 10)
        assertTrue(ZarkKids.permite(c, v("e", "Dez")))
        assertFalse("adulto nunca", ZarkKids.permite(c, v("d", "Livre"), adulto = true))
        // Episódio: vale a classificação da série.
        assertTrue(ZarkKids.permite(c, v("ep1", "Episódio 1"), showId = "d"))
        ZarkKids.setAtivo(c, false)
    }

    @Test fun canaisBloqueadosPorPadraoNoKids() {
        val c = app
        ZarkKids.setAtivo(c, false)
        assertTrue("perfil normal: canal liberado", ZarkKids.permiteCanal(c, "http://s1/live/u/p/1.ts"))
        ZarkKids.setAtivo(c, true)
        assertFalse("perfil infantil: todo canal começa bloqueado", ZarkKids.permiteCanal(c, "http://s1/live/u/p/1.ts"))
        ZarkKids.alternarCanal(c, "http://s1/live/u/p/1.ts")
        assertTrue(ZarkKids.permiteCanal(c, "http://s1/live/u/p/1.ts"))
        assertFalse("liberado num servidor não vale em outro", ZarkKids.permiteCanal(c, "http://s2/live/u/p/1.ts"))
        ZarkKids.alternarCanal(c, "http://s1/live/u/p/1.ts"); ZarkKids.setAtivo(c, false)
    }

    @Test fun progressoEHistoricoSeparadosPorPerfil() {
        val c = app
        ZarkKids.setAtivo(c, false)
        kotlin.concurrent.thread { kotlinx.coroutines.runBlocking { c.container.repository.vod.saveProgress(io.github.axon07.channelbox.data.VodProgressEntity("filme_pais", 60_000, 600_000, 1, null)) } }.join()
        ZarkKids.setAtivo(c, true)
        ZarkKids.salvarProgresso(c, io.github.axon07.channelbox.data.VodProgressEntity("desenho_kids", 30_000, 300_000, 2, null))
        val vmKids = TvViewModel(c)
        val noKids = primeiro(vmKids.vodProgress.let { f -> kotlinx.coroutines.flow.flow { f.collect { if (it.isNotEmpty()) emit(it) } } })
        assertTrue(noKids.containsKey("desenho_kids")); assertFalse("progresso dos pais não aparece no Kids", noKids.containsKey("filme_pais"))
        ZarkKids.setAtivo(c, false)
        val vmNormal = TvViewModel(c)
        val normal = primeiro(vmNormal.vodProgress.let { f -> kotlinx.coroutines.flow.flow { f.collect { if (it.isNotEmpty()) emit(it) } } })
        assertTrue(normal.containsKey("filme_pais")); assertFalse("histórico do Kids não aparece para os pais", normal.containsKey("desenho_kids"))
        ZarkKids.salvarProgresso(c, null, apagarId = "desenho_kids")
    }

    @Test fun favoritosSeparados() {
        val c = app
        ZarkKids.setAtivo(c, false); if (!ZarkPrefs.favoritos(c).contains("n1")) ZarkPrefs.alternarFavorito(c, "n1")
        ZarkKids.setAtivo(c, true)
        assertFalse("favorito do perfil normal não aparece no infantil", ZarkPrefs.favoritos(c).contains("n1"))
        ZarkPrefs.alternarFavorito(c, "k1")
        ZarkKids.setAtivo(c, false)
        assertFalse(ZarkPrefs.favoritos(c).contains("k1")); assertTrue(ZarkPrefs.favoritos(c).contains("n1"))
    }

    @Test fun catalogoBuscaEFavoritosDoViewModel() {
        val c = app
        val vm = TvViewModel(c)
        // Ao abrir, o app limpa itens de listas que não existem (aqui, todas): espera essa limpeza acabar antes de semear.
        repeat(40) { Thread.sleep(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        kotlin.concurrent.thread { c.container.repository.vod.insertAllBlocking(listOf(v("k_ok", "Turma Livre"), v("k_sem", "Sem Classificação"), v("k_16", "Ação Pesada"))) }.join()
        ZarkKids.guardar(c, "k_ok", 0); ZarkKids.guardar(c, "k_16", 16)
        ZarkKids.setAtivo(c, true); ZarkKids.setFaixa(c, 0); ZarkPrefs.alternarFavorito(c, "k_16")
        c.container.repository.vodChanged()
        run {
            val catalogo = primeiro(vm.vodItems(VodKind.MOVIE, null, "")).map { it.id }
            assertTrue(catalogo.contains("k_ok")); assertFalse(catalogo.contains("k_sem")); assertFalse(catalogo.contains("k_16"))
            val busca = primeiro(vm.vodItems(VodKind.MOVIE, null, "Ação")).map { it.id }
            assertFalse("busca não mostra bloqueado", busca.contains("k_16"))
            val inicio = primeiro(vm.vodTop(VodKind.MOVIE, null, 20)).map { it.id }
            assertEquals(listOf("k_ok"), inicio.filter { it.startsWith("k_") })
            val fav = primeiro(vm.vodTop(VodKind.MOVIE, io.github.axon07.channelbox.ui.VOD_FAVORITOS, 20)).map { it.id }
            assertFalse("favorito bloqueado não aparece", fav.contains("k_16"))
        }
        ZarkKids.setAtivo(c, false)
    }
}
