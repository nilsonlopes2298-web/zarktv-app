package io.github.axon07.channelbox.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
 * Capturas de tela automáticas (rodam no GitHub, sem emulador). Cada teste desenha uma tela com DADOS DE TESTE
 * e salva um PNG em app/build/capturas. Os escudos não aparecem (não há internet no teste): ficam as iniciais.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class CapturasTest {
    @get:Rule val regra = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun salvar(nome: String) {
        regra.waitForIdle()
        regra.mainClock.advanceTimeBy(1_500) // deixa as animações de entrada terminarem
        // Desenha a janela inteira num bitmap (a captura padrão do Compose trava no Robolectric).
        var bmp: Bitmap? = null
        regra.runOnUiThread {
            val v = regra.activity.window.decorView.rootView
            bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        val dir = File("build/capturas").apply { mkdirs() }
        File(dir, "$nome.png").outputStream().use { bmp!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val agora = System.currentTimeMillis()
    private fun jogo(id: String, casa: String, fora: String, liga: String, ligaSlug: String, minutos: Long, estado: String, pc: String? = null, pf: String? = null, rel: String = "", codigo: String = "", canal: List<String> = emptyList(), relev: Int = 0) =
        ZarkJogos.Jogo(id = id, ligaSlug = ligaSlug, liga = liga, ligaLogo = null, inicio = agora + minutos * 60_000, estado = estado, detalhe = "",
            casa = ZarkJogos.Time(casa, null, pc), fora = ZarkJogos.Time(fora, null, pf), canais = emptyList(), codigo = codigo, relogio = rel, canaisPainel = canal, relevancia = relev)

    private val jogos = listOf(
        jogo("1", "Time A", "Time B", "Brasileirão Série A", "bra.1", -67, "in", "2", "1", "67'", "STATUS_IN_PROGRESS", listOf("SPORTV 2"), 250),
        jogo("2", "Time C", "Time D", "Brasileirão Série A", "bra.1", 150, "pre", relev = 120, canal = listOf("PREMIERE 2")),
        jogo("3", "Time E", "Time F", "Premier League", "eng.1", -50, "in", "0", "0", "", "STATUS_HALFTIME", relev = 120),
        jogo("4", "Time G", "Time H", "Premier League", "eng.1", 200, "pre", relev = 70),
        jogo("5", "Time I", "Time J", "LaLiga", "esp.1", -180, "post", "1", "1", codigo = "STATUS_FINAL_PEN", relev = 25),
    )
    private val calendario = (0..8).map { i ->
        val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(agora + (i - 1) * 86_400_000L))
        Triple(d, if (i == 1) 12 else 6 + i, if (i == 1) 2 else 0)
    }

    @Test fun c01_central_de_esportes_celular() {
        regra.setContent {
            CentralJogosConteudo(jogos, "ok", agora, calendario, null, {}, setOf("4"), emptySet(), { it.canaisPainel.isNotEmpty() }, {}, {})
        }
        salvar("01-central-de-esportes-celular")
    }

    @Test fun c02_central_de_esportes_central_fora_do_ar() {
        regra.setContent {
            CentralJogosConteudo(jogos.take(2), "offline", agora - 25 * 60_000, calendario, null, {}, emptySet(), emptySet(), { false }, {}, {})
        }
        salvar("02-central-de-esportes-sem-conexao")
    }

    @Test fun c03_design_system() {
        regra.setContent {
            Column(Modifier.fillMaxSize().background(ZarkCores.Fundo).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ZarkTituloSecao("Design System ZarkTV", acao = "Ver tudo")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZarkBotao("Assistir agora", icone = AppIcons.Play) {}
                    ZarkBotao("Minha lista", principal = false, icone = AppIcons.Estrela) {}
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZarkPilula("Todos", true) {}; ZarkPilula("Ação", false) {}; ZarkPilula("Comédia", false) {}; ZarkPilula("Terror", false) {}
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ZarkSelo("AO VIVO"); ZarkSelo("NOVO", ZarkCores.Superficie2); ZarkSelo("4K", ZarkCores.Superficie2) }
                ZarkCartao(destaque = true) { Text("Cartão em destaque", color = ZarkCores.Texto, modifier = Modifier.padding(16.dp)) }
                ZarkCartao { Text("Cartão comum", color = ZarkCores.Texto2, modifier = Modifier.padding(16.dp)) }
                ZarkAviso("Sem conexão com a central agora. Mostrando os dados de 14:32.")
            }
        }
        salvar("03-design-system")
    }

    @Test fun c04_entrou_com_sucesso() {
        regra.setContent { ZarkEntrouComSucesso() }
        salvar("04-entrada-sucesso-tv")
    }
}
