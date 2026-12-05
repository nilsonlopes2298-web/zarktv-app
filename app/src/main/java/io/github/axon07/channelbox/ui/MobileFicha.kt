package io.github.axon07.channelbox.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.github.axon07.channelbox.data.VodEntity
import io.github.axon07.channelbox.data.VodKind
import io.github.axon07.channelbox.data.VodProgressEntity
import io.github.axon07.channelbox.data.ZarkInfo
import io.github.axon07.channelbox.data.ZarkPrefs

// ZarkTV Mobile: ficha de filme e de série no jeito da UniTV Mobile (mapeada no tablet):
// vídeo largo fixo no topo que toca ali mesmo (botão de tela cheia), embaixo título, nota,
// infos, sinopse, temporadas/episódios, ações e "Você também pode gostar" em grade.

private val Vermelho = Color(0xFFE50914)
private val Fundo = Color(0xFF141415)
private val Elevado = Color(0xFF232325)
private val T1 = Color(0xFFEDEDED)
private val T2 = Color(0xFFA1A1A6)
private val T3 = Color(0xFF85858B)
private val Laranja = Color(0xFFFF9800)

/** Vídeo do topo. Parado: imagem + play. Tocando: janela transparente (o TvApp desenha o vídeo atrás). */
@Composable
private fun VideoTopo(b: VodBrowser, exo: androidx.media3.exoplayer.ExoPlayer, imagem: String?, titulo: String, onVoltar: () -> Unit, onTransmitir: () -> Unit, onTocar: () -> Unit) {
    val tocando = b.previewId != null
    DisposableEffect(Unit) { onDispose { b.previewRect = null } }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .background(if (tocando) Color.Transparent else Color.Black)
            .then(if (tocando) Modifier.onGloballyPositioned { b.previewRect = it.boundsInRoot() } else Modifier)
            .clickable { if (!tocando) onTocar() }
    ) {
        if (!tocando) {
            AsyncImage(imagem, titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color(0x55000000)))
            Box(
                Modifier.align(Alignment.Center).size(56.dp).clip(CircleShape).background(Color(0x66000000)),
                contentAlignment = Alignment.Center,
            ) { AppIcon(AppIcons.Play, tint = Color.White, size = 30.dp) }
        }
        Box(
            Modifier.align(Alignment.TopStart).padding(8.dp).size(40.dp).clip(CircleShape).clickable(onClick = onVoltar),
            contentAlignment = Alignment.Center,
        ) { AppIcon(AppIcons.Voltar, tint = Color.White, size = 22.dp) }
        // Transmitir para a TV (DLNA) ou espelhar a tela.
        Box(
            Modifier.align(Alignment.TopEnd).padding(8.dp).size(40.dp).clip(CircleShape).clickable(onClick = onTransmitir),
            contentAlignment = Alignment.Center,
        ) { AppIcon(AppIcons.Transmitir, tint = Color.White, size = 20.dp) }
        if (tocando) MiniControles(exo) { b.acaoTelaCheia?.invoke() }
    }
}

/** Controles da janelinha (como o YouTube): toque mostra; play/pausa, barra de tempo, mudo e tela cheia. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.MiniControles(exo: androidx.media3.exoplayer.ExoPlayer, onTelaCheia: () -> Unit) {
    var mostrar by remember { mutableStateOf(true) }
    var toque by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var pos by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var dur by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var tocando by remember { mutableStateOf(exo.playWhenReady) }
    var mudo by remember { mutableStateOf(exo.volume == 0f) }
    LaunchedEffect(Unit) {
        while (true) {
            pos = exo.currentPosition; dur = exo.duration.takeIf { it > 0 } ?: 0L; tocando = exo.playWhenReady
            kotlinx.coroutines.delay(500)
        }
    }
    LaunchedEffect(mostrar, toque) { if (mostrar) { kotlinx.coroutines.delay(3500); mostrar = false } }
    Box(Modifier.matchParentSize().clickable { mostrar = !mostrar; toque++ })
    if (!mostrar) return
    Box(Modifier.matchParentSize().background(Color(0x55000000)))
    Box(
        Modifier.align(Alignment.Center).size(52.dp).clip(CircleShape).background(Color(0x66000000))
            .clickable { exo.playWhenReady = !exo.playWhenReady; tocando = exo.playWhenReady; toque++ },
        contentAlignment = Alignment.Center,
    ) {
        if (tocando) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(width = 5.dp, height = 20.dp).background(Color.White)); Box(Modifier.size(width = 5.dp, height = 20.dp).background(Color.White))
        } else AppIcon(AppIcons.Play, tint = Color.White, size = 26.dp)
    }
    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        fun h(ms: Long): String { val t = ms / 1000; return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t % 3600 / 60, t % 60) else "%02d:%02d".format(t / 60, t % 60) }
        Text(h(pos), color = Color.White, fontSize = 11.sp)
        var w by remember { androidx.compose.runtime.mutableIntStateOf(1) }
        Box(
            Modifier.weight(1f).height(24.dp).padding(horizontal = 8.dp).onSizeChanged { w = it.width.coerceAtLeast(1) }
                .pointerInput(dur) { detectTapGestures { o -> if (dur > 0) { exo.seekTo((o.x / w * dur).toLong()); toque++ } } },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x44FFFFFF)))
            Box(Modifier.fillMaxWidth(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f).height(3.dp).background(Vermelho))
        }
        Text(h(dur), color = Color.White, fontSize = 11.sp)
        Box(Modifier.size(36.dp).clip(CircleShape).clickable { exo.volume = if (mudo) 1f else 0f; mudo = !mudo; toque++ }, contentAlignment = Alignment.Center) {
            AppIcon(if (mudo) AppIcons.Mudo else AppIcons.Som, tint = Color.White, size = 18.dp)
        }
        Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onTelaCheia), contentAlignment = Alignment.Center) {
            AppIcon(AppIcons.TelaCheia, tint = Color.White, size = 18.dp)
        }
    }
}

/** Título com a nota em laranja, linha de infos, sinopse com "Mais", direção e elenco. */
@Composable
private fun CabecalhoCel(titulo: String, ficha: ZarkInfo?, plot: String?, rating: String?, year: String?) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(titulo, color = T1, fontSize = 20.sp, fontWeight = FontWeight.Medium, lineHeight = 26.sp, modifier = Modifier.weight(1f, fill = false))
        val nota = (ficha?.nota ?: rating)?.toDoubleOrNull()?.takeIf { it > 0 }
        if (nota != null) {
            Spacer(Modifier.width(8.dp))
            Text(String.format(java.util.Locale.US, "%.1f", nota), color = Laranja, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
    val infos = listOfNotNull((ficha?.data ?: year)?.take(4)?.takeIf { it.isNotBlank() }, ficha?.genero?.takeIf { it.isNotBlank() }, ficha?.duracao?.takeIf { it.isNotBlank() })
    if (infos.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text(infos.joinToString(" | "), color = T2, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val sinopse = (ficha?.sinopse ?: plot)?.takeIf { it.isNotBlank() }
    if (sinopse != null) {
        var aberta by remember(titulo) { mutableStateOf(false) }
        Spacer(Modifier.height(12.dp))
        Text(sinopse, color = T1, fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (aberta) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
        if (!aberta && sinopse.length > 140) Text("Mais", color = Vermelho, fontSize = 13.sp, modifier = Modifier.clickable { aberta = true }.padding(vertical = 4.dp))
    }
    ficha?.diretor?.takeIf { it.isNotBlank() }?.let { Spacer(Modifier.height(8.dp)); Text("Direção: $it", color = T2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    ficha?.elenco?.takeIf { it.isNotBlank() }?.let { Spacer(Modifier.height(4.dp)); Text("Elenco: $it", color = T2, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

/** Baixar · Partilhar · Favoritos (como na UniTV). [baixar] = o arquivo que vai ser baixado (filme ou episódio). */
@Composable
private fun AcoesCel(vm: TvViewModel, item: VodEntity, baixar: VodEntity?) {
    val ctx = LocalContext.current
    var fav by remember(item.id) { mutableStateOf(ZarkPrefs.ehFavorito(ctx, item.id)) }
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        AcaoCel(AppIcons.Download, "Baixar", Modifier.weight(1f)) {
            val alvo = baixar ?: item
            val titulo = if (alvo.id != item.id) "${item.title} T${alvo.season}E${alvo.episode}" else item.title
            vm.zarkBaixar(alvo, titulo, item.poster)
        }
        AcaoCel(AppIcons.Partilhar, "Partilhar", Modifier.weight(1f)) {
            runCatching {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "Assista \"${item.title}\" no ZarkTV: https://tv.zarktvqx.cfd"), "Partilhar").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        AcaoCel(if (fav) AppIcons.EstrelaCheia else AppIcons.Estrela, "Favoritos", Modifier.weight(1f), if (fav) Vermelho else T1) { fav = vm.zarkFavoritar(item) }
    }
}

@Composable
private fun AcaoCel(icone: androidx.compose.ui.graphics.vector.ImageVector, nome: String, modifier: Modifier, cor: Color = T1, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppIcon(icone, tint = cor, size = 22.dp)
        Spacer(Modifier.height(6.dp))
        Text(nome, color = T2, fontSize = 12.sp)
    }
}

/** "Você também pode gostar": grade de 3 capas, com a nota no canto, do mesmo gênero do título aberto. */
@Composable
private fun ParecidosCel(vm: TvViewModel, atual: VodEntity, onOpen: (VodEntity) -> Unit) {
    var parecidos by remember(atual.id) { mutableStateOf<List<VodEntity>>(emptyList()) }
    LaunchedEffect(atual.id) {
        val pool = runCatching { vm.vodTop(atual.kind, atual.category, 20).first() }.getOrDefault(emptyList())
            .filter { it.id != atual.id && it.title != atual.title }
        // Mostra logo os da mesma categoria; depois refina pelo gênero (ficha do servidor, com cache).
        parecidos = pool.take(9)
        fun generos(t: String?) = t.orEmpty().lowercase().split(',', '/', '&', '|').map { it.trim() }.filter { it.length > 2 }.toSet()
        val meus = generos(runCatching { vm.zarkFicha(atual) }.getOrNull()?.genero)
        if (meus.isEmpty()) return@LaunchedEffect
        val infantis = setOf("animação", "animacao", "família", "familia", "kids", "infantil", "animation", "family")
        val souInfantil = meus.any { it in infantis }
        val candidatos = pool.take(if (io.github.axon07.channelbox.ui.ZarkLeve.ativo) 12 else 24)
        val sem = kotlinx.coroutines.sync.Semaphore(3)
        val pontuados = kotlinx.coroutines.coroutineScope {
            candidatos.map { c ->
                async {
                    sem.withPermit {
                        val g = generos(kotlinx.coroutines.withTimeoutOrNull(6000) { runCatching { vm.zarkFicha(c) }.getOrNull() }?.genero)
                        val infantil = g.any { it in infantis }
                        val pontos = if (!souInfantil && infantil) -1 else g.count { it in meus }
                        c to pontos
                    }
                }
            }.awaitAll()
        }
        val mesmos = pontuados.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        val neutros = pontuados.filter { it.second == 0 }.map { it.first }
        parecidos = (mesmos + neutros).take(9)
    }
    if (parecidos.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14EDEDED)))
    Spacer(Modifier.height(16.dp))
    Text("Você também pode gostar", color = T1, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(12.dp))
    // Linhas de 3 com altura própria (sem FlowRow: ele sobrepunha as capas dentro da rolagem).
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        parecidos.chunked(3).forEach { linha ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                linha.forEach { p ->
                    Column(Modifier.weight(1f).clickable { onOpen(p) }) {
                        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Elevado)) {
                            if (!p.poster.isNullOrBlank()) AsyncImage(p.poster, p.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            p.rating?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                                Text(String.format(java.util.Locale.US, "%.1f", it), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.background(Laranja, RoundedCornerShape(bottomEnd = 6.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(p.title, color = T1, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                    }
                }
                repeat(3 - linha.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Ficha do filme (celular). */
@Composable
fun FichaFilmeCel(b: VodBrowser, movie: VodEntity, progress: VodProgressEntity?, vm: TvViewModel, onPlay: (VodEntity, VodEntity?) -> Unit) {
    var ficha by remember(movie.id) { mutableStateOf<ZarkInfo?>(null) }
    LaunchedEffect(movie.id) { ficha = vm.zarkFicha(movie) }
    PararSeForOutro(b, vm, movie.id)
    LaunchedEffect(ficha, movie.id) { b.fundoUrl = null }
    val rol = rememberScrollState()
    LaunchedEffect(movie.id) { rol.scrollTo(0) }
    val voltar = { b.movie = null; b.focusToken++; b.voltarInicio?.invoke(); Unit }
    var transmitir by remember { mutableStateOf(false) }
    if (transmitir) TransmitirDialog(vm, movie.url, movie.title, capa = movie.poster) { transmitir = false }
    Column(Modifier.fillMaxSize()) {
        VideoTopo(b, vm.player.exo, ficha?.fundo ?: movie.poster, movie.title, voltar, { transmitir = true }) { b.acaoPreview?.invoke(movie, null) ?: onPlay(movie, null) }
        Column(Modifier.fillMaxWidth().weight(1f).background(Fundo).verticalScroll(rol).padding(horizontal = 16.dp, vertical = 16.dp)) {
            CabecalhoCel(movie.title, ficha, movie.plot, movie.rating, movie.year)
            AcoesCel(vm, movie, movie)
            ParecidosCel(vm, movie) { b.movie = it }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Ficha da série (celular): temporada em lista que sobe, episódios em quadradinhos. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FichaSerieCel(b: VodBrowser, show: VodEntity, progress: Map<String, VodProgressEntity>, vm: TvViewModel, onPlay: (VodEntity, VodEntity?) -> Unit) {
    PararSeForOutro(b, vm, show.id)
    LaunchedEffect(show.id) {
        if (b.episodes == null) {
            val list = vm.episodes(show)
            b.episodes = list
            val last = list.filter { it.id in progress }.maxByOrNull { progress.getValue(it.id).updated }
            b.season = last?.season ?: list.firstOrNull()?.season
        }
    }
    var ficha by remember(show.id) { mutableStateOf<ZarkInfo?>(null) }
    LaunchedEffect(show.id) { ficha = vm.zarkFicha(show) }
    LaunchedEffect(show.id) { b.fundoUrl = null }
    val episodes = b.episodes
    val seasons = episodes?.map { it.season }?.distinct().orEmpty()
    val inSeason = episodes?.filter { it.season == b.season }.orEmpty()
    val ultimo = episodes?.filter { it.id in progress }?.maxByOrNull { progress.getValue(it.id).updated }
    var listaTemporadas by remember { mutableStateOf(false) }
    val tocar: (VodEntity) -> Unit = { ep -> b.focusId = ep.id; b.acaoPreview?.invoke(ep, show) ?: onPlay(ep, show) }
    val voltar = { b.closeShow(); b.voltarInicio?.invoke(); Unit }
    val rol = rememberScrollState()
    var transmitir by remember { mutableStateOf(false) }
    val epAtual = episodes?.firstOrNull { it.id == b.previewId } ?: ultimo ?: inSeason.firstOrNull()
    if (transmitir) TransmitirDialog(vm, epAtual?.url, show.title + (epAtual?.let { " T${it.season}E${it.episode}" } ?: "")) { transmitir = false }
    Column(Modifier.fillMaxSize()) {
        VideoTopo(b, vm.player.exo, ficha?.fundo ?: show.poster, show.title, voltar, { transmitir = true }) {
            (ultimo ?: inSeason.firstOrNull() ?: episodes?.firstOrNull())?.let(tocar)
        }
        Column(Modifier.fillMaxWidth().weight(1f).background(Fundo).verticalScroll(rol).padding(horizontal = 16.dp, vertical = 16.dp)) {
            CabecalhoCel(show.title, ficha, show.plot, show.rating, show.year)
            Spacer(Modifier.height(16.dp))
            when {
                episodes == null -> Text("Carregando episódios…", color = T2, fontSize = 14.sp)
                episodes.isEmpty() -> Text("Nenhum episódio encontrado", color = T2, fontSize = 14.sp)
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = seasons.size > 1) { listaTemporadas = true }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Temporada ${b.season ?: 1}", color = T1, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            if (seasons.size > 1) Text("  ▾", color = T1, fontSize = 14.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        Text("${inSeason.size} episódios", color = T3, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    // Muitos capítulos (novela): faixas de 10 em 10 (1–10, 11–20…), como na TV.
                    // Grade de 5 por linha que ocupa a largura toda; o atual em vermelho com ▶,
                    // os já vistos com a barrinha cheia e ✓, os começados com a barrinha parcial.
                    val porFaixa = 10
                    val faixas = inSeason.chunked(porFaixa)
                    val alvoFaixa = inSeason.indexOfFirst { it.id == (b.previewId ?: ultimo?.id) }.coerceAtLeast(0) / porFaixa
                    var faixa by remember(b.season, inSeason.size) { mutableStateOf(alvoFaixa) }
                    if (faixas.size > 1) {
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(faixas.size) { k ->
                                val sel = k == faixa
                                val ini = k * porFaixa + 1
                                val fim = minOf((k + 1) * porFaixa, inSeason.size)
                                Text(
                                    if (ini == fim) "$ini" else "$ini–$fim",
                                    color = if (sel) Color.White else T2, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (sel) Elevado else Color.Transparent)
                                        .border(1.dp, if (sel) Color(0x33FFFFFF) else Color(0x1AFFFFFF), RoundedCornerShape(16.dp))
                                        .clickable { faixa = k }.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    val colunas = 6
                    val daFaixa = faixas.getOrNull(faixa).orEmpty()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        daFaixa.chunked(colunas).forEach { linha ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                linha.forEach { ep ->
                                    val atual = ep.id == b.previewId || (b.previewId == null && ep.id == ultimo?.id)
                                    val pr = progress[ep.id]
                                    val frac = pr?.let { if (it.duration > 0) (it.position.toFloat() / it.duration).coerceIn(0f, 1f) else 0f } ?: 0f
                                    val visto = frac >= 0.9f
                                    Box(
                                        Modifier.weight(1f).aspectRatio(1.25f).clip(RoundedCornerShape(6.dp))
                                            .background(if (atual) Vermelho else Elevado)
                                            .clickable { if (ep.id == b.previewId) b.acaoTelaCheia?.invoke() else tocar(ep) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (atual) AppIcon(AppIcons.Play, tint = Color.White, size = 16.dp)
                                        else Text("${if (ep.episode > 0) ep.episode else inSeason.indexOf(ep) + 1}", color = if (visto) T3 else T1, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        if (visto && !atual) Text("✓", color = Vermelho, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 5.dp))
                                        if (frac > 0.02f && !atual) Box(
                                            Modifier.align(Alignment.BottomStart).fillMaxWidth(frac).height(3.dp).background(Vermelho)
                                        )
                                    }
                                }
                                repeat(colunas - linha.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            AcoesCel(vm, show, b.episodes?.firstOrNull { it.id == b.previewId } ?: ultimo ?: inSeason.firstOrNull())
            ParecidosCel(vm, show) { b.closeShow(); b.openShow(it) }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (listaTemporadas) {
        // Lista de temporadas que sobe de baixo, a escolhida em vermelho.
        Dialog(onDismissRequest = { listaTemporadas = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().clickable { listaTemporadas = false }, contentAlignment = Alignment.BottomCenter) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(Color(0xFF232325))
                        .clickable(enabled = false) {}.padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        Text("✕", color = T1, fontSize = 20.sp, modifier = Modifier.align(Alignment.CenterEnd).clickable { listaTemporadas = false }.padding(horizontal = 20.dp, vertical = 4.dp))
                    }
                    seasons.forEach { s ->
                        Text(
                            "Temporada $s", color = if (s == b.season) Vermelho else T1, fontSize = 17.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clickable { b.season = s; listaTemporadas = false }.padding(vertical = 14.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

/** Abriu outro filme/série: para o vídeo do anterior que estava na janelinha. */
@Composable
private fun PararSeForOutro(b: VodBrowser, vm: TvViewModel, id: String) {
    LaunchedEffect(id) {
        if (b.previewId != null && b.previewDono != id) {
            vm.stopVod()
            vm.player.exo.stop()
            b.previewId = null
            b.previewDono = null
        }
    }
}
