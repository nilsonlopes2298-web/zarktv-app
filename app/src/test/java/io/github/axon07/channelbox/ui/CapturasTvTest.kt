package io.github.axon07.channelbox.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import io.github.axon07.channelbox.data.ZarkJogos
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Capturas da TV (960 x 540 dp, como uma TV Full HD): Central de Esportes para controle remoto e a tela do jogo
 * nos três momentos. O foco do controle é pedido de verdade (borda branca no jogo de entrada).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-land-xhdpi")
class CapturasTvTest : CapturasBase("tv960x540") {

    @Composable
    private fun CentralTv(lista: List<ZarkJogos.Jogo>, fonte: String, recebida: Long, comCanal: Boolean) {
        val foco = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().background(ZarkCores.Fundo).padding(horizontal = 28.dp, vertical = 18.dp)) {
            CentralJogosTvConteudo(lista, fonte, recebida, setOf("5"), { comCanal && it.canaisPainel.isNotEmpty() }, {}, foco)
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(300); runCatching { foco.requestFocus() } }
    }

    @Test fun t01_central_tv() {
        regra.setContent { CentralTv(jogos, "ok", agora, true) }
        salvar("t01-central-tv")
    }

    @Test fun t02_central_tv_sem_conexao() {
        regra.setContent { CentralTv(jogos, "offline", agora - 25 * 60_000, false) }
        salvar("t02-central-tv-sem-conexao")
    }

    @Composable
    private fun PartidaTv(j: ZarkJogos.Jogo, comCanal: Boolean, aba: Int) {
        Column(Modifier.fillMaxSize().background(ZarkCores.Fundo).padding(18.dp)) {
            Row {
                Box(Modifier.weight(1f).aspectRatio(16f / 9f).clip(ZarkCanto.medio)) {
                    if (!comCanal || j.estado != "in") ArtePartida(j, false, comCanal)
                    else Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF202020)))
                }
                Spacer(Modifier.width(28.dp))
                Column(Modifier.weight(1f)) {
                    PlacarPartida(j, false, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(16.dp))
                    Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (j.estado == "post") PilulaTv(AppIcons.Close, "Voltar aos jogos", true, Modifier.fillMaxWidth()) {}
                        else PilulaTv(AppIcons.Grid, if (comCanal) "Tela cheia" else "Aguardando transmissão", comCanal, Modifier.fillMaxWidth()) {}
                        if (j.estado != "post") Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PilulaTv(AppIcons.Refresh, "Próximo canal", false, Modifier.weight(1f)) {}
                            if (j.estado == "pre") PilulaTv(AppIcons.Bell, "Lembrar", false, Modifier.weight(1f)) {}
                            else PilulaTv(AppIcons.Close, "Voltar", false, Modifier.weight(1f)) {}
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().background(ZarkCores.Superficie, ZarkCanto.medio).padding(18.dp)) {
                if (aba == 0) AbaLances(j, detalhes) else AbaEstatisticas(j, detalhes)
            }
        }
    }

    @Test fun t03_partida_tv_antes() {
        regra.setContent { PartidaTv(jogos[1], comCanal = true, aba = 0) }
        salvar("t03-partida-tv-antes")
    }

    @Test fun t04_partida_tv_durante_sem_canal() {
        regra.setContent { PartidaTv(jogos[0], comCanal = false, aba = 0) }
        salvar("t04-partida-tv-durante-sem-canal")
    }

    @Test fun t05_partida_tv_depois() {
        regra.setContent { PartidaTv(jogos[5], comCanal = false, aba = 1) }
        salvar("t05-partida-tv-depois")
    }
}
