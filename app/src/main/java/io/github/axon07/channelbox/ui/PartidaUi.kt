package io.github.axon07.channelbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.axon07.channelbox.data.ZarkJogos
import kotlinx.coroutines.delay

private val C = ZarkCores

/**
 * Arte da telinha do jogo quando não há vídeo para mostrar. Três momentos:
 * - ANTES: campeonato, escudos, horário e contagem regressiva ("o canal abre 30 min antes");
 * - DURANTE sem canal confirmado: placar ao vivo e o aviso de que a transmissão ainda não está disponível;
 * - DEPOIS: placar final e como terminou (pênaltis, prorrogação).
 * Fundo de estádio vetorial (sem imagem baixada) e escudos gerados quando não há logo.
 */
@Composable
internal fun ArtePartida(j: ZarkJogos.Jogo, compacto: Boolean, temCanal: Boolean, modifier: Modifier = Modifier) {
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (j.estado == "pre") LaunchedEffect(j.id) { while (true) { delay(1_000); agora = System.currentTimeMillis() } }
    val escudo = if (compacto) 52 else 72
    // O placar, os escudos e o campeonato já aparecem logo ao lado/abaixo (PlacarPartida): aqui só o que muda
    // em cada momento, sem repetir informação.
    Box(modifier.fillMaxSize().background(C.Fundo)) {
        FundoEstadio(Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.Center).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (j.estado) {
                "pre" -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Escudo(j.casa.logo, j.casa.nome, escudo)
                        Text("x", color = C.Texto2, fontSize = if (compacto) 22.sp else 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp))
                        Escudo(j.fora.logo, j.fora.nome, escudo)
                    }
                    Text("Começa ${diaDoJogo(j.inicio).lowercase()} às ${horaJogo(j.inicio)}", color = C.Texto, fontSize = if (compacto) 13.sp else 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp))
                    val rest = ((j.inicio - agora) / 1000).coerceAtLeast(0)
                    if (rest in 1..(48 * 3600)) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        BlocoTempo("%02d".format(rest / 3600), compacto); Text(":", color = C.Texto2, fontSize = 18.sp)
                        BlocoTempo("%02d".format(rest % 3600 / 60), compacto); Text(":", color = C.Texto2, fontSize = 18.sp)
                        BlocoTempo("%02d".format(rest % 60), compacto)
                    }
                    Text(
                        if (temCanal) "O canal abre 30 minutos antes do jogo" else "Transmissão ainda não confirmada",
                        color = C.Texto2, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                "in" -> {
                    AppIcon(AppIcons.Tv, tint = C.Texto2, size = if (compacto) 34.dp else 44.dp)
                    Text("Transmissão ainda não disponível", color = C.Texto, fontSize = if (compacto) 15.sp else 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                    Text(
                        "O jogo está rolando. Assim que um canal for confirmado, o vídeo abre aqui sozinho.",
                        color = C.Texto2, fontSize = if (compacto) 12.sp else 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp).width(if (compacto) 270.dp else 380.dp),
                    )
                }
                else -> {
                    AppIcon(AppIcons.Trofeu, tint = C.Texto2, size = if (compacto) 34.dp else 44.dp)
                    Text("Partida encerrada", color = C.Texto, fontSize = if (compacto) 15.sp else 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                    Text("Veja os lances e as estatísticas abaixo.", color = C.Texto2, fontSize = if (compacto) 12.sp else 14.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun BlocoTempo(t: String, compacto: Boolean) {
    Text(
        t, color = C.Texto, fontSize = if (compacto) 18.sp else 24.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(C.Vermelho).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/** Cabeçalho do jogo ao lado/abaixo da telinha: campeonato, escudos, placar ou horário e situação. */
@Composable
internal fun PlacarPartida(j: ZarkJogos.Jogo, compacto: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LigaSimbolo(j.ligaLogo, j.liga, if (compacto) 18 else 22)
            Spacer(Modifier.width(8.dp))
            Text(j.liga, color = C.Texto, fontSize = if (compacto) 15.sp else 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(if (compacto) 12.dp else 16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            TimePartida(j.casa, compacto, Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(if (compacto) 120.dp else 150.dp)) {
                Text(
                    if (j.estado == "pre") horaJogo(j.inicio) else "${j.casa.placar ?: 0} – ${j.fora.placar ?: 0}",
                    color = C.Texto, fontSize = if (compacto) 28.sp else 36.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                )
                Spacer(Modifier.height(4.dp))
                when (j.estado) {
                    "in" -> ZarkSelo(statusAoVivo(j).uppercase())
                    "post" -> Text(statusFinal(j), color = C.Texto2, fontSize = if (compacto) 12.sp else 14.sp, textAlign = TextAlign.Center, maxLines = 2)
                    else -> ZarkSelo(if (j.codigo.contains("POSTPONED", true)) "ADIADO" else diaDoJogo(j.inicio).uppercase(), C.Superficie2)
                }
            }
            TimePartida(j.fora, compacto, Modifier.weight(1f))
        }
    }
}

@Composable
private fun TimePartida(t: ZarkJogos.Time, compacto: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Escudo(t.logo, t.nome, if (compacto) 48 else 60)
        Text(t.nome, color = C.Texto, fontSize = if (compacto) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}

