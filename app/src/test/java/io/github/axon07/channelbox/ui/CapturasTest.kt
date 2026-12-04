package io.github.axon07.channelbox.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import io.github.axon07.channelbox.data.ZarkJogos
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Capturas de tela automáticas (rodam no GitHub, sem emulador). Cada teste desenha a tela com os MESMOS
 * componentes do app (cabeçalho, Central de Esportes, barra inferior) e dados de teste, e salva um PNG em
 * app/build/capturas. Sem internet no teste: os escudos e símbolos de liga são os gerados (iniciais).
 */
abstract class CapturasBase(private val sufixo: String) {
    @get:Rule val regra = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    protected fun salvar(nome: String) {
        regra.waitForIdle()
        regra.mainClock.advanceTimeBy(1_500) // deixa as animações de entrada terminarem
        // Dá tempo de as imagens locais (Coil) decodificarem antes de desenhar.
        repeat(3) { Thread.sleep(250); regra.mainClock.advanceTimeBy(100); regra.waitForIdle() }
        // Desenha a janela inteira num bitmap (a captura padrão do Compose trava no Robolectric).
        var bmp: Bitmap? = null
        regra.runOnUiThread {
            val v = regra.activity.window.decorView.rootView
            bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        val dir = File("build/capturas").apply { mkdirs() }
        File(dir, "$nome-$sufixo.png").outputStream().use { bmp!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected val agora = System.currentTimeMillis()
    // Escudos de teste (arte própria) para alguns times; os outros ficam sem logo e usam o escudo gerado.
    private val escudos = mapOf("Flamengo" to "e_aurora.png", "Palmeiras" to "e_serra.png", "Real Madrid" to "e_vale.png", "Barcelona" to "e_litoral.png")
    protected fun jogo(id: String, casa: String, fora: String, liga: String, ligaSlug: String, minutos: Long, estado: String, pc: String? = null, pf: String? = null, rel: String = "", codigo: String = "", canal: List<String> = emptyList(), relev: Int = 0, penC: String? = null, penF: String? = null) =
        ZarkJogos.Jogo(id = id, ligaSlug = ligaSlug, liga = liga, ligaLogo = null, inicio = agora + minutos * 60_000, estado = estado, detalhe = "",
            casa = ZarkJogos.Time(casa, escudos[casa]?.let { imagemTeste(it) }, pc, penC), fora = ZarkJogos.Time(fora, escudos[fora]?.let { imagemTeste(it) }, pf, penF), canais = emptyList(), codigo = codigo, relogio = rel, canaisPainel = canal, relevancia = relev)

    /** Dia típico: ao vivo, intervalo, futuros (com e sem transmissão), encerrados (normal e pênaltis) e nomes longos. */
    protected val jogos = listOf(
        jogo("1", "Flamengo", "Palmeiras", "Brasileirão Série A", "bra.1", -67, "in", "2", "1", "67'", "STATUS_IN_PROGRESS", listOf("SPORTV 2"), 250),
        jogo("2", "Atlético Mineiro", "Red Bull Bragantino", "Brasileirão Série A", "bra.1", 150, "pre", relev = 120, canal = listOf("PREMIERE 2")),
        jogo("3", "Corinthians", "São Paulo", "Brasileirão Série A", "bra.1", -200, "post", "0", "2", codigo = "STATUS_FULL_TIME", relev = 40),
        jogo("4", "Wolverhampton Wanderers", "Brighton & Hove Albion", "Premier League", "eng.1", -50, "in", "0", "0", "", "STATUS_HALFTIME", relev = 120),
        jogo("5", "Manchester City", "Liverpool", "Premier League", "eng.1", 200, "pre", relev = 70),
        jogo("6", "Real Madrid", "Barcelona", "LaLiga", "esp.1", -180, "post", "1", "1", codigo = "STATUS_FINAL_PEN", relev = 25, penC = "4", penF = "3"),
        jogo("7", "Boca Juniors", "River Plate", "Copa Libertadores", "conmebol.libertadores", 26 * 60, "pre", relev = 60),
    )
    protected val calendario = (0..8).map { i ->
        val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(agora + (i - 1) * 86_400_000L))
        Triple(d, if (i == 1) 12 else 6 + i, if (i == 1) 2 else 0)
    }
    private val subAbas = listOf("Recomendações" to Aba.DESTAQUES, "Jogos" to Aba.JOGOS, "Filmes" to Aba.FILMES, "Séries" to Aba.SERIES, "Animes" to Aba.ANIME, "Desenhos" to Aba.KIDS)

    /** Tela inteira como no app: cabeçalho com logomarca e abas, conteúdo, barra inferior. */
    @Composable
    protected fun TelaCompleta(conteudo: @Composable () -> Unit) {
        Column(Modifier.fillMaxSize().background(ZarkCores.Fundo)) {
            CabecalhoCel(false, subAbas, Aba.JOGOS, {}, {})
            Box(Modifier.fillMaxWidth().weight(1f)) { conteudo() }
            BarraCelular(3, {}, {}, {})
        }
    }

    @Test fun c01_central_completa() {
        regra.setContent {
            TelaCompleta { CentralJogosConteudo(jogos, "ok", agora, calendario, null, {}, setOf("5"), emptySet(), { it.canaisPainel.isNotEmpty() }, {}, {}) }
        }
        salvar("01-central-completa")
    }

    @Test fun c02_central_sem_conexao() {
        regra.setContent {
            TelaCompleta { CentralJogosConteudo(jogos, "offline", agora - 25 * 60_000, calendario, null, {}, emptySet(), emptySet(), { false }, {}, {}) }
        }
        salvar("02-central-sem-conexao")
    }

    @Test fun c03_central_fonte_instavel_e_destaque_futuro() {
        val soFuturos = jogos.filter { it.estado != "in" }
        regra.setContent {
            TelaCompleta { CentralJogosConteudo(soFuturos, "falhando", agora, calendario, null, {}, emptySet(), emptySet(), { it.canaisPainel.isNotEmpty() }, {}, {}) }
        }
        salvar("03-central-fonte-instavel-futuro")
    }

    @Test fun c04_central_sem_jogos() {
        regra.setContent { TelaCompleta { CentralJogosConteudo(emptyList(), "ok", agora, calendario, null, {}, emptySet(), emptySet(), { false }, {}, {}) } }
        salvar("04-central-sem-jogos")
    }

    @Test fun c05_componentes_esportivos() {
        regra.setContent {
            Column(Modifier.fillMaxSize().background(ZarkCores.Fundo).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Escudos gerados (sem imagem)", color = ZarkCores.Texto2)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("Flamengo", "Palmeiras", "Wolverhampton Wanderers", "São Paulo", "Boca Juniors", "").forEach { Escudo(null, it, 44) }
                }
                Text("Símbolos de campeonato", color = ZarkCores.Texto2)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("Brasileirão Série A", "Premier League", "LaLiga", "Copa Libertadores").forEach { LigaSimbolo(null, it, 28) }
                }
                Text("Fundo de estádio (vetor)", color = ZarkCores.Texto2)
                FundoEstadio(Modifier.fillMaxWidth().height(170.dp))
            }
        }
        salvar("05-componentes-esportivos")
    }

    @Test fun c06_design_system() {
        regra.setContent {
            Column(Modifier.fillMaxSize().background(ZarkCores.Fundo).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ZarkTituloSecao("Design System ZarkTV", acao = "Ver tudo")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZarkBotao("Assistir agora", icone = AppIcons.Play) {}
                    ZarkBotao("Minha lista", principal = false, icone = AppIcons.Estrela) {}
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZarkPilula("Todos", true) {}; ZarkPilula("Ação", false) {}; ZarkPilula("Comédia", false) {}
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ZarkSelo("AO VIVO"); ZarkSelo("NOVO", ZarkCores.Superficie2); ZarkSelo("4K", ZarkCores.Superficie2) }
                ZarkCartao(destaque = true) { Text("Cartão em destaque", color = ZarkCores.Texto, modifier = Modifier.padding(16.dp)) }
                ZarkCartao { Text("Cartão comum", color = ZarkCores.Texto2, modifier = Modifier.padding(16.dp)) }
                ZarkAviso("Sem conexão com a central. Última atualização às 14:32: placares e minutos podem estar desatualizados.")
            }
        }
        salvar("06-design-system")
    }

    @Test fun c07_entrou_com_sucesso() {
        regra.setContent { ZarkEntrouComSucesso() }
        salvar("07-entrada-sucesso")
    }

    protected val detalhes = io.github.axon07.channelbox.data.ZarkJogoDetalhes.Detalhes(
        lances = listOf(
            io.github.axon07.channelbox.data.ZarkJogoDetalhes.Lance("12'", "Gol", "Pedro", true),
            io.github.axon07.channelbox.data.ZarkJogoDetalhes.Lance("34'", "Cartão amarelo", "Gustavo Gómez", false),
            io.github.axon07.channelbox.data.ZarkJogoDetalhes.Lance("51'", "Gol", "Estêvão", false),
            io.github.axon07.channelbox.data.ZarkJogoDetalhes.Lance("63'", "Gol", "Arrascaeta", true),
            io.github.axon07.channelbox.data.ZarkJogoDetalhes.Lance("66'", "Substituição", "Bruno Henrique", true),
        ),
        casa = null, fora = null,
        estat = listOf(
            io.github.axon07.channelbox.data.ZarkJogoDetalhes.Estat("Posse de bola", "58%", "42%"),
            io.github.axon07.channelbox.data.ZarkJogoDetalhes.Estat("Finalizações", "14", "9"),
            io.github.axon07.channelbox.data.ZarkJogoDetalhes.Estat("Escanteios", "6", "3"),
        ),
        tabela = emptyList(),
    )

    /** Tela do jogo no celular, montada com as mesmas peças do JogoAberto (arte, placar, botões, painel). */
    @Composable
    protected fun PartidaCelular(j: ZarkJogos.Jogo, comCanal: Boolean, aba: Int) {
        Column(Modifier.fillMaxSize().background(ZarkCores.Fundo).padding(8.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(ZarkCanto.medio)) {
                if (!comCanal || j.estado != "in") ArtePartida(j, true, comCanal)
                else Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF202020)))
            }
            Spacer(Modifier.height(12.dp))
            PlacarPartida(j, true, Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            BotoesPartidaCel(j, comCanal && j.estado == "in", false, {}, {}, {}, {})
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().background(ZarkCores.Superficie, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(12.dp)) {
                if (aba == 0) AbaLances(j, detalhes) else AbaEstatisticas(j, detalhes)
            }
        }
    }

    @Test fun c08_partida_antes() {
        regra.setContent { PartidaCelular(jogos[1], comCanal = true, aba = 0) }
        salvar("08-partida-antes")
    }

    @Test fun c09_partida_durante_sem_canal() {
        regra.setContent { PartidaCelular(jogos[0], comCanal = false, aba = 0) }
        salvar("09-partida-durante-sem-canal")
    }

    @Test fun c10_partida_depois() {
        regra.setContent { PartidaCelular(jogos[5], comCanal = false, aba = 1) }
        salvar("10-partida-depois")
    }

    // ---- Abertura (1,4 s): quadros principais desenhados pelo mesmo código da animação ----
    @Test fun c11_abertura_feixe() { regra.setContent { AberturaQuadro(0.18f, false) }; salvar("11-abertura-1-feixe") }
    @Test fun c12_abertura_contorno() { regra.setContent { AberturaQuadro(0.36f, false) }; salvar("12-abertura-2-contorno") }
    @Test fun c13_abertura_reflexo() { regra.setContent { AberturaQuadro(0.56f, false) }; salvar("13-abertura-3-reflexo") }
    @Test fun c14_abertura_marca() { regra.setContent { AberturaQuadro(0.82f, false) }; salvar("14-abertura-4-marca") }

    // ---- Carregamento com as etapas reais (mensagens iguais às do repositório) ----
    @Test fun c15_carregando_canais() {
        regra.setContent { CarregandoEtapasConteudo(io.github.axon07.channelbox.data.RefreshState.Running("Carregando Canais… 1840 canais"), "1.0") }
        salvar("15-carregando-canais")
    }
    @Test fun c16_carregando_filmes() {
        regra.setContent { CarregandoEtapasConteudo(io.github.axon07.channelbox.data.RefreshState.Running("Carregando filmes e séries de Five… 12400"), "1.0") }
        salvar("16-carregando-filmes")
    }
}

/** Celular grande (ex.: Galaxy A54 / Moto G). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class CapturasTest : CapturasBase("411x891")

/** Celular pequeno/antigo (360 x 640 dp). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp-xhdpi")
class CapturasPequenoTest : CapturasBase("360x640")

/** Imagem da biblioteca local de teste (app/src/test/resources/imagens), como endereço file:// — sem internet. */
internal fun imagemTeste(nome: String): String =
    "file://" + java.io.File(CapturasBase::class.java.classLoader!!.getResource("imagens/$nome")!!.toURI()).absolutePath
