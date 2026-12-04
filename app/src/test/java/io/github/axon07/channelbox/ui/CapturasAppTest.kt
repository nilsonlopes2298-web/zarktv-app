package io.github.axon07.channelbox.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import io.github.axon07.channelbox.App
import io.github.axon07.channelbox.data.RefreshState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Capturas com o app de verdade (classe App, ViewModel real, banco vazio, sem internet): a tela de entrada é a mesma
 * que o cliente vê. Servidores do painel não chegam no teste, então a lista aparece vazia/carregando.
 */
abstract class CapturasAppBase(private val sufixo: String) {
    @get:Rule val regra = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun salvar(nome: String) {
        regra.waitForIdle()
        regra.mainClock.advanceTimeBy(1_500)
        repeat(4) { Thread.sleep(250); regra.mainClock.advanceTimeBy(100); regra.waitForIdle() }
        var bmp: Bitmap? = null
        regra.runOnUiThread {
            val v = regra.activity.window.decorView.rootView
            bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        val dir = File("build/capturas").apply { mkdirs() }
        File(dir, "$nome-$sufixo.png").outputStream().use { bmp!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun a01_login() {
        val app = regra.activity.application as App
        // Banner do login: destaques guardados do catálogo (sem imagem no teste: aparece o fundo local).
        DestaquesEntrada.salvar(app, listOf(SlideEntrada("Em alta", "Duna: Parte Dois", "2024 · Filme · Ficção científica · 2h46", imagemTeste("b_duna.jpg"))))
        val vm = TvViewModel(app)
        regra.setContent { ZarkLoginScreen(vm, RefreshState.Idle, {}, {}) }
        salvar("a01-login")
    }

    /** Catálogo de teste coerente: filmes e séries com ano, nota, data de entrada; progresso e favoritos reais no banco. */
    private fun semear(app: App) {
        val agora = System.currentTimeMillis() / 1000
        // Capas locais de teste; "f6" aponta para uma imagem que não existe (cenário de imagem indisponível).
        val arq = mapOf("f1" to "p_duna", "f2" to "p_divertida", "f3" to "p_oppen", "f4" to "p_auto", "f5" to "p_ainda", "s1" to "p_tlou", "s2" to "p_round6", "s3" to "p_cdd", "s4" to "p_bear")
        fun capa(id: String) = arq[id]?.let { imagemTeste("$it.jpg") } ?: "file:///nao-existe/$id.jpg"
        fun v(id: String, kind: String, t: String, cat: String, ano: String, nota: String, diasAtras: Int) =
            io.github.axon07.channelbox.data.VodEntity(id, "p1", kind, t, cat, capa(id), if (kind == "series") null else "http://x/$id.mp4", null, null, 0, 0,
                agora - diasAtras * 86400L, 0, "Sinopse de teste.", nota, ano)
        val m = io.github.axon07.channelbox.data.VodKind.MOVIE; val s = io.github.axon07.channelbox.data.VodKind.SERIES
        val itens = listOf(
            v("f1", m, "Duna: Parte Dois", "Filmes | Ficção", "2024", "8.6", 3), v("f2", m, "Divertida Mente 2", "Filmes | Animação", "2025", "7.9", 1),
            v("f3", m, "Oppenheimer", "Filmes | Drama", "2023", "8.4", 40), v("f4", m, "O Auto da Compadecida 2", "Filmes | Comédia", "2025", "7.2", 2),
            v("f5", m, "Ainda Estou Aqui", "Filmes | Drama", "2025", "8.2", 5), v("f6", m, "Gladiador II", "Filmes | Ação", "2024", "6.9", 12),
            v("s1", s, "The Last of Us", "Séries | Drama", "2025", "8.7", 2), v("s2", s, "Round 6", "Séries | Suspense", "2024", "8.0", 4),
            v("s3", s, "Cidade de Deus: A Luta Não Para", "Séries | Drama", "2024", "7.8", 30), v("s4", s, "The Bear", "Séries | Comédia", "2025", "8.5", 6),
        )
        // Room não deixa gravar na linha principal: grava numa linha de fundo e espera.
        kotlin.concurrent.thread { app.container.repository.vod.insertAllBlocking(itens) }.join()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            app.container.repository.vod.saveProgress(io.github.axon07.channelbox.data.VodProgressEntity("f3", 62 * 60_000L, 180 * 60_000L, System.currentTimeMillis(), null))
            app.container.repository.vod.saveProgress(io.github.axon07.channelbox.data.VodProgressEntity("s1e3", 20 * 60_000L, 52 * 60_000L, System.currentTimeMillis() - 1000, "s1"))
        }
        if (!io.github.axon07.channelbox.data.ZarkPrefs.favoritos(app).contains("s4")) io.github.axon07.channelbox.data.ZarkPrefs.alternarFavorito(app, "s4")
        if (!io.github.axon07.channelbox.data.ZarkPrefs.favoritos(app).contains("f5")) io.github.axon07.channelbox.data.ZarkPrefs.alternarFavorito(app, "f5")
    }

    @Test fun a02_home() {
        val app = regra.activity.application as App
        // O app limpa, ao abrir, itens de listas que não existem mais: deixa essa limpeza terminar antes de semear.
        val vm = TvViewModel(app)
        regra.waitForIdle(); Thread.sleep(1_500)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        semear(app)
        app.container.repository.vodChanged()
        val subAbas = listOf("Recomendações" to Aba.DESTAQUES, "Jogos" to Aba.JOGOS, "Filmes" to Aba.FILMES, "Séries" to Aba.SERIES, "Animes" to Aba.ANIME, "Desenhos" to Aba.KIDS)
        regra.setContent {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().background(ZarkCores.Fundo)) {
                CabecalhoCel(false, subAbas, Aba.DESTAQUES, {}, {})
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f)) { RecomendacoesCel(vm, {}, {}, {}, {}) }
                BarraCelular(0, {}, {}, {})
            }
        }
        repeat(4) { Thread.sleep(500); regra.mainClock.advanceTimeBy(500); regra.waitForIdle() }
        salvar("a02-home")
    }

    @Test fun a03_perfil() {
        val app = regra.activity.application as App
        val vm = TvViewModel(app)
        regra.waitForIdle(); Thread.sleep(1_000)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        semear(app); app.container.repository.vodChanged()
        val conta = io.github.axon07.channelbox.data.ZarkConfig.Login.Ok("http://dns.teste", System.currentTimeMillis() + 12L * 86_400_000 + 3_600_000, "Active")
        regra.setContent {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().background(ZarkCores.Fundo)) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f)) {
                    PerfilCel(vm, "cliente123", "Five", conta, false, "Padrão", {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
                }
                BarraCelular(2, {}, {}, {})
            }
        }
        repeat(3) { Thread.sleep(400); regra.mainClock.advanceTimeBy(500); regra.waitForIdle() }
        salvar("a03-perfil")
    }

    @Test fun a05_inicio_tv() {
        val app = regra.activity.application as App
        org.junit.Assume.assumeTrue("só na TV", app.resources.configuration.screenWidthDp >= 900)
        val vm = TvViewModel(app)
        regra.waitForIdle(); Thread.sleep(1_500)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        semear(app); app.container.repository.vodChanged()
        PosicaoInicioTv.ultimoFoco = null
        regra.setContent { InicioTv(vm, emptyList(), {}, {}) }
        repeat(4) { Thread.sleep(500); regra.mainClock.advanceTimeBy(500); regra.waitForIdle() }
        salvar("a05-inicio-tv")
    }

    @Test fun a04_tv_ao_vivo() {
        val app = regra.activity.application as App
        val vm = TvViewModel(app)
        // Canais fictícios (logos da biblioteca de teste), com grupos e qualidades como os servidores mandam.
        val nomes = listOf("Rede Aurora FHD" to "Abertos", "Canal Litoral HD" to "Abertos", "TV Serra HD" to "Abertos", "Esporte 1 FHD" to "Esportes", "Esporte 1 HD" to "Esportes",
            "Arena Sports 4K" to "Esportes", "Clubes Plus FHD" to "Esportes", "Cine+ FHD" to "Filmes", "Cine Ação HD" to "Filmes", "Kids Mundo HD" to "Infantil",
            "Desenhos Já HD" to "Infantil", "News 24 HD" to "Notícias")
        val canais = nomes.mapIndexed { i, (n, g) ->
            io.github.axon07.channelbox.data.ChannelEntity(id = "c$i", number = i + 1, name = n, groupTitle = g,
                logoUrl = listOf("c_news.png", null, null, "c_esporte.png", null, null, null, "c_cine.png", null, "c_kids.png", null, "c_news.png")[i]?.let { imagemTeste(it) }, streamUrl = "http://x/$i.ts", epgId = "e$i")
        }
        val agora = System.currentTimeMillis()
        val progs = listOf("Jornal Hoje", "Novela das Seis", "Futebol: Flamengo x Palmeiras", "Seleção SporTV", "Filme: Duna")
        val guia = canais.associate { c ->
            val i = c.number
            c.epgId!! to listOf(
                io.github.axon07.channelbox.data.ProgramEntity(epgId = c.epgId!!, start = agora - (10 + i * 3) * 60_000L, stop = agora + (35 - i) * 60_000L, title = progs[i % progs.size], description = null),
                io.github.axon07.channelbox.data.ProgramEntity(epgId = c.epgId!!, start = agora + (35 - i) * 60_000L, stop = agora + (95 - i) * 60_000L, title = progs[(i + 2) % progs.size], description = null),
            )
        }
        regra.setContent {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().background(ZarkCores.Fundo)) {
                CabecalhoCel(true, emptyList(), Aba.TV, {}, {})
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f)) {
                    TvCelular(vm, canais, canais[3], setOf("c3", "c0"), guia, agora, {}, {}, {}, {},
                        listOf(ChannelFilter.All to "Todos", ChannelFilter.Group("Abertos") to "Abertos", ChannelFilter.Group("Esportes") to "Esportes", ChannelFilter.Group("Filmes") to "Filmes", ChannelFilter.Group("Infantil") to "Infantil", ChannelFilter.Group("Notícias") to "Notícias"),
                        ChannelFilter.All, {})
                }
                BarraCelular(1, {}, {}, {})
            }
        }
        repeat(3) { Thread.sleep(300); regra.mainClock.advanceTimeBy(500); regra.waitForIdle() }
        salvar("a04-tv-ao-vivo")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "w411dp-h891dp-xxhdpi")
class CapturasAppCelularTest : CapturasAppBase("411x891")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "w960dp-h540dp-land-xhdpi")
class CapturasAppTvTest : CapturasAppBase("tv960x540")

/** Tela alta (página inteira), para revisar tudo o que fica abaixo da dobra. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "w411dp-h2000dp-xhdpi")
class CapturasAppLongaTest : CapturasAppBase("pagina-inteira")
