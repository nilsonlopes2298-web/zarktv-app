package io.github.axon07.channelbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.axon07.channelbox.data.ZarkJogos
import kotlinx.coroutines.delay

private val C = ZarkCores

private enum class FiltroTv(val rotulo: String) { HOJE("Todos"), AOVIVO("Ao vivo"), PROXIMOS("Próximos"), ENCERRADOS("Encerrados") }

/**
 * ZarkTV (TV / TV Box) — Central de Esportes para controle remoto.
 * Esquerda: o jogo em foco em tamanho grande (estádio, escudos, placar ou contagem, transmissão).
 * Direita: filtros e a lista por campeonato. O painel da esquerda acompanha o foco da lista, sem abrir nada.
 * Componente sem estado: o mesmo usado no app e nas capturas automáticas.
 */
@Composable
internal fun CentralJogosTvConteudo(
    jogos: List<ZarkJogos.Jogo>?,
    fonte: String,
    recebida: Long,
    lembrados: Set<String>,
    temCanal: (ZarkJogos.Jogo) -> Boolean,
    onAbrir: (ZarkJogos.Jogo) -> Unit,
    focoEntrada: FocusRequester,
    inicialSelecionado: String? = null,
) {
    var filtro by remember { mutableStateOf(FiltroTv.HOJE) }
    val offline = fonte == "offline"
    val horaRecebida = if (recebida > 0) horaJogo(recebida) else null
    val todos = jogos.orEmpty()
    val lista = todos.filter {
        when (filtro) {
            FiltroTv.AOVIVO -> it.estado == "in"
            FiltroTv.PROXIMOS -> it.estado == "pre"
            FiltroTv.ENCERRADOS -> it.estado == "post"
            else -> true
        }
    }
    // Jogo de entrada do foco: o ao vivo mais relevante; senão o próximo a começar.
    val entrada = lista.filter { it.estado == "in" }.maxByOrNull { it.relevancia } ?: lista.firstOrNull { it.estado == "pre" } ?: lista.firstOrNull()
    var selecionadoId by remember { mutableStateOf(inicialSelecionado) }
    val selecionado = todos.firstOrNull { it.id == selecionadoId } ?: entrada

    Row(Modifier.fillMaxSize().background(C.Fundo).padding(horizontal = 4.dp)) {
        // ---- Painel do jogo em foco ----
        Column(Modifier.weight(0.42f).fillMaxHeight()) {
            if (selecionado != null) PainelJogoTv(selecionado, temCanal(selecionado), selecionado.id in lembrados, offline, horaRecebida, Modifier.fillMaxWidth().weight(1f))
            else Box(Modifier.fillMaxWidth().weight(1f).clip(ZarkCanto.grande).background(C.Superficie))
            if (fonte != "ok") ZarkAviso(
                when (fonte) {
                    "offline" -> "Sem conexão com a central." + (horaRecebida?.let { " Dados de $it: placares e minutos podem estar desatualizados." } ?: "")
                    "sem-dados" -> "Os jogos ainda não chegaram da fonte."
                    "direto" -> "Central de jogos indisponível agora: mostrando os jogos direto da fonte."
                    else -> "A fonte dos placares está instável: alguns podem estar atrasados."
                },
                Modifier.padding(top = 10.dp).fillMaxWidth(),
            )
        }
        Spacer(Modifier.width(20.dp))
        // ---- Filtros + lista ----
        Column(Modifier.weight(0.58f).fillMaxHeight()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                FiltroTv.values().forEach { f ->
                    val n = when (f) { FiltroTv.AOVIVO -> todos.count { it.estado == "in" }; FiltroTv.PROXIMOS -> todos.count { it.estado == "pre" }; FiltroTv.ENCERRADOS -> todos.count { it.estado == "post" }; else -> todos.size }
                    ZarkPilula(if (jogos == null) f.rotulo else "${f.rotulo}  $n", filtro == f, tv = true) { filtro = f }
                }
            }
            Spacer(Modifier.height(12.dp))
            when {
                jogos == null -> Text("Carregando os jogos…", color = C.Texto2, fontSize = 17.sp)
                lista.isEmpty() -> Text(if (filtro == FiltroTv.AOVIVO) "Nenhum jogo ao vivo agora." else "Nenhum jogo aqui.", color = C.Texto2, fontSize = 17.sp)
                else -> {
                    val estado = rememberLazyListState()
                    LaunchedEffect(lista.map { it.id }, filtro) {
                        // Leva a lista até o jogo de entrada (o ao vivo), contando os títulos de campeonato.
                        var idx = 0
                        for ((_, doLiga) in lista.groupBy { it.liga }) {
                            val i = doLiga.indexOfFirst { it.id == entrada?.id }
                            if (i >= 0) { idx += 1 + i; break }
                            idx += 1 + doLiga.size
                        }
                        runCatching { estado.scrollToItem((idx - 1).coerceAtLeast(0)) }
                    }
                    LazyColumn(state = estado, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 24.dp, end = 6.dp, start = 2.dp)) {
                        lista.groupBy { it.liga }.forEach { (nomeLiga, doLiga) ->
                            item(key = "liga-$nomeLiga") {
                                Row(Modifier.padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    LigaSimbolo(doLiga.first().ligaLogo, nomeLiga, 20)
                                    Spacer(Modifier.width(8.dp))
                                    Text(nomeLiga, color = C.Texto2, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                }
                            }
                            items(doLiga, key = { it.id }) { j ->
                                LinhaJogoTv(
                                    j, temCanal(j), j.id in lembrados, offline,
                                    if (j.id == entrada?.id) Modifier.focusRequester(focoEntrada) else Modifier,
                                    onFoco = { selecionadoId = j.id },
                                ) { onAbrir(j) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Painel grande do jogo em foco. */
@Composable
private fun PainelJogoTv(j: ZarkJogos.Jogo, temCanal: Boolean, lembrado: Boolean, offline: Boolean, horaRecebida: String?, modifier: Modifier) {
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (j.estado == "pre") LaunchedEffect(j.id) { while (true) { delay(1_000); agora = System.currentTimeMillis() } }
    Box(modifier.clip(ZarkCanto.grande)) {
        FundoEstadio(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LigaSimbolo(j.ligaLogo, j.liga, 22)
                Spacer(Modifier.width(8.dp))
                Text(j.liga, color = C.Texto, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                when {
                    j.estado == "in" && !offline -> ZarkSelo("AO VIVO")
                    j.estado == "in" -> ZarkSelo("DADOS DE ${horaRecebida ?: "--:--"}", C.Superficie2)
                    j.estado == "post" -> ZarkSelo("ENCERRADO", C.Superficie2)
                }
            }
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                TimePainel(j.casa, Modifier.weight(1f))
                Column(Modifier.width(132.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (j.estado == "pre") {
                        Text("${diaDoJogo(j.inicio)} · ${horaJogo(j.inicio)}", color = C.Texto2, fontSize = 15.sp, maxLines = 1)
                        val falta = (j.inicio - agora).coerceAtLeast(0) / 1000
                        if (falta in 1..(48 * 3600)) Text(
                            "%02d:%02d:%02d".format(falta / 3600, falta % 3600 / 60, falta % 60),
                            color = C.Texto, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp),
                        )
                    } else {
                        Text("${j.casa.placar ?: "-"}  –  ${j.fora.placar ?: "-"}", color = C.Texto, fontSize = 40.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            if (j.estado == "in") (if (offline) "${j.relogio.ifBlank { "ao vivo" }} (às ${horaRecebida ?: "--:--"})" else statusAoVivo(j)) else statusFinal(j),
                            color = if (j.estado == "in" && !offline) C.Vermelho else C.Texto2, fontSize = 15.sp, maxLines = 1,
                        )
                    }
                }
                TimePainel(j.fora, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (j.estado != "post") {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (temCanal) C.Sucesso else C.Texto3))
                    Spacer(Modifier.width(8.dp))
                    Text(if (temCanal) "Transmissão confirmada" else "Sem transmissão ainda", color = if (temCanal) C.Sucesso else C.Texto2, fontSize = 14.sp, maxLines = 1)
                }
                Spacer(Modifier.weight(1f))
                Text(
                    when {
                        j.estado == "in" && temCanal -> "OK para assistir"
                        j.estado == "pre" && lembrado -> "Lembrete ativo · OK para detalhes"
                        else -> "OK para ver detalhes"
                    },
                    color = C.Texto2, fontSize = 14.sp, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TimePainel(t: ZarkJogos.Time, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Escudo(t.logo, t.nome, 72)
        Spacer(Modifier.height(10.dp))
        Text(t.nome, color = C.Texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/**
 * Linha da lista na TV: status/horário, os dois times com escudo e placar alinhado, e os ícones de transmissão e
 * lembrete. Com foco: borda branca e superfície mais clara (dá para ver de longe).
 */
@Composable
private fun LinhaJogoTv(j: ZarkJogos.Jogo, temCanal: Boolean, lembrado: Boolean, offline: Boolean, modifier: Modifier, onFoco: () -> Unit, onClick: () -> Unit) {
    var foco by remember { mutableStateOf(false) }
    val vivo = j.estado == "in"
    Row(
        modifier.fillMaxWidth().clip(ZarkCanto.medio)
            .background(if (foco) C.Superficie2 else C.Superficie)
            .border(if (foco) 2.dp else 1.dp, if (foco) C.Foco else if (vivo && !offline) C.Vermelho.copy(alpha = 0.4f) else Color.Transparent, ZarkCanto.medio)
            .onFocusChanged { foco = it.isFocused; if (it.isFocused) onFoco() }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(78.dp)) {
            when (j.estado) {
                "pre" -> {
                    Text(horaJogo(j.inicio), color = C.Texto, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (diaDoJogo(j.inicio) != "Hoje") Text(diaDoJogo(j.inicio), color = C.Texto3, fontSize = 12.sp, maxLines = 1)
                }
                "in" -> {
                    Text(if (offline) j.relogio.ifBlank { "Vivo" } else if (j.codigo.contains("HALFTIME", true)) "Interv." else j.relogio.ifBlank { "Ao vivo" },
                        color = if (offline) C.Texto2 else C.Vermelho, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (offline) Text("atrasado", color = C.Alerta, fontSize = 12.sp, maxLines = 1)
                }
                else -> Text(if (j.codigo.contains("PEN", true)) "Fim (pên.)" else "Fim", color = C.Texto3, fontSize = 14.sp, maxLines = 1)
            }
        }
        Box(Modifier.width(1.dp).height(40.dp).background(C.Borda))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            LinhaTimeTv(j.casa, j.estado != "pre", ladoVenceu(j, true))
            Spacer(Modifier.height(6.dp))
            LinhaTimeTv(j.fora, j.estado != "pre", ladoVenceu(j, false))
        }
        Column(Modifier.width(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (temCanal && j.estado != "post") AppIcon(AppIcons.Tv, tint = C.Sucesso, size = 18.dp)
            if (lembrado && j.estado == "pre") AppIcon(AppIcons.Bell, tint = C.Vermelho, size = 18.dp)
        }
    }
}

@Composable
private fun LinhaTimeTv(t: ZarkJogos.Time, comPlacar: Boolean, venceu: Boolean?) {
    val cor = if (venceu == false) C.Texto2 else C.Texto
    Row(verticalAlignment = Alignment.CenterVertically) {
        Escudo(t.logo, t.nome, 26)
        Spacer(Modifier.width(10.dp))
        Text(t.nome, color = cor, fontSize = 17.sp, fontWeight = if (venceu == true) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (comPlacar) Text(t.placar ?: "-", color = cor, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.width(30.dp))
    }
}

private fun ladoVenceu(j: ZarkJogos.Jogo, casa: Boolean): Boolean? {
    if (j.estado != "post") return null
    val a = j.casa.placar?.toIntOrNull() ?: return null
    val b = j.fora.placar?.toIntOrNull() ?: return null
    if (a == b) return null
    return if (casa) a > b else b > a
}
