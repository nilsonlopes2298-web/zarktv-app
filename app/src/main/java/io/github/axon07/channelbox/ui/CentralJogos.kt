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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.axon07.channelbox.data.ZarkEsportes
import io.github.axon07.channelbox.data.ZarkJogos
import kotlinx.coroutines.delay

// Cores do Design System ZarkTV (ZarkDS.kt).
private val CPreto = ZarkCores.Fundo
private val CSuperficie = ZarkCores.Superficie
private val CSuperficie2 = ZarkCores.Superficie2
private val CBorda = ZarkCores.Borda
private val CVermelho = ZarkCores.Vermelho
private val CTexto = ZarkCores.Texto
private val CTexto2 = ZarkCores.Texto2
private val CVerde = ZarkCores.Sucesso

private enum class Filtro(val rotulo: String, val icone: androidx.compose.ui.graphics.vector.ImageVector) { HOJE("Hoje", AppIcons.Calendario), AMANHA("Amanhã", AppIcons.Calendario), AOVIVO("Ao vivo", AppIcons.AoVivo), FAVORITOS("Favoritos", AppIcons.Estrela), LIGAS("Ligas", AppIcons.Trofeu) }

/**
 * ZarkTV Mobile — Central de Esportes (motor esportivo ligado).
 * Filtros (Hoje, Amanhã, Ao vivo, Favoritos, Ligas) + calendário de 7 dias, busca por time, destaques do dia
 * com contagem regressiva, jogos agrupados por campeonato em cartões compactos (o cartão inteiro abre a
 * partida), placar e minuto ao vivo, selo "Transmissão confirmada" e lembrete direto no cartão.
 * Atualiza a cada 30 s só enquanto a tela está aberta; abre na hora com o que já está guardado.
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
            if (l != null) { jogos = l.jogos; fonte = l.fonte; recebida = l.recebidaEm }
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

/** Parte visual da Central de Esportes (sem carregar nada): usada pelo app e pelas capturas de tela automáticas. */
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

    val todos = jogos
    val lista = todos.orEmpty()
        .filter { filtro != Filtro.AOVIVO || it.estado == "in" }
        .filter { filtro != Filtro.FAVORITOS || favoritos.any { f -> it.casa.nome.contains(f, true) || it.fora.nome.contains(f, true) } }
        .filter { liga == null || it.ligaSlug == liga }
        .filter { busca.isBlank() || it.casa.nome.contains(busca.trim(), true) || it.fora.nome.contains(busca.trim(), true) }
    val destaques = todos.orEmpty().filter { it.estado != "post" }.sortedByDescending { it.relevancia }.take(5)

    LazyColumn(
        Modifier.fillMaxSize().background(CPreto),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // ---- Cabeçalho compacto ----
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(AppIcons.Trofeu, tint = CVermelho, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text("Central de Esportes", color = CTexto, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { buscando = !buscando; if (!buscando) busca = "" }, contentAlignment = Alignment.Center) {
                    AppIcon(if (buscando) AppIcons.Close else AppIcons.Search, tint = CTexto, size = 20.dp)
                }
            }
        }
        if (buscando) item {
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CSuperficie).border(1.dp, CBorda, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (busca.isEmpty()) Text("Buscar time…", color = CTexto2, fontSize = 15.sp)
                BasicTextField(busca, { busca = it.take(40) }, singleLine = true, textStyle = TextStyle(color = CTexto, fontSize = 15.sp), cursorBrush = SolidColor(CVermelho), modifier = Modifier.fillMaxWidth())
            }
        }
        // ---- Filtros ----
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Filtro.values().forEach { f ->
                    val sel = filtro == f
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (sel) CVermelho else CSuperficie)
                            .border(1.dp, if (sel) CVermelho else CBorda, RoundedCornerShape(12.dp))
                            .clickable {
                                filtro = f
                                when (f) {
                                    Filtro.HOJE -> onDia(null)
                                    Filtro.AMANHA -> onDia(calendario.getOrNull(2)?.first ?: amanhaLocal())
                                    else -> Unit
                                }
                                if (f != Filtro.LIGAS) liga = null
                            }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AppIcon(f.icone, tint = if (sel) Color.White else CTexto, size = 20.dp)
                        Spacer(Modifier.height(4.dp))
                        Text(f.rotulo, color = if (sel) Color.White else CTexto, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
        // ---- Calendário horizontal (7 dias) ou campeonatos ----
        if (filtro == Filtro.LIGAS) item {
            val ligas = todos.orEmpty().map { it.ligaSlug to it.liga }.distinct()
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ligas, key = { it.first }) { (id, nome) -> Pilula(nome, liga == id) { liga = if (liga == id) null else id } }
            }
        } else if (calendario.isNotEmpty()) item {
            val estado = rememberLazyListState()
            LazyRow(state = estado, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(calendario.drop(1), key = { it.first }) { (data, qtd, vivo) ->
                    val sel = (dia ?: calendario.getOrNull(1)?.first) == data
                    Column(
                        Modifier.width(54.dp).clip(RoundedCornerShape(10.dp)).background(if (sel) CSuperficie2 else Color.Transparent)
                            .border(1.dp, if (sel) CVermelho else CBorda, RoundedCornerShape(10.dp))
                            .clickable {
                                val novo = if (data == calendario.getOrNull(1)?.first) null else data
                                onDia(novo)
                                filtro = if (novo == null) Filtro.HOJE else if (data == calendario.getOrNull(2)?.first) Filtro.AMANHA else filtro
                            }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(semana(data), color = CTexto2, fontSize = 11.sp)
                        Text(data.takeLast(2), color = CTexto, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(if (vivo > 0) "● $vivo" else "$qtd", color = if (vivo > 0) CVermelho else CTexto2, fontSize = 10.sp)
                    }
                }
            }
        }
        // ---- Aviso honesto quando a central/fonte falha ----
        if (fonte != "ok") item {
            val hora = if (recebida > 0) java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(recebida)) else null
            Text(
                when (fonte) {
                    "offline" -> "Sem conexão com a central agora." + (hora?.let { " Mostrando os dados de $it." } ?: "")
                    "sem-dados" -> "Os jogos ainda não chegaram da fonte. Tente em instantes."
                    else -> "A fonte dos placares está instável: alguns podem estar atrasados."
                },
                color = Color(0xFFFFC857), fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0x22FFC857)).padding(10.dp),
            )
        }
        // ---- Destaques ----
        if (destaques.isNotEmpty() && filtro != Filtro.LIGAS && busca.isBlank()) item {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(destaques, key = { "d" + it.id }) { j -> Destaque(j, temCanal(j)) { onAbrir(j) } }
            }
        }
        // ---- Lista por campeonato ----
        when {
            todos == null -> item { Text("Carregando jogos…", color = CTexto2, fontSize = 14.sp, modifier = Modifier.padding(24.dp)) }
            lista.isEmpty() -> item { Text(if (busca.isNotBlank()) "Nenhum jogo com \"$busca\"." else "Nenhum jogo aqui.", color = CTexto2, fontSize = 14.sp, modifier = Modifier.padding(24.dp)) }
            else -> {
                item {
                    Text(
                        (if (dia == null) "Todos os jogos de hoje" else "Jogos de ${dia!!.takeLast(2)}/${dia!!.substring(5, 7)}") + " (${lista.size})",
                        color = CTexto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 6.dp),
                    )
                }
                lista.groupBy { it.liga }.forEach { (nomeLiga, doLiga) ->
                    item(key = "liga-$nomeLiga") {
                        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            doLiga.first().ligaLogo?.let { AsyncImage(it, null, modifier = Modifier.size(18.dp)) }
                            Spacer(Modifier.width(8.dp))
                            Text(nomeLiga, color = CTexto2, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    items(doLiga, key = { it.id }) { j ->
                        CartaoCentral(j, temCanal(j), j.id in lembrados,
                            onLembrar = { onLembrar(j) },
                            onAbrir = { onAbrir(j) })
                    }
                }
            }
        }
    }
}

@Composable
private fun Pilula(nome: String, sel: Boolean, onClick: () -> Unit) {
    Text(
        nome, color = if (sel) Color.White else CTexto, fontSize = 13.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (sel) CVermelho else CSuperficie)
            .border(1.dp, if (sel) CVermelho else CBorda, RoundedCornerShape(20.dp)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** Destaque do dia: escudos grandes, contagem regressiva em tempo real (local, sem consultar nada), botão. */
@Composable
private fun Destaque(j: ZarkJogos.Jogo, temCanal: Boolean, onClick: () -> Unit) {
    var agora by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(j.id) { while (true) { delay(1_000); agora = System.currentTimeMillis() } }
    Column(
        Modifier.width(300.dp).clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF3A0A0D), CSuperficie)))
            .border(1.dp, Color(0x55E50914), RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            j.ligaLogo?.let { AsyncImage(it, null, modifier = Modifier.size(16.dp)) }
            Spacer(Modifier.width(6.dp))
            Text(j.liga, color = CTexto2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Time(j.casa, Modifier.weight(1f), 54)
            Column(Modifier.width(110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when (j.estado) {
                    "pre" -> {
                        Text("${diaDoJogo(j.inicio)} às ${hora(j.inicio)}", color = CTexto, fontSize = 13.sp, textAlign = TextAlign.Center)
                        val falta = (j.inicio - agora).coerceAtLeast(0) / 1000
                        if (falta in 1..(48 * 3600)) Text(
                            "%02d:%02d:%02d".format(falta / 3600, falta % 3600 / 60, falta % 60),
                            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(6.dp)).background(CVermelho).padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    else -> {
                        Text("${j.casa.placar ?: 0} - ${j.fora.placar ?: 0}", color = CTexto, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text(if (j.estado == "in") statusAoVivo(j) else statusFinal(j), color = if (j.estado == "in") CVermelho else CTexto2, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            Time(j.fora, Modifier.weight(1f), 54)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (temCanal) CVermelho else CSuperficie2).padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(AppIcons.Play, tint = Color.White, size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Text(if (temCanal) (if (j.estado == "in") "Assistir agora" else "Acompanhar jogo") else "Ver detalhes", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Time(t: ZarkJogos.Time, modifier: Modifier, tamanho: Int) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(tamanho.dp), contentAlignment = Alignment.Center) {
            if (t.logo != null) AsyncImage(t.logo, t.nome, modifier = Modifier.size(tamanho.dp))
            else Box(Modifier.size(tamanho.dp).clip(CircleShape).background(CSuperficie2), contentAlignment = Alignment.Center) {
                Text(t.nome.take(1).uppercase(), color = CTexto2, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(t.nome, color = CTexto, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Cartão compacto: o cartão inteiro abre a partida; o sininho marca o lembrete sem abrir. */
@Composable
private fun CartaoCentral(j: ZarkJogos.Jogo, temCanal: Boolean, lembrado: Boolean, onLembrar: () -> Unit, onAbrir: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CSuperficie)
            .border(1.dp, if (j.estado == "in") Color(0x66E50914) else CBorda, RoundedCornerShape(12.dp))
            .clickable(onClick = onAbrir).padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            LinhaTime(j.casa, j.estado != "pre")
            Spacer(Modifier.height(6.dp))
            LinhaTime(j.fora, j.estado != "pre")
        }
        Column(Modifier.width(112.dp), horizontalAlignment = Alignment.End) {
            Text(
                when (j.estado) { "in" -> statusAoVivo(j); "post" -> statusFinal(j); else -> if (j.codigo.contains("POSTPONED", true)) "Adiado" else hora(j.inicio) },
                color = if (j.estado == "in") CVermelho else if (j.estado == "post") CTexto2 else CTexto, fontSize = if (j.estado == "pre") 16.sp else 12.sp,
                fontWeight = if (j.estado == "pre") FontWeight.Bold else FontWeight.Medium, maxLines = 2, textAlign = TextAlign.End,
            )
            if (temCanal && j.estado != "post") Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(CVerde))
                Spacer(Modifier.width(4.dp))
                Text("Transmissão", color = CVerde, fontSize = 11.sp)
            }
        }
        if (j.estado == "pre") Box(
            Modifier.padding(start = 6.dp).size(40.dp).clip(RoundedCornerShape(10.dp)).background(if (lembrado) Color(0x33E50914) else CSuperficie2).clickable(onClick = onLembrar),
            contentAlignment = Alignment.Center,
        ) { AppIcon(AppIcons.Bell, tint = if (lembrado) CVermelho else CTexto, size = 18.dp) }
        else Spacer(Modifier.width(46.dp))
    }
}

@Composable
private fun LinhaTime(t: ZarkJogos.Time, comPlacar: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Escudo; sem imagem (ou enquanto carrega), as iniciais do time num círculo.
        Box(Modifier.size(24.dp).clip(CircleShape).background(if (t.logo == null) CSuperficie2 else Color.Transparent), contentAlignment = Alignment.Center) {
            if (t.logo != null) AsyncImage(t.logo, null, modifier = Modifier.size(24.dp))
            else Text(t.nome.take(1).uppercase(), color = CTexto2, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))
        Text(t.nome, color = CTexto, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (comPlacar) Text(t.placar ?: "-", color = CTexto, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

private fun hora(ms: Long) = java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(ms))
private fun semana(data: String) = runCatching {
    val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(data)!!
    java.text.SimpleDateFormat("EEE", java.util.Locale("pt", "BR")).format(d).take(3).replaceFirstChar { it.uppercase() }
}.getOrDefault("")
private fun amanhaLocal() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() + 86_400_000L))
