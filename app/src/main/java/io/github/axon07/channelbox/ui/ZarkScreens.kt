package io.github.axon07.channelbox.ui

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import io.github.axon07.channelbox.data.Playlist
import io.github.axon07.channelbox.data.RefreshState
import io.github.axon07.channelbox.data.SourceType
import io.github.axon07.channelbox.data.ZarkConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Fundo escuro com brilho vermelho, igual ao webplay. */
@Composable
fun ZarkFundo(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A))
            .background(Brush.radialGradient(listOf(Color(0x66E50914), Color.Transparent), radius = 1400f)),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** "▶ ZarkTV" grande e inclinado, como no webplay. */
@Composable
fun ZarkMarca(tamanho: Int = 34) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
        // Mesma marca do cabeçalho do app: triângulo cheio + "Zark" branco e "TV"/"Play" vermelho, inclinados.
        AppIcon(AppIcons.Play, tint = ZarkCores.Vermelho, size = (tamanho * 0.8f).dp)
        Spacer(Modifier.width(4.dp))
        Text("Zark", color = Color.White, fontSize = tamanho.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
        Text(ZarkAnimacao.nomeParte2, color = ZarkCores.Vermelho, fontSize = tamanho.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
    }
}

/**
 * Entrada do ZarkTV igual ao webplay: usuário, senha (com olho), "Lembrar de mim",
 * servidor automático (testa todos os servidores do painel) ou escolhido à mão, Entrar e Ver planos.
 * Depois de entrar mostra "Carregando conteúdo".
 */
@Composable
fun ZarkLoginScreen(
    vm: TvViewModel,
    refreshState: RefreshState,
    onAdvanced: () -> Unit,
    onDone: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lembrado = remember { ZarkConfig.lembrado(context) }
    var servers by remember { mutableStateOf(ZarkConfig.cached(context)) }
    LaunchedEffect(Unit) { servers = ZarkConfig.servers(context, vm.zarkHttp) }
    var user by rememberSaveable { mutableStateOf(lembrado.second) }
    var pass by rememberSaveable { mutableStateOf(lembrado.third) }
    var lembrar by rememberSaveable { mutableStateOf(lembrado.first) }
    var verSenha by rememberSaveable { mutableStateOf(false) }
    // ZarkTV: o cliente sempre escolhe o servidor (a senha só vai para o servidor dele). Abre com o último usado.
    var selName by rememberSaveable { mutableStateOf(ZarkConfig.servidorLembrado(context)) }
    var testing by remember { mutableStateOf(false) }
    var erro by remember { mutableStateOf<String?>(null) }
    var submitted by remember { mutableStateOf(false) }
    var sawRunning by remember { mutableStateOf(false) }
    var sucesso by remember { mutableStateOf(false) }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(refreshState, submitted) {
        if (!submitted) return@LaunchedEffect
        if (refreshState is RefreshState.Running && !refreshState.background) sawRunning = true
        val pronto = refreshState is RefreshState.Done || (refreshState as? RefreshState.Running)?.background == true
        if (sawRunning && pronto && !sucesso) {
            // Deu certo: entra direto nos canais (o "Tudo certo!" fica só na página do QR Code, no celular do cliente).
            onDone()
        }
    }
    // Separado do de cima: se o estado do carregamento mudar durante a animação, a entrada não pode travar.
    LaunchedEffect(sucesso) {
        if (sucesso) {
            delay(2_200)
            onDone()
        }
    }

    if (sucesso) {
        ZarkEntrouComSucesso()
        return
    }

    // Já entrou: tela de carregamento até os canais, filmes e séries chegarem.
    if (submitted && refreshState !is RefreshState.Failed) {
        ZarkCarregando(refreshState)
        return
    }

    // Só um servidor no painel: já fica escolhido.
    val sel = servers.indexOfFirst { it.name == selName }.let { if (it < 0 && servers.size == 1) 0 else it }
    val canEnter = !testing && user.isNotBlank() && pass.isNotBlank() && sel >= 0
    val entrar: () -> Unit = entrar@{
        if (!canEnter) return@entrar
        testing = true
        erro = null
        scope.launch {
            val server = servers[sel]
            val r = ZarkConfig.login(vm.zarkHttp, server, user.trim(), pass.trim())
            testing = false
            // Conta vencida: não entra, avisa e mostra como renovar.
            val venc: Long? = when (r) {
                is ZarkConfig.Login.Vencida -> r.expira ?: 0L
                is ZarkConfig.Login.Ok -> if (ZarkConfig.vencida(r)) (r.expira ?: 0L) else null
                else -> null
            }
            if (venc != null) {
                erro = "Sua conta venceu" + (if (venc > 0) " em " + ZarkConfig.dataBr(venc) else "") +
                    ". Renove para continuar assistindo: toque em Ver planos ou fale com o suporte."
                return@launch
            }
            when (r) {
                is ZarkConfig.Login.Vencida -> Unit
                is ZarkConfig.Login.Ok -> {
                    ZarkConfig.salvarVencimento(context, r.expira)
                    ZarkConfig.lembrarServidor(context, server.name)
                    ZarkConfig.lembrar(context, if (lembrar) user.trim() else null, if (lembrar) pass.trim() else null)
                    vm.zarkConta.value = r
                    submitted = true
                    sawRunning = false
                    vm.zarkEntrarNovaContaProtegido(
                        Playlist(
                            id = Playlist.newId(),
                            name = server.name,
                            type = SourceType.XTREAM,
                            xtServer = r.dns,
                            xtUser = user.trim(),
                            xtPass = pass.trim(),
                            epgUrl = ZarkConfig.epgDoServidor(context, server.name),
                        )
                    )
                }
                ZarkConfig.Login.SenhaErrada -> erro =
                    "Usuário ou senha incorretos no servidor ${server.name}. Confira a senha e se escolheu o servidor certo (ele vem na mensagem do seu acesso)."
                ZarkConfig.Login.SemResposta -> erro =
                    "O servidor ${server.name} não respondeu. Verifique sua internet ou fale com o suporte."
            }
        }
    }

    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { first.requestFocus() }
    }

    // ZarkTV Mobile: entrada pequena e limpa, pensada para o celular em pé.
    if (io.github.axon07.channelbox.system.Aparelho.soCelular) {
        val t1 = Color(0xFFEDEDED); val t2 = Color(0xFFA1A1A6); val t3 = Color(0xFF85858B)
        val haptico = androidx.compose.ui.platform.LocalHapticFeedback.current
        val tremer = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(erro) {
            if (erro != null) {
                runCatching { haptico.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
                for (x in listOf(-10f, 10f, -6f, 6f, 0f)) tremer.animateTo(x, tween(45))
            }
        }
        val subir = remember { androidx.compose.animation.core.Animatable(1f) }
        LaunchedEffect(Unit) { subir.animateTo(0f, tween(550, delayMillis = 150, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
        val campo: @Composable (String, String, (String) -> Unit, Boolean, androidx.compose.ui.graphics.vector.ImageVector, (@Composable () -> Unit)?) -> Unit =
            { rotulo, valor, mudar, senha, icone, fim ->
                Row(
                    Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1C1C1F))
                        .border(1.dp, Color(0x14EDEDED), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(icone, tint = t3, size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (valor.isEmpty()) Text(rotulo, color = t3, fontSize = 14.sp)
                        androidx.compose.foundation.text.BasicTextField(
                            valor, mudar, singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = t1, fontSize = 14.sp),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.Accent),
                            visualTransformation = if (senha) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = if (senha) androidx.compose.ui.text.input.KeyboardType.Password else androidx.compose.ui.text.input.KeyboardType.Text,
                                autoCorrect = false,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    fim?.invoke()
                }
            }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0F0F10))) {
            val alturaTela = maxHeight
            // Destaque do momento em cima (filme/série em alta, novidade, jogo do dia) e o login subindo de baixo.
            DestaqueEntrada(vm, tv = false, modifier = Modifier.fillMaxWidth().height(alturaTela * 0.56f))
            FundoEletrico(sobreposto = true)
            Row(Modifier.padding(start = 24.dp, top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(AppIcons.Play, tint = Palette.Accent, size = 22.dp)
                Spacer(Modifier.width(4.dp))
                Text("Zark", color = t1, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("TV", color = Palette.Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            // Teclado aberto: o destaque some de cena e o painel fica logo acima do teclado (sem precisar arrastar).
            val densidade = androidx.compose.ui.platform.LocalDensity.current
            val insetsTeclado = androidx.compose.foundation.layout.WindowInsets.ime
            val alturaTeclado: androidx.compose.ui.unit.Dp = with(densidade) { insetsTeclado.getBottom(densidade).toDp() }
            val tecladoAberto = alturaTeclado.value > 80f
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                    .heightIn(min = (alturaTela - alturaTeclado).coerceAtLeast(0.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
              Spacer(Modifier.height(if (tecladoAberto) 8.dp else alturaTela * 0.40f))
              Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Color(0xF7141416))
                    .border(1.dp, Color(0x14EDEDED), RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Text("Bem-vindo de volta", color = t1, fontSize = 22.sp, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text("Acesse sua conta para continuar", color = t2, fontSize = 13.sp, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(20.dp))
                Column(
                    Modifier.widthIn(max = 360.dp).fillMaxWidth()
                        .graphicsLayer { translationY = subir.value * 400.dp.toPx(); alpha = 1f - subir.value; translationX = tremer.value * density },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    campo("Usuário", user, { user = it; erro = null }, false, AppIcons.User, null)
                    campo("Senha", pass, { pass = it; erro = null }, !verSenha, AppIcons.Lock) {
                        Box(Modifier.clip(RoundedCornerShape(6.dp)).clickable { verSenha = !verSenha }.padding(6.dp)) {
                            AppIcon(AppIcons.Eye, tint = if (verSenha) Palette.Accent else t3, size = 18.dp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.clip(RoundedCornerShape(6.dp)).clickable { lembrar = !lembrar }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)).background(if (lembrar) Palette.Accent else Color.Transparent)
                                    .border(1.5.dp, if (lembrar) Palette.Accent else t3, RoundedCornerShape(4.dp)),
                                contentAlignment = Alignment.Center,
                            ) { if (lembrar) Text("✓", color = Color.White, fontSize = 12.sp) }
                            Spacer(Modifier.width(8.dp))
                            Text("Lembrar de mim", color = t2, fontSize = 13.sp)
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    Text(if (sel < 0) "Escolha o seu servidor:" else "Servidor:", color = t2, fontSize = 13.sp)
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(servers.size) { i ->
                            val s = i == sel
                            Text(
                                servers[i].name, color = if (s) Color.White else t1, fontSize = 13.sp,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (s) Palette.Accent else Color(0xFF232325))
                                    .clickable { selName = servers[i].name }.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                    erro?.let { Text(it, color = Color(0xFFE5484D), fontSize = 13.sp) }
                    if (submitted && refreshState is RefreshState.Failed) Text(refreshState.message, color = Color(0xFFE5484D), fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (canEnter) Palette.Accent else Color(0xFF3A1A1C)).clickable(enabled = canEnter) { entrar() },
                        contentAlignment = Alignment.Center,
                    ) { Text(if (testing) "Conferindo…" else "Entrar", color = if (canEnter) Color.White else t3, fontSize = 16.sp, fontWeight = FontWeight.Medium) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Text("Ver planos", color = t1, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            runCatching { uri.openUri(ZarkConfig.checkoutUrl(context, user.trim(), servers.getOrNull(sel)?.name.orEmpty())) }
                        }.padding(horizontal = 12.dp, vertical = 16.dp))
                        Text("·", color = t3, fontSize = 14.sp)
                        Text("Teste grátis", color = Palette.Accent, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            runCatching { uri.openUri(ZarkPainelExtras.linkTeste(context)) }
                        }.padding(horizontal = 12.dp, vertical = 16.dp))
                        Text("·", color = t3, fontSize = 14.sp)
                        Text("Preciso de ajuda", color = t1, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            runCatching { uri.openUri(ZarkConfig.WHATSAPP) }
                        }.padding(horizontal = 12.dp, vertical = 16.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Versão ${io.github.axon07.channelbox.BuildConfig.VERSION_NAME}", color = Color(0x66EDEDED), fontSize = 11.sp)
                Text("Opções avançadas", color = Color(0x33EDEDED), fontSize = 10.sp, modifier = Modifier.tap(onClick = onAdvanced).padding(8.dp))
              }
            }
        }
        return
    }

    // Teste grátis (TV): QR Code que abre o pedido de teste no celular.
    var testeAberto by remember { mutableStateOf(false) }
    // Entrar pelo celular: QR Code na TV abre uma página no celular (mesmo Wi-Fi) para digitar usuário e senha.
    // Só fica aberta enquanto esta tela aparece, aceita um envio só e fecha.
    var celularUrl by remember { mutableStateOf<String?>(null) }
    var celularToken by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // Chegou usuário e senha do celular: entra com os valores novos (na próxima composição).
    var pedidoCelular by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(pedidoCelular) { if (pedidoCelular > 0) entrar() }
    androidx.compose.runtime.DisposableEffect(celularToken, servers) {
        val P = io.github.axon07.channelbox.system.PhoneLink
        val link = io.github.axon07.channelbox.system.PhoneLink(
            formulario = P.paginaZark("Entrar no ZarkTV", formCelular(servers.map { it.name }, servers.getOrNull(sel)?.name)),
            enviado = P.paginaZark("", PAGINA_QR_SUCESSO),
            umaVez = true,
        ) { f ->
            val u = f["user"]?.trim().orEmpty()
            val s = f["pass"]?.trim().orEmpty()
            if (u.isNotEmpty() && s.isNotEmpty()) {
                user = u; pass = s; erro = null
                f["servidor"]?.trim()?.takeIf { n -> servers.any { it.name == n } }?.let { selName = it }
                pedidoCelular++
            }
            // Gera um QR novo (o anterior já foi usado), caso precise tentar de novo.
            celularToken++
        }
        celularUrl = runCatching { link.start() }.getOrNull()
        onDispose { link.stop() }
    }

    // Proporção por aparelho: TV/tablet deitado = marca à esquerda e cartão compacto à direita;
    // celular em pé = marca em cima e cartão na largura da tela.
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val deitado = cfg.screenWidthDp > cfg.screenHeightDp
    val baixo = cfg.screenHeightDp < 600
    val formulario: @Composable () -> Unit = {
        Column(
            Modifier
                .clip(ZarkCanto.grande)
                .background(ZarkCores.Superficie.copy(alpha = 0.96f))
                .border(1.dp, ZarkCores.Borda, ZarkCanto.grande)
                .padding(horizontal = 26.dp, vertical = if (baixo) 18.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (baixo) 10.dp else 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(4.dp).height(if (baixo) 40.dp else 48.dp).background(Palette.Accent, RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Entrar", color = Color.White, fontSize = if (baixo) 24.sp else 30.sp, fontWeight = FontWeight.Bold)
                    Text("Use o usuário e a senha que você recebeu.", color = Color(0xCCFFFFFF), fontSize = 13.sp)
                }
            }
            // O foco do controle já começa no campo Usuário (contorno vermelho mostra onde está).
            TvTextField("Usuário", user, { user = it; erro = null }, placeholder = "Digite seu usuário", icone = AppIcons.User, raio = 12.dp, fieldModifier = Modifier.focusRequester(first))
            Row(verticalAlignment = Alignment.Bottom) {
                Box(Modifier.weight(1f)) {
                    TvTextField("Senha", pass, { pass = it; erro = null }, password = !verSenha, placeholder = "Digite sua senha", icone = AppIcons.Lock, raio = 12.dp)
                }
                Spacer(Modifier.width(10.dp))
                BotaoIconeTexto(if (verSenha) "Ocultar" else "Mostrar", AppIcons.Eye, Modifier.height(46.dp)) { verSenha = !verSenha }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caixinha("Lembrar de mim", lembrar) { lembrar = !lembrar }
                Spacer(Modifier.weight(1f))
            }
            Text(if (sel < 0) "Escolha o seu servidor:" else "Servidor:", color = Color(0xCCFFFFFF), fontSize = 13.sp)
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                servers.forEachIndexed { i, s ->
                    PillButton(s.name, primary = i == sel) { selName = s.name }
                }
            }

            erro?.let { Text(it, color = Palette.Error, fontSize = 13.sp) }
            if (submitted && refreshState is RefreshState.Failed) {
                Text(refreshState.message, color = Palette.Error, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }

            BotaoEntrar(if (testing) "Conferindo…" else "Entrar", canEnter, if (baixo) 48 else 54, entrar)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BotaoIconeTexto("Ver planos", AppIcons.Diamond, Modifier.weight(1f).height(if (baixo) 42.dp else 48.dp)) {
                    runCatching { uri.openUri(ZarkConfig.checkoutUrl(context, user.trim(), servers.getOrNull(sel)?.name.orEmpty())) }
                }
                BotaoIconeTexto("Suporte", AppIcons.Headset, Modifier.weight(1f).height(if (baixo) 42.dp else 48.dp)) {
                    runCatching { uri.openUri(ZarkConfig.WHATSAPP) }
                }
            }
            BotaoIconeTexto("Pedir teste grátis", AppIcons.Star, Modifier.fillMaxWidth().height(if (baixo) 42.dp else 48.dp)) { testeAberto = true }
            if (!baixo) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                AppIcon(AppIcons.Refresh, tint = Color(0x99FFFFFF), size = 14.dp)
                Text(
"  O servidor vem na mensagem do seu acesso.",
                    color = Color(0x99FFFFFF), fontSize = 12.sp,
                )
            }
            Text(
                "Opções avançadas",
                color = Color(0x40FFFFFF), fontSize = 10.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().tap(onClick = onAdvanced),
            )
        }
    }
    val versao = io.github.axon07.channelbox.BuildConfig.VERSION_NAME
    // Entrada só com o nome ZarkTV (o ícone fica só no atalho do aparelho).
    val logoApp: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { _ -> }

    Box(Modifier.fillMaxSize().background(Color(0xFF070607))) {
        // TV / deitado: destaque do momento na tela inteira (detalhes à esquerda), login à direita.
        if (deitado) DestaqueEntrada(vm, tv = true, modifier = Modifier.fillMaxSize())
        // Celular em pé: banner cinematográfico do catálogo no topo (como no app original), formulário por cima.
        else DestaqueEntrada(vm, tv = false, modifier = Modifier.fillMaxWidth().height(380.dp))
        if (deitado) {
            Row(
                // imePadding: na Android TV o teclado sobe por baixo e o cartão sobe junto (o campo fica à vista).
                Modifier.fillMaxSize().imePadding().padding(start = 64.dp, end = 48.dp, top = 28.dp, bottom = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).fillMaxHeight().padding(end = 36.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(AppIcons.Play, tint = Palette.Accent, size = if (baixo) 28.dp else 34.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Zark", color = Color.White, fontSize = if (baixo) 30.sp else 38.sp, fontWeight = FontWeight.Bold)
                        Text("TV", color = Palette.Accent, fontSize = if (baixo) 30.sp else 38.sp, fontWeight = FontWeight.Bold)
                    }
                    Column {
                        celularUrl?.let { url -> QrEntrarCelular(url, pequeno = baixo) }
                        Text("Use as setas do controle e OK para confirmar · Versão $versao", color = Color(0x99FFFFFF), fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp, bottom = 28.dp))
                    }
                }
                Box(Modifier.width(if (baixo) 360.dp else 420.dp).verticalScroll(rememberScrollState())) { formulario() }
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.align(Alignment.Start)) { ZarkMarca(26) }
                // Espaço para o banner aparecer (título e informações do destaque) antes do formulário.
                Spacer(Modifier.height(250.dp))
                Box(Modifier.widthIn(max = 420.dp).fillMaxWidth()) { formulario() }
                Spacer(Modifier.height(16.dp))
                Text("Versão $versao", color = Color(0x66FFFFFF), fontSize = 11.sp)
            }
        }
        if (testeAberto) {
            androidx.activity.compose.BackHandler { testeAberto = false }
            TesteGratisDialogo { testeAberto = false }
        }
    }
}

/** Página que abre no celular ao ler o QR Code da TV: servidor, usuário e senha. */
private fun formCelular(servidores: List<String>, atual: String?): String {
    fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    val opcoes = (if (atual == null) "<option value=\"\" selected disabled>Escolha</option>" else "") +
        servidores.joinToString("") { n -> "<option value=\"${esc(n)}\"${if (n == atual) " selected" else ""}>${esc(n)}</option>" }
    return ZARK_FORM_CELULAR.replace("<label>Usuário</label>",
        "<label>Servidor</label><select name=\"servidor\" required style=\"width:100%;padding:12px;border-radius:10px;background:#18202a;color:#fff;border:1px solid #2e3946;font-size:16px\">$opcoes</select><label>Usuário</label>")
}

private const val ZARK_FORM_CELULAR = """<p>Escolha o servidor, digite o usuário e a senha que você recebeu e toque em Entrar. Vai direto para a TV.</p>
<form method="post">
<label>Usuário</label><input name="user" autocomplete="username" autocapitalize="off" autocorrect="off" required>
<label>Senha</label><input name="pass" type="password" autocomplete="current-password" required>
<button type="submit">Entrar na TV</button></form>
<p style="margin-top:18px;font-size:12px">Esta página só funciona no mesmo Wi-Fi da TV e só uma vez.</p>"""

/** Cartão "Entrar pelo celular" com o QR Code (TV). */
@Composable
private fun QrEntrarCelular(url: String, pequeno: Boolean = false) {
    val qr = remember(url) { runCatching { io.github.axon07.channelbox.system.PhoneLink.qrCode(url, 300).asImageBitmap() }.getOrNull() } ?: return
    Row(
        Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xCC0C0C0E))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.Image(qr, "QR Code para entrar pelo celular", Modifier.size(if (pequeno) 92.dp else 118.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.widthIn(max = 260.dp)) {
            Text("Entrar pelo celular", color = Color.White, fontSize = if (pequeno) 15.sp else 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("Aponte a câmera do celular para o código e digite usuário e senha lá. O celular precisa estar no mesmo Wi-Fi da TV.",
                color = Color(0xB3FFFFFF), fontSize = if (pequeno) 11.sp else 13.sp)
        }
    }
}

/** Fundo da entrada: preto com faixas de luz vermelha curvas (sem imagem, leve). */
@Composable
fun FundoRiscosVermelhos() {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        drawRect(Brush.radialGradient(listOf(Color(0x55B00000), Color.Transparent), center = androidx.compose.ui.geometry.Offset(w * 0.25f, h * 0.45f), radius = w * 0.55f))
        fun risco(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, larg: Float, alfa: Float) {
            val p = androidx.compose.ui.graphics.Path().apply { moveTo(x0, y0); quadraticBezierTo(cx, cy, x1, y1) }
            drawPath(p, Color(0xFFFF2020).copy(alpha = alfa * 0.25f), style = Stroke(larg * 6))
            drawPath(p, Color(0xFFFF3030).copy(alpha = alfa), style = Stroke(larg))
        }
        risco(-w * 0.05f, h * 0.30f, w * 0.20f, -h * 0.05f, w * 0.45f, -h * 0.02f, 3f, 0.55f)
        risco(w * 0.35f, h * 1.05f, w * 0.65f, h * 0.70f, w * 1.05f, h * 0.62f, 3f, 0.45f)
        risco(-w * 0.02f, h * 0.95f, w * 0.30f, h * 0.88f, w * 0.55f, h * 0.70f, 1.5f, 0.35f)
    }
}

/** Botão vermelho grande "▶ Entrar". */
@Composable
private fun BotaoEntrar(texto: String, ativo: Boolean, altura: Int, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().height(altura.dp).clip(ZarkCanto.medio)
            // Vermelho único do Design System (sem gradiente); desativado fica apagado até preencher usuário, senha e servidor.
            .background(if (ativo) ZarkCores.Vermelho else ZarkCores.Vermelho.copy(alpha = 0.35f))
            .border(if (f) 2.5.dp else 0.dp, if (f) ZarkCores.Foco else Color.Transparent, ZarkCanto.medio)
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(AppIcons.Play, tint = Color.White, size = 22.dp)
            Spacer(Modifier.width(10.dp))
            Text(texto, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Botão escuro com ícone (Mostrar, Ver planos, Suporte). */
@Composable
private fun BotaoIconeTexto(texto: String, icone: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (f) Color(0x40FFFFFF) else Color(0x1FFFFFFF))
            .border(if (f) 2.dp else 1.dp, if (f) Color.White else Color(0x33FFFFFF), RoundedCornerShape(12.dp))
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icone, tint = Color.White, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Text(texto, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** ZarkTV: entrou e o conteúdo carregou — círculo vermelho com o "✓" se desenhando e a mensagem de boas-vindas. */
@Composable
fun ZarkEntrouComSucesso() {
    val circulo = remember { androidx.compose.animation.core.Animatable(0f) }
    val traco = remember { androidx.compose.animation.core.Animatable(0f) }
    val texto = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        circulo.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 260f))
    }
    LaunchedEffect(Unit) {
        delay(250)
        traco.animateTo(1f, tween(450, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    LaunchedEffect(Unit) {
        delay(500)
        texto.animateTo(1f, tween(500))
    }
    ZarkFundo {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(28.dp)) {
            androidx.compose.foundation.Canvas(
                Modifier.size(120.dp).graphicsLayer { scaleX = circulo.value; scaleY = circulo.value }
            ) {
                drawCircle(Color(0xFFE50914))
                drawCircle(Color(0x33FFFFFF), radius = size.minDimension / 2f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4.dp.toPx()))
                val w = size.width; val h = size.height
                val a = androidx.compose.ui.geometry.Offset(w * 0.28f, h * 0.52f)
                val b = androidx.compose.ui.geometry.Offset(w * 0.44f, h * 0.67f)
                val c = androidx.compose.ui.geometry.Offset(w * 0.73f, h * 0.36f)
                val l1 = (b - a).getDistance(); val l2 = (c - b).getDistance()
                val feito = traco.value * (l1 + l2)
                val tracoLargura = 9.dp.toPx()
                if (feito > 0f) {
                    val fim1 = if (feito >= l1) b else a + (b - a) * (feito / l1)
                    drawLine(Color.White, a, fim1, strokeWidth = tracoLargura, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    if (feito > l1) {
                        val fim2 = b + (c - b) * ((feito - l1) / l2).coerceAtMost(1f)
                        drawLine(Color.White, b, fim2, strokeWidth = tracoLargura, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer { alpha = texto.value; translationY = (1f - texto.value) * 24.dp.toPx() },
            ) {
                Text("Tudo certo!", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Aproveite os melhores jogos, filmes e séries",
                    color = Color(0xCCFFFFFF), fontSize = 16.sp, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * ZarkTV: entrou na conta mas o conteúdo não carregou (o app já tentou todos os DNS do servidor).
 * Mostra o motivo claro e o que fazer, em vez de uma tela inicial vazia.
 */
@Composable
fun ZarkErroConteudo(motivo: String, onTentar: () -> Unit, onOutraConta: () -> Unit) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val foco = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
    ZarkFundo {
        Column(
            Modifier.widthIn(max = 560.dp).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ZarkMarca(30)
            Text("Não foi possível carregar o conteúdo", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(motivo, color = Color(0xCCFFFFFF), fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
            Box(Modifier.focusRequester(foco)) { BotaoEntrar("Tentar de novo", true, 52, onTentar) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BotaoIconeTexto("Entrar com outra conta", AppIcons.User, Modifier.weight(1f).height(46.dp), onOutraConta)
                BotaoIconeTexto("Suporte", AppIcons.Headset, Modifier.weight(1f).height(46.dp)) {
                    runCatching { uri.openUri(ZarkConfig.WHATSAPP) }
                }
            }
        }
    }
}

/** Tela "Carregando conteúdo": Canais, Filmes e Séries, Guia — como no app antigo, com a marca ZarkTV. */
@Composable
fun ZarkCarregando(refreshState: RefreshState) {
    // A mesma abertura animada do app (estilo Netflix), parada na marca, com uma linha fina e um aviso
    // discreto embaixo, enquanto canais, filmes e séries carregam por trás.
    val t = remember { androidx.compose.animation.core.Animatable(0f) }
    val aviso = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        val dur = if (ZarkLeve.ativo) 900 else 1300
        t.animateTo(0.84f, tween(dur, easing = LinearEasing))
    }
    LaunchedEffect(Unit) { delay(700); aviso.animateTo(1f, tween(500)) }
    Box(Modifier.fillMaxSize().background(Color(0xFF070707))) {
        // Por trás: faixas de luz vermelhas e brancas correndo (estilo abertura da Netflix), enquanto carrega.
        FitasDeLuz(Modifier.fillMaxSize().graphicsLayer { alpha = aviso.value })
        AberturaQuadro(t.value, ZarkLeve.ativo, comFundo = false)
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 56.dp).graphicsLayer { alpha = aviso.value },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Atualizando seu conteúdo", color = Color(0xCCFFFFFF), fontSize = 13.sp)
            Text("Isso acontece uma vez por dia", color = Color(0x66FFFFFF), fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/**
 * Faixas verticais de luz (vermelho, vinho e branco) que passam devagar da direita para a esquerda,
 * mais fortes no centro e sumindo nas bordas. Leve: poucas faixas e 30 quadros/s; TV Box fraca: parada.
 */
@Composable
internal fun FitasDeLuz(modifier: Modifier = Modifier) {
    val leve = ZarkLeve.ativo
    val fitas = remember {
        val r = java.util.Random(7)
        List(if (leve) 10 else 26) {
            val cor = when (r.nextInt(10)) { 0, 1 -> Color.White; 2, 3, 4 -> Color(0xFFFF2A2A); 5, 6 -> Color(0xFF8B0000); else -> Color(0xFFE50914) }
            floatArrayOf(r.nextFloat(), 0.004f + r.nextFloat() * 0.03f, 0.25f + r.nextFloat() * 0.75f, 0.35f + r.nextFloat() * 0.65f) to cor
        }
    }
    val tempo = if (leve) 0f else {
        val inf = rememberInfiniteTransition(label = "fitas")
        inf.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart), label = "t").value
    }
    Canvas(modifier) {
        val w = size.width; val h = size.height
        fitas.forEachIndexed { i, (v, cor) ->
            val (x0, larg, vel, forca) = listOf(v[0], v[1], v[2], v[3])
            val x = (((x0 - tempo * vel) % 1f) + 1f) % 1f * (w * 1.2f) - w * 0.1f
            // mais forte no meio da tela, apagando nas laterais
            val meio = 1f - (kotlin.math.abs(x / w - 0.5f) * 2f).coerceIn(0f, 1f)
            val a = (0.10f + 0.35f * forca) * (0.25f + 0.75f * meio) * (if (cor == Color.White) 0.55f else 1f)
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, cor.copy(alpha = a), cor.copy(alpha = a), Color.Transparent)),
                topLeft = androidx.compose.ui.geometry.Offset(x, 0f), size = androidx.compose.ui.geometry.Size(w * larg, h),
            )
        }
        // vinheta: escurece em cima e embaixo para a marca e o texto aparecerem bem
        drawRect(Brush.verticalGradient(listOf(Color(0xCC070707), Color.Transparent, Color.Transparent, Color(0xEE070707))))
    }
}

/** Em que etapa o carregamento REAL está, lida das mensagens do repositório (nada de porcentagem inventada). */
internal data class EtapaCarga(val indice: Int, val detalhe: String?)

internal fun etapaCarga(refreshState: RefreshState): EtapaCarga {
    val r = refreshState as? RefreshState.Running ?: return EtapaCarga(if (refreshState is RefreshState.Done) 4 else 0, null)
    val m = r.message
    val n = Regex("""(\d[\d.]*)\s*(canais|entries)?\s*$""").find(m)?.groupValues?.get(1)
    return when {
        r.background -> EtapaCarga(3, null)
        m.contains("filmes", true) || m.contains("movies", true) -> EtapaCarga(2, n?.let { "$it títulos" })
        m.contains("canais", true) || (m.startsWith("Carregando", true) && n != null) -> EtapaCarga(1, n?.let { "$it canais" })
        m.contains("Tentando", true) -> EtapaCarga(0, m.trimEnd('…'))
        m.contains("Freeing", true) -> EtapaCarga(0, "Liberando espaço no aparelho")
        m.contains("Carregando", true) -> EtapaCarga(1, null)
        else -> EtapaCarga(0, null)
    }
}

/**
 * Tela de carregamento com as etapas reais: Conectando → Canais → Filmes e séries → Guia. Cada etapa mostra o que
 * está acontecendo e quantos itens já chegaram. A barra é indeterminada (não promete um tempo que não sabemos).
 */
@Composable
internal fun CarregandoEtapasConteudo(refreshState: RefreshState, versao: String) {
    val etapa = etapaCarga(refreshState)
    val nomes = listOf("Conectando ao servidor", "Canais", "Filmes e séries", "Guia de programação")
    Box(Modifier.fillMaxSize().background(ZarkCores.Fundo), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ZarkMarca(34)
            Spacer(Modifier.height(28.dp))
            BarrinhaCarregando(Modifier.fillMaxWidth())
            Spacer(Modifier.height(22.dp))
            nomes.forEachIndexed { i, nome ->
                val feito = i < etapa.indice
                val agora = i == etapa.indice
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(22.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (feito) ZarkCores.Sucesso else if (agora) ZarkCores.Vermelho else ZarkCores.Superficie2),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (feito) AppIcon(AppIcons.Check, tint = Color.White, size = 14.dp)
                        else Text("${i + 1}", color = if (agora) Color.White else ZarkCores.Texto3, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(nome, color = if (feito || agora) ZarkCores.Texto else ZarkCores.Texto3, fontSize = 15.sp, fontWeight = if (agora) FontWeight.SemiBold else FontWeight.Normal)
                        if (agora && etapa.detalhe != null) Text(etapa.detalhe, color = ZarkCores.Texto2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(if (feito) "Pronto" else if (agora) "Agora" else "", color = if (feito) ZarkCores.Sucesso else ZarkCores.Texto2, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                if (etapa.indice >= 3) "Os canais já estão prontos: o guia termina de carregar por trás." else "Isso acontece uma vez por dia. Os próximos acessos abrem direto.",
                color = ZarkCores.Texto3, fontSize = 12.sp, textAlign = TextAlign.Center,
            )
            Text("Versão $versao", color = ZarkCores.Texto3, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun ZarkCarregandoEtapas(refreshState: RefreshState) {
    val msg = (refreshState as? RefreshState.Running)?.message.orEmpty()
    val etapa = when {
        refreshState is RefreshState.Done -> 3
        (refreshState as? RefreshState.Running)?.background == true -> 2
        msg.contains("movies", ignoreCase = true) || msg.contains("filmes", ignoreCase = true) -> 1
        else -> 0
    }
    val numero = Regex("""(\d+)\s*$""").find(msg)?.groupValues?.get(1)
    val giro = rememberInfiniteTransition(label = "giro")
    val angulo by giro.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "a")

    if (io.github.axon07.channelbox.system.Aparelho.soCelular) {
        // Celular: carregando simples — marca, o que está carregando e uma barrinha que vai e volta.
        val vai by giro.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Reverse), label = "barra")
        Box(Modifier.fillMaxSize().background(Color(0xFF0F0F10)), contentAlignment = Alignment.Center) {
            ParedeCapas()
            Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(AppIcons.Play, tint = Palette.Accent, size = 24.dp)
                    Spacer(Modifier.width(4.dp))
                    Text("Zark", color = Color(0xFFEDEDED), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("TV", color = Palette.Accent, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(28.dp))
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.width(220.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x33FFFFFF))) {
                    Box(Modifier.offset(x = (maxWidth - 80.dp) * vai).width(80.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Palette.Accent))
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    when (etapa) {
                        0 -> "Carregando canais" + (numero?.let { " ($it)" } ?: "") + "…"
                        1 -> "Carregando filmes e séries" + (numero?.let { " ($it)" } ?: "") + "…"
                        else -> "Carregando a programação…"
                    },
                    color = Color(0xFFA1A1A6), fontSize = 13.sp,
                )
            }
        }
        return
    }

    ZarkFundo {
        Column(
            Modifier.widthIn(max = 760.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ZarkMarca(30)
            Spacer(Modifier.height(22.dp))
            Text("Atualizando o conteúdo", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("CANAIS", "FILMES E SÉRIES", "GUIA").forEachIndexed { i, nome ->
                    Column(Modifier.weight(1f)) {
                        Box(
                            Modifier.fillMaxWidth().background(Color(0xFF1C1C1C), RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).padding(10.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(nome, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        Box(
                            Modifier.fillMaxWidth().background(
                                when {
                                    i < etapa -> Color(0xFF1E7D32)
                                    i == etapa -> Palette.Accent
                                    else -> Color(0xFF2A2A2A)
                                },
                                RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp),
                            ).padding(10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                when {
                                    i < etapa -> "Concluído ✓"
                                    i == etapa -> "Atualizando…"
                                    else -> "Aguardando…"
                                },
                                color = Color.White, fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(26.dp))
            Canvas(Modifier.size(46.dp)) {
                drawArc(Palette.Accent, angulo, 270f, false, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
            }
            Spacer(Modifier.height(14.dp))
            Text(
                when (etapa) {
                    0 -> "Carregando canais" + (numero?.let { " ($it)" } ?: "") + "… aguarde"
                    1 -> "Carregando filmes e séries" + (numero?.let { " ($it)" } ?: "") + "… aguarde"
                    else -> "Carregando o guia de programação… aguarde"
                },
                color = Color.White, fontSize = 15.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text("Na primeira vez pode demorar um pouquinho. Depois atualiza sozinho uma vez por dia.", color = Palette.TextDim, fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Caixinha(label: String, marcado: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = Modifier.onFocusChanged { focused = it.isFocused }.tap(onClick = onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color(0x22FFFFFF)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(22.dp).background(if (marcado) Palette.Accent else Color.Transparent, RoundedCornerShape(4.dp))
                    .border(2.dp, if (marcado) Palette.Accent else Color(0x88FFFFFF), RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center,
            ) { if (marcado) Text("✓", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(10.dp))
            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun BotaoCheio(label: String, cor: Color, enabled: Boolean = true, altura: Int = 52, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(altura.dp).onFocusChanged { focused = it.isFocused }
            .border(if (focused) 3.dp else 0.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
            .tap(onClick = onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (enabled) cor else cor.copy(alpha = 0.4f),
            focusedContainerColor = if (enabled) cor else cor.copy(alpha = 0.4f),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = ZarkLeve.escala(1.02f)),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun BotaoContorno(label: String, cor: Color, texto: Color = Color.White, fundo: Color = Color(0x14FFFFFF), altura: Int = 50, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(altura.dp).onFocusChanged { focused = it.isFocused }
            .border(if (focused) 3.dp else 1.5.dp, if (focused) Color.White else cor, RoundedCornerShape(12.dp))
            .tap(onClick = onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = fundo, focusedContainerColor = fundo),
        scale = ClickableSurfaceDefaults.scale(focusedScale = ZarkLeve.escala(1.02f)),
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(label, color = texto, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Abertura do app: logo e versão no centro, como na UniTV. */
@Composable
fun ZarkAbertura(versao: String, carregando: Boolean = false) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A))
            .background(Brush.radialGradient(listOf(Color(0x99E50914), Color(0x22E50914), Color.Transparent), radius = 1100f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Abertura só com o nome ZarkTV (o ícone fica só no atalho do aparelho).
            ZarkMarca(46)
            Spacer(Modifier.height(8.dp))
            Text("V $versao", color = Palette.TextDim, fontSize = 14.sp)
            if (carregando) {
                Spacer(Modifier.height(28.dp))
                BarrinhaCarregando(Modifier.width(240.dp))
                Spacer(Modifier.height(12.dp))
                Text("Baixando os canais, filmes e séries do dia…", color = Palette.TextDim, fontSize = 13.sp)
                Text("Isso acontece uma vez por dia.", color = Color(0x66FFFFFF), fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}


/** Barrinha fina com um trecho vermelho passando (leve até em TV Box fraca). */
@Composable
fun BarrinhaCarregando(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "barra")
    val x by t.animateFloat(
        -0.35f, 1f,
        infiniteRepeatable(tween(if (ZarkLeve.ativo) 1800 else 1200, easing = LinearEasing), RepeatMode.Restart),
        label = "x",
    )
    Canvas(modifier.height(3.dp)) {
        drawRect(Color(0x33FFFFFF))
        val w = size.width * 0.35f
        val ini = (size.width * x).coerceAtLeast(0f)
        val fim = (size.width * x + w).coerceAtMost(size.width)
        if (fim > ini) drawRect(Palette.Accent, topLeft = androidx.compose.ui.geometry.Offset(ini, 0f), size = androidx.compose.ui.geometry.Size(fim - ini, size.height))
    }
}


/**
 * Parede de capas atrás da entrada: três faixas de capas andando devagar, bem escurecidas.
 * Em TV Box fraca fica parada (sem animação).
 */
@Composable
fun ParedeDeCapas(capas: List<String>) {
    if (capas.isEmpty()) return
    val t = rememberInfiniteTransition(label = "capas")
    val desloc by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "d",
    )
    val mover = if (ZarkLeve.ativo) 0f else desloc
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val altura = maxHeight / 3
        val largura = altura * 0.68f
        val porLinha = (maxWidth / largura).toInt() + 3
        Column(Modifier.fillMaxSize()) {
            repeat(3) { linha ->
                val sentido = if (linha % 2 == 0) -1f else 1f
                Row(
                    Modifier.height(altura).graphicsLayer { translationX = sentido * mover * largura.toPx() * 2 - largura.toPx() },
                ) {
                    repeat(porLinha) { i ->
                        val url = capas[(linha * 7 + i) % capas.size]
                        coil.compose.AsyncImage(
                            url, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.width(largura).fillMaxSize().padding(3.dp)
                                .clip(RoundedCornerShape(6.dp)),
                        )
                    }
                }
            }
        }
        // Escurece para o texto e o cartão ficarem legíveis.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xE60A0A0A), Color(0xB30A0A0A), Color(0xD90A0A0A)))))
    }
}


/**
 * ZarkTV Mobile: fundo animado da entrada — capas de filmes e séries (as últimas que o app viu)
 * deslizando devagar em fileiras, bem escurecidas. Sem capas guardadas, quadros com ícones.
 */
@Composable
fun ParedeCapas() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Mistura: capas de séries famosas + capas do servidor do cliente (guardadas da última vez),
    // escudos de times (Brasileirão, Europa), logos de campeonatos e de canais. Igual ao Web Play.
    val tiles = remember {
        val minhas = ctx.getSharedPreferences("zarktv", android.content.Context.MODE_PRIVATE).getString("capas_parede", "").orEmpty()
            .split('\n').filter { it.startsWith("http") }
        val capas = (minhas.shuffled().take(16) + ParedeEntrada.FILMES + ParedeEntrada.SERIES).shuffled()
        val logos = (ParedeEntrada.ESCUDOS + ParedeEntrada.LIGAS + ParedeEntrada.CANAIS).shuffled()
        val jogos = ParedeEntrada.CLASSICOS.shuffled()
        buildList {
            var c = 0; var l = 0; var j = 0
            // Padrão: capa, capa, jogo/logo, capa, capa, logo…
            repeat(140) { i ->
                when {
                    i % 6 == 2 -> add(Triple(2, jogos[j % jogos.size].first, jogos[j++ % jogos.size].second))
                    i % 3 == 2 -> add(Triple(1, logos[l++ % logos.size], ""))
                    else -> add(Triple(0, capas[c++ % capas.size], ""))
                }
            }
        }
    }
    val anda = rememberInfiniteTransition(label = "parede")
    val desloca by anda.animateFloat(0f, 1f, infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart), label = "d")
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val tile = 96.dp
        val passo = tile + 8.dp
        val porLinha = (maxWidth / passo).toInt() + 3
        val linhas = (maxHeight / (tile * 1.5f + 8.dp)).toInt() + 1
        Column(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(linhas) { linha ->
                // Linhas pares andam para a direita, ímpares para a esquerda.
                val dir = if (linha % 2 == 0) 1f else -1f
                Row(
                    Modifier.offset(x = passo * ((desloca * 6f * dir) % 1f) - passo).wrapContentWidth(Alignment.Start, unbounded = true),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(porLinha) { k ->
                        val (tipo, url, url2) = tiles[(linha * 11 + k) % tiles.size]
                        Box(
                            Modifier.width(tile).height(tile * 1.5f).clip(RoundedCornerShape(10.dp))
                                .background(if (tipo == 0) Color(0xFF1C1C1F) else Color(0xFF18181B)),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (tipo) {
                                0 -> coil.compose.AsyncImage(url, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                1 -> coil.compose.AsyncImage(url, null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(18.dp))
                                // Clássico: escudo × escudo
                                else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    coil.compose.AsyncImage(url, null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.size(48.dp))
                                    Text("×", color = Color(0xFFE50914), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    coil.compose.AsyncImage(url2, null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.size(48.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xD90F0F10), Color(0xA60F0F10), Color(0xF20F0F10)))))
    }
}

/** Imagens públicas da parede da entrada (não dependem da conta do cliente). */
object ParedeEntrada {
    private const val TVM = "https://static.tvmaze.com/uploads/images/medium_portrait/"
    val SERIES = listOf(
        "595/1489169", "586/1466410", "576/1440521", "594/1486674", "614/1535959", "563/1409008", "627/1568449",
        "619/1547768", "48/122213", "501/1253519", "536/1340290", "504/1262352", "646/1617244", "536/1340287",
        "362/905246", "424/1061900", "498/1245274", "286/715906", "635/1589150",
    ).map { "$TVM$it.jpg" }
    private const val TMDB = "https://image.tmdb.org/t/p/w342/"
    val FILMES = listOf(
        "gEU2QniE6E77NI6lCU6MxlNBvIx", "8Gxv8gSFCU0XGDykEGv7zR1n2ua", "iuFNMS8U5cb6xfzi51Dbkovj7vM", "or06FN3Dka5tukK1e9sl16pB3iy",
        "udDclJoHjfjb8Ekgsd4FDteOkCU", "1pdfLvkbY9ohJlCjQH2CZjjYVvJ", "1g0dhYtq4irTY1GPXvft6k4YLjm", "62HCnUTziyWcpDaBO2i1DX17ljH",
        "74xTEgt7R36Fpooo50r9T25onhq", "9xjZS2rlVxm8SFx8kPC3aIGCOYQ", "f89U3ADr1oiB1s9GkdPOEpXUk5H", "uxzzxijgPIY7slzFvMotPv8wjKA",
        "t6HIqrRAclMCA60NsSmeqe9RmNV", "8cdWjvZQUExUUTzyp4t6EDMubfO", "vpnVM9B6NMmQpWeZvzLvDESb2QY", "2cxhvwyEwRlysAmRH4iodkvo0z5",
        "vZloFAK7NmvMGKE7VkF5UHaz0I", "fiVW06jE7z9YnO4trhaMEdclSiC", "k7eYdWvhYQyRQoU2TB2A2Xu2TfD", "aLVkiINlIeCkcZIzb7XHzPYgO6L",
        "sKCr78MXSLixwmZ8DyJLrpMsd15", "gZnsMbhCvhzAQlKaVpeFRHYjGyb",
    ).map { "$TMDB$it.jpg" }
    private const val ESC = "https://a.espncdn.com/i/teamlogos/soccer/500/"
    /** Clássicos: Fla × Palmeiras, Majestoso, Gre-Nal, Clássico dos Milhões, Mineiro, El Clásico, Liverpool × City… */
    val CLASSICOS = listOf(819 to 2029, 874 to 2026, 6273 to 1936, 819 to 3454, 7632 to 2022, 86 to 83, 364 to 382, 2674 to 874, 3445 to 6086, 9967 to 3457, 360 to 359, 111 to 110)
        .map { (a, b) -> "$ESC$a.png" to "$ESC$b.png" }
    val ESCUDOS = listOf(
        // Brasileirão
        819, 2029, 874, 2026, 2674, 3454, 3445, 6086, 6273, 1936, 2022, 7632, 9967, 3458,
        // Europa
        86, 83, 1068, 364, 382, 360, 359, 363, 132, 160, 111, 110, 103, 114,
    ).map { "$ESC$it.png" }
    val LIGAS = listOf(85, 58, 528, 2, 23, 15, 12).map { "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/$it.png" }
    val CANAIS = listOf("premiere", "sportv", "globo", "tnt", "hbo", "band-sports", "espn-4", "warner-channel", "cartoon-network")
        .map { "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/brazil/$it-br.png" }
}

/** Página que aparece no celular depois de mandar usuário e senha pelo QR Code: ✓ animado de boas-vindas. */
private const val PAGINA_QR_SUCESSO = """<style>
main h1:empty{display:none}
.ok{display:flex;flex-direction:column;align-items:center;text-align:center;padding-top:18vh}
.circ{width:120px;height:120px;border-radius:50%;background:#e50914;box-shadow:0 0 0 4px rgba(255,255,255,.2),0 0 40px rgba(229,9,20,.6);
 display:flex;align-items:center;justify-content:center;transform:scale(0);animation:pop .6s cubic-bezier(.3,1.6,.5,1) forwards}
.circ svg{width:64px;height:64px}
.circ path{fill:none;stroke:#fff;stroke-width:9;stroke-linecap:round;stroke-linejoin:round;stroke-dasharray:80;stroke-dashoffset:80;animation:risca .45s .3s ease-out forwards}
.txt{opacity:0;transform:translateY(20px);animation:sobe .5s .55s ease-out forwards}
.txt b{display:block;color:#fff;font-size:30px;margin:22px 0 6px}
.txt p{color:#ddd;font-size:16px;margin:4px 0}
@keyframes pop{to{transform:scale(1)}}@keyframes risca{to{stroke-dashoffset:0}}@keyframes sobe{to{opacity:1;transform:none}}
body{background:radial-gradient(circle at 50% 40%,#b0060f,#0a0a0a 75%) fixed}
</style>
<div class="ok"><div class="circ"><svg viewBox="0 0 64 64"><path d="M16 34 L28 45 L48 22"/></svg></div>
<div class="txt"><b>Tudo certo!</b><p>Aproveite os melhores jogos, filmes e séries.</p><p>Olhe para a TV: o ZarkTV está entrando na sua conta. Pode fechar esta página.</p></div></div>"""
