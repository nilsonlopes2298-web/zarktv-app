package io.github.axon07.channelbox.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.axon07.channelbox.data.VodEntity
import io.github.axon07.channelbox.data.VodKind
import io.github.axon07.channelbox.data.ZarkJogos

/**
 * Onde o cliente estava na Início da TV: ao voltar de um filme/série, a lista volta para a mesma fileira e o foco
 * para o mesmo cartão (a tela é recriada ao abrir o conteúdo, então isso fica guardado fora dela).
 */
internal object PosicaoInicioTv {
    var indice = 0
    var deslocamento = 0
    var ultimoFoco: String? = null
}

/**
 * ZarkTV na TV — Início própria para controle remoto (não é a do celular ampliada):
 * banner horizontal grande com Assistir/Minha lista, e fileiras: Continuar assistindo (progresso real), Jogos em
 * destaque, Minha lista, Em alta, Lançamentos, Séries e os banners do painel. Foco: borda branca + leve aumento.
 * Fileiras vazias não aparecem.
 */
@Composable
internal fun InicioTv(
    vm: TvViewModel,
    banners: List<io.github.axon07.channelbox.data.ZarkBanner>,
    onOpen: (VodEntity) -> Unit,
    onAbrirJogo: (ZarkJogos.Jogo) -> Unit,
) {
    val destaques by remember { vm.vodDestaquesWeb() }.collectAsState(initial = emptyList())
    val continuar by remember { vm.vodContinuar() }.collectAsState(initial = emptyList())
    val progresso by vm.vodProgress.collectAsState()
    val filmes by remember { vm.vodTop(VodKind.MOVIE, null, 24) }.collectAsState(initial = emptyList())
    val series by remember { vm.vodTop(VodKind.SERIES, null, 24) }.collectAsState(initial = emptyList())
    val minhaF by remember { vm.vodTop(VodKind.MOVIE, VOD_FAVORITOS, 30) }.collectAsState(initial = emptyList())
    val minhaS by remember { vm.vodTop(VodKind.SERIES, VOD_FAVORITOS, 30) }.collectAsState(initial = emptyList())
    val alta by remember { vm.vodTop10(null) }.collectAsState(initial = emptyList())
    var jogos by remember { mutableStateOf<List<ZarkJogos.Jogo>>(emptyList()) }
    LaunchedEffect(Unit) { jogos = runCatching { ZarkJogos.hoje(vm.zarkHttp) }.getOrDefault(emptyList()).filter { it.estado != "post" }.sortedByDescending { if (it.estado == "in") 1_000 + it.relevancia else it.relevancia }.take(12) }

    val heroi = destaques.firstOrNull()?.first
    val ano = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    val usados = setOfNotNull(heroi?.id)
    val lancamentos = filmes.filter { (it.year?.toIntOrNull() ?: 0) >= ano - 1 && it.id !in usados }
    val minha = minhaS + minhaF
    val aoVivo = jogos.any { it.estado == "in" }

    val estado = remember { LazyListState(PosicaoInicioTv.indice, PosicaoInicioTv.deslocamento) }
    DisposableEffect(Unit) { onDispose { PosicaoInicioTv.indice = estado.firstVisibleItemIndex; PosicaoInicioTv.deslocamento = estado.firstVisibleItemScrollOffset } }
    val focoVolta = remember { FocusRequester() }
    val focoHeroi = remember { FocusRequester() }
    LaunchedEffect(heroi?.id) {
        kotlinx.coroutines.delay(120)
        runCatching { if (PosicaoInicioTv.ultimoFoco != null) focoVolta.requestFocus() else focoHeroi.requestFocus() }
    }
    fun mod(id: String) = if (id == PosicaoInicioTv.ultimoFoco) Modifier.focusRequester(focoVolta) else Modifier

    LazyColumn(Modifier.fillMaxSize().background(ZarkCores.Fundo), state = estado, contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // O banner existe desde o primeiro quadro (vazio enquanto carrega): a lista não "pula" quando ele chega.
        item(key = "heroi") {
            if (heroi != null) HeroiTv(vm, heroi, destaques.first().second, focoHeroi) { onOpen(heroi) }
            else Box(Modifier.fillMaxWidth().height(300.dp)) { FundoCinemaLocal(Modifier.fillMaxSize()) }
        }
        // Com jogo ao vivo, os jogos sobem para logo depois do banner; sem jogo ao vivo, o entretenimento vem antes.
        val fileiraJogos: (androidx.compose.foundation.lazy.LazyListScope) -> Unit = { escopo ->
            if (jogos.isNotEmpty()) escopo.item(key = "jogos") {
                FileiraTv(if (aoVivo) "Jogos ao vivo e de hoje" else "Jogos em destaque") {
                    items(jogos, key = { "j" + it.id }) { j -> CartaoJogoTv(j, mod("j" + j.id)) { PosicaoInicioTv.ultimoFoco = "j" + j.id; onAbrirJogo(j) } }
                }
            }
        }
        if (aoVivo) fileiraJogos(this)
        if (continuar.isNotEmpty()) item(key = "continuar") {
            FileiraTv("Continuar assistindo") {
                items(continuar, key = { "c" + it.id }) { v ->
                    val p = progresso.values.filter { it.id == v.id || it.showId == v.id }.maxByOrNull { it.updated }
                    val frac = if (p != null && p.duration > 0) (p.position.toFloat() / p.duration).coerceIn(0f, 1f) else null
                    CapaTv(v, frac, mod("c" + v.id)) { PosicaoInicioTv.ultimoFoco = "c" + v.id; onOpen(v) }
                }
            }
        }
        if (!aoVivo) fileiraJogos(this)
        if (minha.isNotEmpty()) item(key = "minha") { FileiraTv("Minha lista") { items(minha, key = { "m" + it.id }) { v -> CapaTv(v, null, mod("m" + v.id)) { PosicaoInicioTv.ultimoFoco = "m" + v.id; onOpen(v) } } } }
        if (alta.isNotEmpty()) item(key = "alta") { FileiraTv("Em alta e mais bem avaliados") { items(alta, key = { "a" + it.id }) { v -> CapaTv(v, null, mod("a" + v.id)) { PosicaoInicioTv.ultimoFoco = "a" + v.id; onOpen(v) } } } }
        if (lancamentos.isNotEmpty()) item(key = "lanc") { FileiraTv("Lançamentos") { items(lancamentos, key = { "l" + it.id }) { v -> CapaTv(v, null, mod("l" + v.id)) { PosicaoInicioTv.ultimoFoco = "l" + v.id; onOpen(v) } } } }
        if (series.isNotEmpty()) item(key = "series") { FileiraTv("Séries") { items(series, key = { "s" + it.id }) { v -> CapaTv(v, null, mod("s" + v.id)) { PosicaoInicioTv.ultimoFoco = "s" + v.id; onOpen(v) } } } }
        if (banners.isNotEmpty()) item(key = "banners") {
            // Banners do painel (espaços pagos) continuam aparecendo, agora como uma fileira própria.
            val uri = androidx.compose.ui.platform.LocalUriHandler.current
            FileiraTv("Destaques ZarkTV") {
                items(banners.size) { i ->
                    val b = banners[i]
                    FocoTv(Modifier.width(360.dp).aspectRatio(16f / 9f), { b.link?.let { runCatching { uri.openUri(it) } } }) {
                        AsyncImage(b.imagem, b.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroiTv(vm: TvViewModel, v: VodEntity, rotulo: String, foco: FocusRequester, onAssistir: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var fundo by remember(v.id) { mutableStateOf<String?>(null) }
    var sinopse by remember(v.id) { mutableStateOf(v.plot) }
    LaunchedEffect(v.id) { runCatching { vm.zarkFicha(v) }.getOrNull()?.let { f -> fundo = f.fundo; if (sinopse.isNullOrBlank()) sinopse = f.sinopse } }
    var fav by remember(v.id) { mutableStateOf(io.github.axon07.channelbox.data.ZarkPrefs.favoritos(ctx).contains(v.id)) }
    Box(Modifier.fillMaxWidth().height(300.dp)) {
        FundoCinemaLocal(Modifier.fillMaxSize())
        AsyncImage(fundo ?: v.poster, v.title, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to ZarkCores.Fundo, 0.45f to ZarkCores.Fundo.copy(alpha = 0.75f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to ZarkCores.Fundo)))
        Column(Modifier.align(Alignment.CenterStart).padding(start = 48.dp).widthIn(max = 460.dp)) {
            if (rotulo.isNotBlank()) ZarkSelo(rotulo.uppercase(), ZarkCores.Superficie2)
            Text(v.title, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 40.sp, modifier = Modifier.padding(top = 10.dp))
            val meta = listOfNotNull(v.year?.takeIf { it.length == 4 }, if (v.kind == VodKind.SERIES) "Série" else "Filme",
                v.rating?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in 0.1..10.0 }?.let { "★ " + String.format(java.util.Locale.US, "%.1f", it) }).joinToString(" · ")
            Text(meta, color = ZarkCores.Texto2, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            sinopse?.takeIf { it.isNotBlank() }?.let { Text(it, color = ZarkCores.Texto2, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)) }
            Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ZarkBotao("Assistir", Modifier.focusRequester(foco), icone = AppIcons.Play, tv = true, onClick = onAssistir)
                ZarkBotao(if (fav) "Na minha lista" else "Minha lista", principal = false, icone = if (fav) AppIcons.EstrelaCheia else AppIcons.Estrela, tv = true) { fav = vm.zarkFavoritar(v) }
            }
        }
    }
}

@Composable
private fun FileiraTv(titulo: String, conteudo: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column {
        Text(titulo, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 48.dp, bottom = 10.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), content = conteudo)
    }
}

/** Cartão focável da TV: com foco cresce um pouco e ganha borda branca (visível de longe). */
@Composable
private fun FocoTv(modifier: Modifier, onClick: () -> Unit, conteudo: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    var foco by remember { mutableStateOf(false) }
    val escala by animateFloatAsState(if (foco) ZarkLeve.escala(1.07f) else 1f, label = "focoTv")
    Box(
        modifier.graphicsLayer { scaleX = escala; scaleY = escala }
            .clip(ZarkCanto.medio)
            .border(if (foco) 3.dp else 0.dp, if (foco) ZarkCores.Foco else Color.Transparent, ZarkCanto.medio)
            .onFocusChanged { foco = it.isFocused }
            .clickable(onClick = onClick),
    ) { conteudo() }
}

@Composable
private fun CapaTv(v: VodEntity, progresso: Float?, modifier: Modifier, onClick: () -> Unit) {
    Column(Modifier.width(118.dp)) {
        FocoTv(modifier.fillMaxWidth().aspectRatio(2f / 3f), onClick) {
            var falhou by remember(v.poster) { mutableStateOf(v.poster.isNullOrBlank()) }
            if (falhou) CapaGerada(v.title, Modifier.fillMaxSize())
            else CapaLeve(v.poster, v.title, Modifier.fillMaxSize()) { falhou = true }
            if (progresso != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
                Box(Modifier.fillMaxWidth(progresso).fillMaxHeight().background(ZarkCores.Vermelho))
            }
        }
        Text(v.title, color = ZarkCores.Texto, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun CartaoJogoTv(j: ZarkJogos.Jogo, modifier: Modifier, onClick: () -> Unit) {
    FocoTv(modifier.width(300.dp).height(150.dp), onClick) {
        FundoEstadio(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LigaSimbolo(j.ligaLogo, j.liga, 16); Spacer(Modifier.width(6.dp))
                Text(j.liga, color = ZarkCores.Texto2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (j.estado == "in") ZarkSelo("AO VIVO")
            }
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Escudo(j.casa.logo, j.casa.nome, 44)
                    Text(j.casa.nome, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
                Text(if (j.estado == "pre") horaJogo(j.inicio) else "${j.casa.placar ?: "-"} – ${j.fora.placar ?: "-"}", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Escudo(j.fora.logo, j.fora.nome, 44)
                    Text(j.fora.nome, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
