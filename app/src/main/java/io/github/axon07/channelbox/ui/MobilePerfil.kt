package io.github.axon07.channelbox.ui

import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.verticalScroll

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import io.github.axon07.channelbox.data.VodEntity
import io.github.axon07.channelbox.data.ZarkConfig

// ZarkTV Mobile: Perfil no jeito da UniTV Mobile — conta no topo, Renovar e Convidar,
// atalhos (Favoritos, Histórico, Canais), histórico e a lista de opções, tudo rolando até o fim.

private val PVermelho = ZarkCores.Vermelho
private val PFundo = ZarkCores.Fundo
private val PCartao = ZarkCores.Superficie
private val PT1 = ZarkCores.Texto
private val PT2 = ZarkCores.Texto2
private val PT3 = ZarkCores.Texto3
private val PLinha = Color(0x14EDEDED)

@Composable
fun PerfilCel(
    vm: TvViewModel,
    usuario: String,
    servidor: String,
    conta: ZarkConfig.Login.Ok?,
    adultoLiberado: Boolean,
    playerFilmes: String,
    onRenovar: () -> Unit,
    onConvidar: () -> Unit,
    onSuporte: () -> Unit,
    onSair: () -> Unit,
    onOutraConta: () -> Unit,
    onAdulto: () -> Unit,
    onControleParental: () -> Unit,
    onConfiguracoes: () -> Unit,
    onAtualizar: () -> Unit,
    onPlayerFilmes: () -> Unit,
    onFavoritosCanais: () -> Unit,
    onFavoritosVod: () -> Unit,
    onAbrir: (VodEntity) -> Unit,
) {
    val historico by remember { vm.vodContinuar() }.collectAsState(initial = emptyList())
    var verBaixados by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (verBaixados) { BaixadosCel(onAbrir) { verBaixados = false }; return }
    var verCanaisKids by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (verCanaisKids) { CanaisKidsCel(vm) { verCanaisKids = false }; return }
    val dias = conta?.expira?.let { ZarkConfig.diasRestantes(it) }
    val vence = conta?.expira?.let { ZarkConfig.dataBr(it) }
    // Tela toda: conteúdo em cima e "Sair da conta" sempre no rodapé (rola se não couber).
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(PFundo)) {
    val alturaPerfil = maxHeight
    Column(
        Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())
            .heightIn(min = alturaPerfil).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
    ) {
        // ---- Conta ----
        run {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(PVermelho), contentAlignment = Alignment.Center) {
                    Text(usuario.take(1).uppercase().ifBlank { "Z" }, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(usuario.ifBlank { "Minha conta" }, color = PT1, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(servidor.ifBlank { "ZarkTV" }, color = PT3, fontSize = 13.sp, maxLines = 1)
                    // Vencimento e dias restantes ficam só no cartão da assinatura (sem repetir aqui).
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        // ---- Assinatura: situação, dias restantes, vencimento e renovação ----
        run {
            val situacao = when {
                dias == null -> null
                dias < 0 -> "VENCIDA"
                dias <= 5 -> "VENCE EM BREVE"
                else -> "ATIVA"
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PCartao).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Assinatura", color = PT2, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (situacao != null) ZarkSelo(situacao, when (situacao) { "ATIVA" -> ZarkCores.Sucesso.copy(alpha = 0.85f); "VENCIDA" -> PVermelho; else -> ZarkCores.Alerta.copy(alpha = 0.9f) })
                }
                Spacer(Modifier.height(8.dp))
                if (dias != null) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(if (dias < 0) "0" else "$dias", color = PT1, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        Text(if (dias == 1) " dia restante" else " dias restantes", color = PT2, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    // Barra do período (referência de 30 dias, o plano mensal).
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x22FFFFFF))) {
                        Box(Modifier.fillMaxWidth((dias.coerceIn(0, 30) / 30f)).fillMaxHeight().background(if (dias <= 5) PVermelho else ZarkCores.Sucesso))
                    }
                    if (vence != null) Text((if (dias < 0) "Venceu em " else "Vence em ") + vence, color = PT3, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                } else Text("Não foi possível ler o vencimento agora.", color = PT2, fontSize = 13.sp)
                Spacer(Modifier.height(14.dp))
                ZarkBotao(if (dias != null && dias < 0) "Reativar com Pix" else "Renovar com Pix", Modifier.fillMaxWidth(), icone = AppIcons.Diamond, onClick = onRenovar)
            }
            Spacer(Modifier.height(10.dp))
            // Indicação: convidar amigos (o link de convite já existe no app).
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PCartao).clickable(onClick = onConvidar).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(ZarkCores.VermelhoSuave), contentAlignment = Alignment.Center) { AppIcon(AppIcons.Partilhar, tint = PVermelho, size = 20.dp) }
                Spacer(Modifier.width(12.dp))
                // Dados do "Indique e ganhe" vêm do painel (/api/indicacao). Sem resposta, não mostra números.
                val ctxInd = androidx.compose.ui.platform.LocalContext.current
                var ind by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<ZarkPainelExtras.Indicacao?>(null) }
                androidx.compose.runtime.LaunchedEffect(usuario) { ind = runCatching { ZarkPainelExtras.indicacao(vm.zarkHttp, ctxInd, usuario) }.getOrNull() }
                Column(Modifier.weight(1f)) {
                    Text("Indique e ganhe", color = PT1, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    val i = ind
                    Text(
                        if (i != null) "Cada amigo que assinar com o seu código te dá ${i.bonusDias} dias grátis" else "Envie seu convite pelo WhatsApp",
                        color = PT2, fontSize = 12.sp, maxLines = 2,
                    )
                    if (i != null && (i.indicados > 0 || i.diasGanhos > 0)) Text(
                        "${i.indicados} indicados · ${i.clientes} assinaram · ${i.diasGanhos} dias ganhos",
                        color = ZarkCores.Sucesso, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text("›", color = PT3, fontSize = 20.sp)
            }
            Spacer(Modifier.height(16.dp))
        }
        // ---- Atalhos ----
        run {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PCartao).padding(vertical = 12.dp)) {
                Atalho(AppIcons.Estrela, "Favoritos", Modifier.weight(1f), onFavoritosVod)
                Atalho(AppIcons.Tv, "Canais favoritos", Modifier.weight(1f), onFavoritosCanais)
                Atalho(AppIcons.Download, "Baixados", Modifier.weight(1f)) { verBaixados = true }
                Atalho(AppIcons.Headset, "Suporte", Modifier.weight(1f), onSuporte)
            }
            Spacer(Modifier.height(16.dp))
        }
        // ---- Histórico ----
        if (historico.isNotEmpty()) run {
            Text("Histórico", color = PT1, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(historico, key = { it.id }) { h ->
                    Column(Modifier.width(96.dp).clickable { onAbrir(h) }) {
                        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(PCartao)) {
                            var falhou by androidx.compose.runtime.remember(h.poster) { androidx.compose.runtime.mutableStateOf(h.poster.isNullOrBlank()) }
                            if (falhou) CapaGerada(h.title, Modifier.fillMaxSize())
                            else CapaLeve(h.poster, h.title, Modifier.fillMaxSize()) { falhou = true }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(h.title, color = PT2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        // ---- Opções ----
        val ctxDiag = androidx.compose.ui.platform.LocalContext.current
        run {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PCartao)) {
                Linha(AppIcons.User, "Trocar de conta", null, onOutraConta)
                Linha(AppIcons.Estrela, "Conteúdo Hot (+18)", if (adultoLiberado) "Liberado" else "Bloqueado", onAdulto)
                Linha(AppIcons.Calendario, "Controle parental", null, onControleParental)
                // ZarkTV Kids: entrar é livre; sair e mudar a faixa pedem a senha dos pais.
                val kids by vm.kidsAtivo.collectAsState()
                Linha(AppIcons.Shield, "Perfil infantil (ZarkTV Kids)", if (kids) "Ativo" else "Desligado", { if (kids) vm.sairKids() else vm.entrarKids() })
                if (!kids) Linha(AppIcons.Tv, "Canais do perfil infantil", "${io.github.axon07.channelbox.data.ZarkKids.canaisLiberados(androidx.compose.ui.platform.LocalContext.current).size} liberados", { vm.abrirCanaisKids { verCanaisKids = true } })
                if (kids) {
                    val ctxK = androidx.compose.ui.platform.LocalContext.current
                    val faixa = io.github.axon07.channelbox.data.ZarkKids.faixa(ctxK)
                    val nome = io.github.axon07.channelbox.data.ZarkKids.FAIXAS.firstOrNull { it.first == faixa }?.second ?: "Livre"
                    Linha(AppIcons.Lock, "Faixa etária", nome, {
                        val prox = io.github.axon07.channelbox.data.ZarkKids.FAIXAS.map { it.first }.let { l -> l[(l.indexOf(faixa) + 1) % l.size] }
                        vm.mudarFaixaKids(prox)
                    })
                }
                Linha(AppIcons.Play, "Player de filmes", playerFilmes, onPlayerFilmes)
                Linha(AppIcons.Resolucao, "Configurações", null, onConfiguracoes)
                // Desempenho: Automático → Leve → Equilibrado → Avançado (mesmas funções, muda só o visual).
                run {
                    val ctxD = androidx.compose.ui.platform.LocalContext.current
                    var v by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
                    val manual = androidx.compose.runtime.remember(v) { ZarkLeve.escolhaManual(ctxD) }
                    val rotulo = manual?.nome ?: "Automático (${ZarkLeve.automatico.nome})"
                    Linha(AppIcons.Box, "Desempenho do aparelho", rotulo, {
                        val ordem = listOf(null) + ZarkLeve.Perfil.values().toList()
                        ZarkLeve.escolher(ctxD, ordem[(ordem.indexOf(manual) + 1) % ordem.size]); v++
                        vm.showToast("Vale completo ao reabrir o app")
                    })
                }
                // Capas guardadas no aparelho: mostra quanto ocupa e limpa com um toque (voltam a carregar sozinhas).
                run {
                    val ctxC = androidx.compose.ui.platform.LocalContext.current
                    var mb by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(-1L) }
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        mb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            (runCatching { coil.Coil.imageLoader(ctxC).diskCache?.size }.getOrNull() ?: 0L) / (1024 * 1024)
                        }
                    }
                    Linha(AppIcons.Close, "Limpar capas guardadas", if (mb >= 0) "$mb MB" else null, {
                        runCatching { coil.Coil.imageLoader(ctxC).memoryCache?.clear(); coil.Coil.imageLoader(ctxC).diskCache?.clear() }
                        mb = 0; vm.showToast("Capas limpas: voltam a carregar sozinhas")
                    })
                }
                Linha(AppIcons.Headset, "Enviar diagnóstico", "para o suporte", onClick = { vm.zarkEnviarDiagnostico(ctxDiag) })
                Linha(AppIcons.Externo, "Verificar atualização", "v" + vm.appVersion, onAtualizar, ultima = true)
            }
        }
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.height(16.dp))
        run {
            Text(
                "Sair da conta", color = PVermelho, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PCartao).clickable(onClick = onSair)
                    .padding(vertical = 14.dp).let { it },
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
    }
}

@Composable
private fun CartaoTopo(titulo: String, sub: String, cor: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.height(72.dp).clip(RoundedCornerShape(12.dp)).background(cor).clickable(onClick = onClick).padding(12.dp), verticalArrangement = Arrangement.Center) {
        Text(titulo, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(sub, color = Color(0xCCFFFFFF), fontSize = 12.sp)
    }
}

@Composable
private fun Atalho(icone: ImageVector, nome: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppIcon(icone, tint = PVermelho, size = 22.dp)
        Spacer(Modifier.height(6.dp))
        Text(nome, color = PT1, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun Linha(icone: ImageVector, nome: String, valor: String?, onClick: () -> Unit, ultima: Boolean = false) {
    Column {
        Row(Modifier.fillMaxWidth().height(52.dp).clickable(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icone, tint = PT3, size = 18.dp)
            Spacer(Modifier.width(12.dp))
            Text(nome, color = PT1, fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (valor != null) Text(valor, color = PT3, fontSize = 13.sp)
            Spacer(Modifier.width(8.dp))
            Text("›", color = PT3, fontSize = 18.sp)
        }
        if (!ultima) Box(Modifier.fillMaxWidth().padding(start = 46.dp).height(1.dp).background(PLinha))
    }
}


/** Perfil → Baixados: o que foi baixado para ver sem internet, com o andamento. */
@Composable
private fun BaixadosCel(onAbrir: (VodEntity) -> Unit, onVoltar: () -> Unit) {
    androidx.activity.compose.BackHandler { onVoltar() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var itens by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(io.github.axon07.channelbox.data.Baixados.lista(ctx)) }
    var tick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2_000); tick++ } }
    Column(Modifier.fillMaxSize().background(PFundo)) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onVoltar), contentAlignment = Alignment.Center) { AppIcon(AppIcons.Voltar, tint = PT1, size = 22.dp) }
            Text("Baixados", color = PT1, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
        if (itens.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Nada baixado ainda. Na ficha do filme ou da série, toque em Baixar.", color = PT3, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(itens, key = { it.id }) { b ->
                val p = androidx.compose.runtime.remember(tick, b.id) { io.github.axon07.channelbox.data.Baixados.progresso(ctx, b) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PCartao).clickable(enabled = p == 100) {
                        onAbrir(VodEntity(b.id, "baixado", io.github.axon07.channelbox.data.VodKind.MOVIE, b.titulo, "", b.capa, "file://" + b.arquivo,
                            null, null, 0, 0, 0, 0, null, null, null))
                    }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(Color(0xFF232325))) {
                        if (!b.capa.isNullOrBlank()) AsyncImage(b.capa, b.titulo, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(b.titulo, color = PT1, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            when { p == 100 -> "Pronto · toque para assistir"; p < 0 -> "Em desenvolvimento para este título"; else -> "Baixando… $p%" },
                            color = when { p == 100 -> Color(0xFF4CC38A); p < 0 -> PT3; else -> PT2 }, fontSize = 12.sp,
                        )
                        if (p in 0..99) {
                            Spacer(Modifier.height(6.dp))
                            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x22FFFFFF))) {
                                Box(Modifier.fillMaxWidth(p / 100f).height(3.dp).background(PVermelho))
                            }
                        }
                    }
                    Text("Apagar", color = PT3, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                        io.github.axon07.channelbox.data.Baixados.apagar(ctx, b.id); itens = io.github.axon07.channelbox.data.Baixados.lista(ctx)
                    }.padding(8.dp))
                }
            }
        }
    }
}


/**
 * Pais escolhem, um a um, os canais que o perfil infantil pode ver. Todos começam bloqueados; nada é liberado pelo
 * nome ou pela categoria. Aberto só com a senha dos pais (Perfil → Canais do perfil infantil).
 */
@Composable
private fun CanaisKidsCel(vm: TvViewModel, onVoltar: () -> Unit) {
    androidx.activity.compose.BackHandler { onVoltar() }
    val canais by vm.allChannels.collectAsState()
    var busca by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var versao by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
    val lista = androidx.compose.runtime.remember(canais, busca) { canais.filter { busca.isBlank() || it.name.contains(busca.trim(), true) }.take(300) }
    Column(Modifier.fillMaxSize().background(PFundo).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = PT1, fontSize = 26.sp, modifier = Modifier.clickable(onClick = onVoltar).padding(end = 12.dp))
            Text("Canais do perfil infantil", color = PT1, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
        Text("Todos começam bloqueados. Marque só os que a criança pode ver. A programação de um canal pode mudar ao longo do dia.",
            color = PT2, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PCartao).padding(12.dp)) {
            if (busca.isEmpty()) Text("Buscar canal", color = PT3, fontSize = 14.sp)
            androidx.compose.foundation.text.BasicTextField(busca, { busca = it }, singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = PT1, fontSize = 14.sp), modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(8.dp))
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f)) {
            items(lista, key = { it.id }) { ch ->
                val lib = androidx.compose.runtime.remember(versao, ch.id) { vm.canalLiberadoKids(ch.id) }
                Row(Modifier.fillMaxWidth().clickable { vm.alternarCanalKids(ch); versao++ }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(ch.name, color = PT1, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (lib) "Liberado" else "Bloqueado", color = if (lib) ZarkCores.Sucesso else PT3, fontSize = 13.sp)
                }
            }
        }
    }
}
