package io.github.axon07.channelbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.axon07.channelbox.data.ZarkEsportes
import io.github.axon07.channelbox.data.ZarkJogos
import kotlinx.coroutines.delay

private val C = ZarkCores

private enum class Filtro(val rotulo: String) { AOVIVO("Ao vivo"), HOJE("Hoje"), AMANHA("Amanhã"), FAVORITOS("Favoritos"), LIGAS("Ligas") }

/**
 * ZarkTV Mobile — Central de Esportes (motor esportivo ligado). Fica dentro do cabeçalho do app (logomarca, abas)
 * e acima da barra inferior: aqui só o conteúdo esportivo, sem repetir a marca.
 */
@Composable
internal fun CentralJogosCel(
    vm: TvViewModel,
    temCanal: (ZarkJogos.Jogo) -> Boolean,
    onAbrir: (ZarkJogos.Jogo) -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var dia by remember { mutableStateOf<String?>(null) } // null = hoje
    var jogos by remember { mutableStateOf<List<ZarkJogos.Jogo>?>(null) }
    var fonte by remember { mutableStateOf("ok") }
    var recebida by remember { mutableLongStateOf(0L) }
    var calendario by remember { mutableStateOf<List<Triple<String, Int, Int>>>(emptyList()) }
    var lembrados by remember { mutableStateOf(io.github.axon07.channelbox.data.ZarkLembretes.lista(ctx).map { it.id }.toSet()) }
    val favoritos = remember { io.github.axon07.channelbox.data.ZarkGols.times(ctx) }

    LaunchedEffect(Unit) { calendario = runCatching { ZarkEsportes.calendario(vm.zarkHttp) }.getOrDefault(emptyList()) }
    LaunchedEffect(dia) {
        while (true) {
            val l = runCatching { ZarkEsportes.jogos(vm.zarkHttp, dia) }.getOrNull()
            if (l != null && l.fonte == "offline" && l.jogos.isEmpty()) {
                // Central fora do ar e nada guardado: fonte direta (jeito do app oficial), filtrada pelo dia escolhido.
                val d = runCatching { io.github.axon07.channelbox.data.ZarkJogos.direto(vm.zarkHttp) }.getOrDefault(emptyList())
                val alvo = dia ?: java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                jogos = d.filter { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(it.inicio)) == alvo }
                fonte = "direto"; recebida = System.currentTimeMillis()
            } else if (l != null) { jogos = l.jogos; fonte = l.fonte; recebida = l.recebidaEm }
            // Hoje: os jogos que o servidor libera (grupo "Jogos do dia" da lista) mandam; a fonte completa o placar.
            val hojeTxt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            if (dia == null || dia == hojeTxt) jogos = io.github.axon07.channelbox.data.JogosDaLista.montar(jogos.orEmpty())
            delay(30_000)
        }
    }
    CentralJogosConteudo(
        jogos = jogos, fonte = fonte, recebida = recebida, calendario = calendario, dia = dia, onDia = { dia = it },
        lembrados = lembrados, favoritos = favoritos, temCanal = temCanal, onAbrir = onAbrir,
        onLembrar = { j ->
            io.github.axon07.channelbox.data.ZarkLembretes.alternar(ctx, j.id, j.inicio, "${j.casa.nome} x ${j.fora.nome}")
            lembrados = io.github.axon07.channelbox.data.ZarkLembretes.lista(ctx).map { it.id }.toSet()
        },
    )
}

/** Parte visual da Central (sem carregar nada): a mesma usada no app e nas capturas de tela automáticas. */
@Composable
internal fun CentralJogosConteudo(
    jogos: List<ZarkJogos.Jogo>?,
    fonte: String,
    recebida: Long,
    calendario: List<Triple<String, Int, Int>>,
    dia: String?,
    onDia: (String?) -> Unit,
    lembrados: Set<String>,
    favoritos: Set<String>,
    temCanal: (ZarkJogos.Jogo) -> Boolean,
    onAbrir: (ZarkJogos.Jogo) -> Unit,
    onLembrar: (ZarkJogos.Jogo) -> Unit,
) {
    var filtro by remember { mutableStateOf(if (dia == null) Filtro.HOJE else Filtro.AMANHA) }
    var liga by remember { mutableStateOf<String?>(null) }
    var busca by remember { mutableStateOf("") }
    var buscando by remember { mutableStateOf(false) }
    // Sem conexão: placares e minutos são do último recebimento, não "ao vivo".
    val offline = fonte == "offline"
    val horaRecebida = if (recebida > 0) horaJogo(recebida) else null

    val todos = jogos
    val aoVivoQtd = todos.orEmpty().count { it.estado == "in" }
    val lista = todos.orEmpty()
        .filter { filtro != Filtro.AOVIVO || it.estado == "in" }
        .filter { filtro != Filtro.FAVORITOS || favoritos.any { f -> it.casa.nome.contains(f, true) || it.fora.nome.contains(f, true) } }
        .filter { liga == null || it.ligaSlug == liga }
        .filter { busca.isBlank() || it.casa.nome.contains(busca.trim(), true) || it.fora.nome.contains(busca.trim(), true) }
    val destaques = todos.orEmpty().filter { it.estado != "post" }.sortedByDescending { it.relevancia }.take(5)

    LazyColumn(
        Modifier.fillMaxSize().background(C.Fundo),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
    ) {
        // ---- Filtros: uma linha compacta (36 dp + espaço de toque), busca por time no fim ----
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(Filtro.values().toList(), key = { it.name }) { f ->
                    val sel = filtro == f
                    Row(
                        Modifier.height(36.dp).clip(ZarkCanto.pilula).background(if (sel) C.Vermelho else C.Superficie)
                            .clickable {
                                filtro = f
                                when (f) {
                                    Filtro.HOJE -> onDia(null)
                                    Filtro.AMANHA -> onDia(calendario.getOrNull(2)?.first ?: amanhaLocal())
                                    else -> Unit
                                }
                                if (f != Filtro.LIGAS) liga = null
                            }.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (f == Filtro.AOVIVO) { Box(Modifier.size(7.dp).clip(CircleShape).background(if (sel) Color.White else C.Vermelho)); Spacer(Modifier.width(6.dp)) }
                        Text(f.rotulo + if (f == Filtro.AOVIVO && aoVivoQtd > 0) " · $aoVivoQtd" else "", color = C.Texto, fontSize = 13.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                    }
                }
                item(key = "busca") {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(if (buscando) C.Superficie2 else C.Superficie).clickable { buscando = !buscando; if (!buscando) busca = "" }, contentAlignment = Alignment.Center) {
                        AppIcon(if (buscando) AppIcons.Close else AppIcons.Search, tint = C.Texto, size = 17.dp)
                    }
                }
            }
        }
        if (buscando) item {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp).fillMaxWidth().clip(ZarkCanto.medio).background(C.Superficie).padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (busca.isEmpty()) Text("Buscar time…", color = C.Texto2, fontSize = 15.sp)
                BasicTextField(busca, { busca = it.take(40) }, singleLine = true, textStyle = TextStyle(color = C.Texto, fontSize = 15.sp), cursorBrush = SolidColor(C.Vermelho), modifier = Modifier.fillMaxWidth())
            }
        }
        // ---- Calendário compacto: dia, data e quantos jogos (ou quantos ao vivo) ----
        if (filtro == Filtro.LIGAS) item {
            val ligas = todos.orEmpty().map { Triple(it.ligaSlug, it.liga, it.ligaLogo) }.distinctBy { it.first }
            LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ligas, key = { it.first }) { (id, nome, logo) ->
                    val sel = liga == id
                    Row(Modifier.height(36.dp).clip(ZarkCanto.pilula).background(if (sel) C.Vermelho else C.Superficie).clickable { liga = if (sel) null else id }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        LigaSimbolo(logo, nome, 16); Spacer(Modifier.width(6.dp)); Text(nome, color = C.Texto, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
        } else if (calendario.size > 2) item {
            val hoje = calendario.getOrNull(1)?.first
            LazyRow(Modifier.padding(top = 12.dp), state = rememberLazyListState(), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(calendario.drop(1), key = { it.first }) { (data, qtd, vivo) ->
                    val sel = (dia ?: hoje) == data
                    Column(
                        Modifier.width(56.dp).clip(ZarkCanto.medio).background(if (sel) C.Superficie2 else Color.Transparent)
                            .clickable {
                                val novo = if (data == hoje) null else data
                                onDia(novo)
                                filtro = if (novo == null) Filtro.HOJE else if (data == calendario.getOrNull(2)?.first) Filtro.AMANHA else filtro
                            }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(if (data == hoje) "Hoje" else semana(data), color = if (sel) C.Texto else C.Texto2, fontSize = 11.sp, maxLines = 1)
                        Text(data.takeLast(2), color = C.Texto, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (vivo > 0) "$vivo ao vivo" else if (qtd == 1) "1 jogo" else "$qtd jogos",
                            color = if (vivo > 0 && !offline) C.Vermelho else C.Texto3, fontSize = 9.sp, maxLines = 1,
                        )
                        Box(Modifier.padding(top = 3.dp).width(18.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(if (sel) C.Vermelho else Color.Transparent))
                    }
                }
            }
        }
        // ---- Aviso honesto (central fora / fonte instável) ----
        if (fonte != "ok") item {
            ZarkAviso(
                when (fonte) {
                    "offline" -> "Sem conexão com a central." + (horaRecebida?.let { " Última atualização às $it: placares e minutos podem estar desatualizados." } ?: "")
                    "sem-dados" -> "Os jogos ainda não chegaram da fonte. Tente em instantes."
                    "direto" -> "Central de jogos indisponível agora: mostrando os jogos direto da fonte."
                    else -> "A fonte dos placares está instável: alguns podem estar atrasados."
                },
                Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth(),
            )
        }
        // ---- Destaques (carrossel com indicador de página) ----
        if (destaques.isNotEmpty() && filtro != Filtro.LIGAS && busca.isBlank()) item {
            val estado = rememberLazyListState()
            val pagina by remember { derivedStateOf { estado.firstVisibleItemIndex } }
            BoxWithConstraints(Modifier.padding(top = 14.dp)) {
                val largura = maxWidth - 32.dp
                Column {
                    LazyRow(state = estado, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(destaques, key = { "d" + it.id }) { j -> Destaque(j, temCanal(j), j.id in lembrados, offline, horaRecebida, Modifier.width(largura), { onLembrar(j) }) { onAbrir(j) } }
                    }
                    if (destaques.size > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                        destaques.indices.forEach { i ->
                            Box(Modifier.padding(horizontal = 3.dp).height(5.dp).width(if (i == pagina) 16.dp else 5.dp).clip(CircleShape).background(if (i == pagina) C.Vermelho else C.Texto3))
                        }
                    }
                }
            }
        }
        // ---- Lista por campeonato ----
        when {
            todos == null -> item { Text("Carregando jogos…", color = C.Texto2, fontSize = 14.sp, modifier = Modifier.padding(24.dp)) }
            lista.isEmpty() -> item { Text(if (busca.isNotBlank()) "Nenhum jogo com \"$busca\"." else "Nenhum jogo aqui.", color = C.Texto2, fontSize = 14.sp, modifier = Modifier.padding(24.dp)) }
            else -> {
                item {
                    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (dia == null) "Jogos de hoje" else "Jogos de ${dia.takeLast(2)}/${dia.substring(5, 7)}", color = C.Texto, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("  ${lista.size}", color = C.Texto2, fontSize = 15.sp)
                    }
                }
                lista.groupBy { it.liga }.forEach { (nomeLiga, doLiga) ->
                    item(key = "liga-$nomeLiga") {
                        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            LigaSimbolo(doLiga.first().ligaLogo, nomeLiga, 18)
                            Spacer(Modifier.width(8.dp))
                            Text(nomeLiga, color = C.Texto2, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    items(doLiga, key = { it.id }) { j ->
                        CartaoCentral(j, temCanal(j), j.id in lembrados, offline, onLembrar = { onLembrar(j) }, onAbrir = { onAbrir(j) })
                    }
                }
            }
        }
    }
}

/**
 * Destaque: fundo de estádio desenhado, campeonato com símbolo, escudos grandes, placar ou contagem regressiva no
 * centro, indicador de transmissão e o botão certo para o momento do jogo.
 */
@Composable
private fun Destaque(j: ZarkJogos.Jogo, temCanal: Boolean, lembrado: Boolean, offline: Boolean, horaRecebida: String?, modifier: Modifier, onLembrar: () -> Unit, onClick: () -> Unit) {
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (j.estado == "pre") LaunchedEffect(j.id) { while (true) { delay(1_000); agora = System.currentTimeMillis() } }
    Box(modifier.height(220.dp).clip(ZarkCanto.grande).clickable(onClick = onClick)) {
        FundoEstadio(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LigaSimbolo(j.ligaLogo, j.liga, 18)
                Spacer(Modifier.width(6.dp))
                Text(j.liga, color = C.Texto, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                when {
                    j.estado == "in" && !offline -> ZarkSelo("AO VIVO")
                    j.estado == "in" -> ZarkSelo("ÀS ${horaRecebida ?: "--:--"}", C.Superficie2)
                }
            }
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                TimeDestaque(j.casa, Modifier.weight(1f))
                Column(Modifier.width(128.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (j.estado == "pre") {
                        Text("${diaDoJogo(j.inicio)} · ${horaJogo(j.inicio)}", color = C.Texto2, fontSize = 12.sp, maxLines = 1)
                        val falta = ((j.inicio - agora).coerceAtLeast(0) / 1000)
                        if (falta in 1..(48 * 3600)) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Bloco("%02d".format(falta / 3600)); Text(":", color = C.Texto2, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 2.dp))
                            Bloco("%02d".format(falta % 3600 / 60)); Text(":", color = C.Texto2, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 2.dp))
                            Bloco("%02d".format(falta % 60))
                        }
                    } else {
                        Text("${j.casa.placar ?: "-"}  –  ${j.fora.placar ?: "-"}", color = C.Texto, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            if (j.estado == "in") (if (offline) "${j.relogio.ifBlank { "ao vivo" }} (às ${horaRecebida ?: "--:--"})" else statusAoVivo(j)) else statusFinal(j),
                            color = if (j.estado == "in" && !offline) C.Vermelho else C.Texto2, fontSize = 12.sp, maxLines = 1,
                        )
                    }
                }
                TimeDestaque(j.fora, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IndicadorTransmissao(temCanal, j.estado)
                Spacer(Modifier.weight(1f))
                val pertoDoJogo = j.inicio - agora < 30 * 60_000
                when {
                    j.estado == "in" && temCanal -> ZarkBotao("Assistir agora", icone = AppIcons.Play, onClick = onClick)
                    j.estado == "pre" && temCanal && pertoDoJogo -> ZarkBotao("Assistir pré-jogo", icone = AppIcons.Play, onClick = onClick)
                    j.estado == "pre" -> ZarkBotao(if (lembrado) "Lembrete ativo" else "Lembrar", principal = !lembrado, icone = AppIcons.Bell, onClick = onLembrar)
                    else -> ZarkBotao("Ver detalhes", principal = false, onClick = onClick)
                }
            }
        }
    }
}

@Composable
private fun Bloco(t: String) {
    Text(t, color = C.Texto, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(C.Vermelho).padding(horizontal = 6.dp, vertical = 2.dp))
}

@Composable
private fun TimeDestaque(t: ZarkJogos.Time, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Escudo(t.logo, t.nome, 56)
        Spacer(Modifier.height(6.dp))
        Text(t.nome, color = C.Texto, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** "● Transmissão confirmada" (verde) ou "Sem transmissão ainda" (cinza). Some depois do jogo. */
@Composable
private fun IndicadorTransmissao(temCanal: Boolean, estado: String) {
    if (estado == "post") return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (temCanal) C.Sucesso else C.Texto3))
        Spacer(Modifier.width(6.dp))
        Text(if (temCanal) "Transmissão confirmada" else "Sem transmissão ainda", color = if (temCanal) C.Sucesso else C.Texto2, fontSize = 11.sp, maxLines = 1)
    }
}

/**
 * Cartão compacto, sem borda pesada: horário/status numa coluna fixa à esquerda, escudos e times no meio com o
 * placar alinhado, sininho (jogos que vão começar) e ícone de TV quando a transmissão está confirmada.
 * Só o jogo ao vivo ganha um contorno vermelho fino (e nunca quando os dados estão desatualizados).
 */
@Composable
private fun CartaoCentral(j: ZarkJogos.Jogo, temCanal: Boolean, lembrado: Boolean, offline: Boolean, onLembrar: () -> Unit, onAbrir: () -> Unit) {
    val vivo = j.estado == "in"
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().clip(ZarkCanto.medio).background(C.Superficie)
            .then(if (vivo && !offline) Modifier.border(1.dp, C.Vermelho.copy(alpha = 0.45f), ZarkCanto.medio) else Modifier)
            .clickable(onClick = onAbrir).padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(58.dp)) {
            when (j.estado) {
                "pre" -> {
                    Text(if (j.codigo.contains("POSTPONED", true)) "Adiado" else horaJogo(j.inicio), color = C.Texto, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (diaDoJogo(j.inicio) != "Hoje") Text(diaDoJogo(j.inicio), color = C.Texto3, fontSize = 10.sp, maxLines = 1)
                }
                "in" -> {
                    Text(if (offline) j.relogio.ifBlank { "Vivo" } else statusCurto(j), color = if (offline) C.Texto2 else C.Vermelho, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (offline) Text("atrasado", color = C.Alerta, fontSize = 10.sp, maxLines = 1)
                }
                else -> Text(if (j.codigo.contains("PEN", true)) "Fim (pên.)" else if (j.codigo.contains("AET", true)) "Fim (pror.)" else "Fim", color = C.Texto3, fontSize = 12.sp, maxLines = 1)
            }
        }
        Box(Modifier.width(1.dp).height(36.dp).background(C.Borda))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            LinhaTime(j.casa, j.estado != "pre", vencedor(j, true))
            Spacer(Modifier.height(6.dp))
            LinhaTime(j.fora, j.estado != "pre", vencedor(j, false))
        }
        Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (j.estado == "pre") Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (lembrado) C.VermelhoSuave else Color.Transparent).clickable(onClick = onLembrar),
                contentAlignment = Alignment.Center,
            ) { AppIcon(AppIcons.Bell, tint = if (lembrado) C.Vermelho else C.Texto2, size = 18.dp) }
            if (temCanal && j.estado != "post") AppIcon(AppIcons.Tv, tint = C.Sucesso, size = 15.dp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** null = empate/sem resultado; true/false = este lado venceu ou perdeu (o perdedor fica mais apagado). */
private fun vencedor(j: ZarkJogos.Jogo, casa: Boolean): Boolean? {
    if (j.estado != "post") return null
    val a = j.casa.placar?.toIntOrNull() ?: return null
    val b = j.fora.placar?.toIntOrNull() ?: return null
    if (a == b) return null
    return if (casa) a > b else b > a
}

private fun statusCurto(j: ZarkJogos.Jogo): String = when {
    j.codigo.contains("HALFTIME", true) -> "Interv."
    j.codigo.contains("SHOOTOUT", true) -> "Pênaltis"
    j.codigo.contains("EXTRA", true) -> "Pror. " + j.relogio
    j.codigo.contains("SUSPENDED", true) || j.codigo.contains("DELAYED", true) -> "Parado"
    j.relogio.isNotBlank() -> j.relogio
    else -> "Ao vivo"
}

@Composable
private fun LinhaTime(t: ZarkJogos.Time, comPlacar: Boolean, venceu: Boolean?) {
    val cor = if (venceu == false) C.Texto2 else C.Texto
    Row(verticalAlignment = Alignment.CenterVertically) {
        Escudo(t.logo, t.nome, 22)
        Spacer(Modifier.width(10.dp))
        Text(t.nome, color = cor, fontSize = 15.sp, fontWeight = if (venceu == true) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (comPlacar) Text(t.placar ?: "-", color = cor, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.width(26.dp))
    }
}

internal fun horaJogo(ms: Long) = java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(ms))
private fun semana(data: String) = runCatching {
    val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(data)!!
    java.text.SimpleDateFormat("EEE", java.util.Locale("pt", "BR")).format(d).take(3).replaceFirstChar { it.uppercase() }
}.getOrDefault("")
private fun amanhaLocal() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() + 86_400_000L))
