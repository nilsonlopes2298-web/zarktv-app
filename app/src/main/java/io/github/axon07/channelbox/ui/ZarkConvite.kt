package io.github.axon07.channelbox.ui

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * ZarkTV: ligações do app com o painel (checkout na VPS) para:
 *  - canal certo de cada jogo (você corrige no admin e vale para todos);
 *  - pedido de teste grátis (página /checkout/teste);
 *  - Indique e ganhe (código do cliente = o usuário em maiúsculas).
 * Se o painel não responder, nada aparece quebrado: o app segue como antes.
 */
object ZarkPainelExtras {
    private const val PADRAO = "https://painel.zarktvqx.cfd/checkout"

    fun base(ctx: Context): String = (io.github.axon07.channelbox.data.ZarkConfig.checkoutBase(ctx) ?: PADRAO).trimEnd('/')

    fun linkTeste(ctx: Context, indicacao: String? = null): String =
        base(ctx) + "/teste" + (indicacao?.takeIf { it.isNotBlank() }?.let { "?ind=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: "")

    private fun pegar(http: OkHttpClient, url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    }.getOrNull()

    // ---- canal de cada jogo ----
    @Volatile private var canais: Map<String, List<String>> = emptyMap()
    @Volatile private var canaisEm = 0L

    /** Canais escolhidos no painel para o jogo [id] (vazio = o app escolhe sozinho). */
    fun canaisDoJogo(id: String): List<String> = canais[id].orEmpty()

    /** Busca as correções do painel (no máximo a cada 3 min). true = mudou algo. */
    suspend fun atualizarCanais(http: OkHttpClient, ctx: Context): Boolean = withContext(Dispatchers.IO) {
        if (System.currentTimeMillis() - canaisEm < 180_000) return@withContext false
        val txt = pegar(http, base(ctx) + "/api/jogos-canais") ?: return@withContext false
        canaisEm = System.currentTimeMillis()
        val novo = runCatching {
            (Json.parseToJsonElement(txt) as JsonObject).mapValues { (_, v) ->
                (v as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotEmpty() } }
            }.filterValues { it.isNotEmpty() }
        }.getOrNull() ?: return@withContext false
        val mudou = novo != canais
        canais = novo
        mudou
    }

    // ---- Indique e ganhe ----
    data class Indicacao(val codigo: String, val bonusDias: Int, val link: String, val indicados: Int, val clientes: Int, val diasGanhos: Int)

    suspend fun indicacao(http: OkHttpClient, ctx: Context, usuario: String): Indicacao? = withContext(Dispatchers.IO) {
        if (usuario.isBlank()) return@withContext null
        val txt = pegar(http, base(ctx) + "/api/indicacao?usuario=" + java.net.URLEncoder.encode(usuario, "UTF-8")) ?: return@withContext null
        runCatching {
            val o = Json.parseToJsonElement(txt) as JsonObject
            fun s(k: String) = (o[k] as? JsonPrimitive)?.content
            Indicacao(
                codigo = s("codigo") ?: return@runCatching null,
                bonusDias = s("bonusDias")?.toIntOrNull() ?: 7,
                link = s("link") ?: linkTeste(ctx, s("codigo")),
                indicados = s("indicados")?.toIntOrNull() ?: 0,
                clientes = s("viraramClientes")?.toIntOrNull() ?: 0,
                diasGanhos = s("diasGanhos")?.toIntOrNull() ?: 0,
            )
        }.getOrNull()
    }
}

/** Janela "Indique e ganhe": código, quanto ganha, QR (TV) ou Compartilhar (celular). */
@Composable
fun IndiqueDialogo(http: OkHttpClient, usuario: String, onCompartilhar: (String) -> Unit, onFechar: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var info by remember { mutableStateOf<ZarkPainelExtras.Indicacao?>(null) }
    var carregou by remember { mutableStateOf(false) }
    LaunchedEffect(usuario) { info = ZarkPainelExtras.indicacao(http, ctx, usuario); carregou = true }
    // Sem resposta do painel: usa o código local (o mesmo que o painel calcula).
    val codigo = info?.codigo ?: java.text.Normalizer.normalize(usuario, java.text.Normalizer.Form.NFD).replace(Regex("[^A-Za-z0-9]"), "").uppercase().take(30)
    val link = info?.link ?: ZarkPainelExtras.linkTeste(ctx, codigo)
    val dias = info?.bonusDias ?: 7
    val celular = io.github.axon07.channelbox.system.Aparelho.soCelular
    val texto = "Assista TV, filmes, séries e futebol no ZarkTV! Peça seu teste grátis com o meu código $codigo: $link"
    JanelaZark(onFechar) { foco ->
        Text("Indique e ganhe", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Cada amigo que assinar com o seu código te dá $dias dias grátis.", color = Color(0xCCFFFFFF), fontSize = 15.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        Text("Seu código", color = Color(0x99FFFFFF), fontSize = 13.sp)
        Text(codigo.ifBlank { "—" }, color = Color(0xFFE50914), fontSize = 30.sp, fontWeight = FontWeight.Black)
        info?.let { i ->
            Spacer(Modifier.height(6.dp))
            Text("Indicou ${i.indicados} · ${i.clientes} assinaram · ganhou ${i.diasGanhos} dias", color = Color(0xB3FFFFFF), fontSize = 13.sp)
        } ?: if (carregou) Text("(não consegui falar com o painel agora)", color = Color(0x66FFFFFF), fontSize = 11.sp) else Unit
        Spacer(Modifier.height(14.dp))
        if (!celular) {
            QrZark(link, 180)
            Spacer(Modifier.height(8.dp))
            Text("O amigo aponta a câmera do celular e pede o teste já com o seu código.", color = Color(0xB3FFFFFF), fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            BotaoJanela("Fechar", true, Modifier.focusRequester(foco), onFechar)
        } else {
            BotaoJanela("Compartilhar meu código", true, Modifier.focusRequester(foco)) { onCompartilhar(texto) }
            Spacer(Modifier.height(8.dp))
            BotaoJanela("Fechar", false, Modifier, onFechar)
        }
    }
}

/** Janela "Teste grátis" na TV: QR Code que abre o pedido de teste no celular. */
@Composable
fun TesteGratisDialogo(onFechar: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val link = remember { ZarkPainelExtras.linkTeste(ctx) }
    JanelaZark(onFechar) { foco ->
        Text("Teste grátis", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Aponte a câmera do celular, preencha nome e WhatsApp e receba o acesso de teste.", color = Color(0xCCFFFFFF), fontSize = 15.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        QrZark(link, 200)
        Spacer(Modifier.height(8.dp))
        Text(link.removePrefix("https://"), color = Color(0x99FFFFFF), fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        BotaoJanela("Fechar", true, Modifier.focusRequester(foco), onFechar)
    }
}

@Composable
private fun QrZark(texto: String, tamanho: Int) {
    val qr = remember(texto) { runCatching { io.github.axon07.channelbox.system.PhoneLink.qrCode(texto, 480).asImageBitmap() }.getOrNull() } ?: return
    Box(Modifier.size(tamanho.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(10.dp)) {
        Image(qr, "QR Code", Modifier.fillMaxSize())
    }
}

@Composable
private fun JanelaZark(onFechar: () -> Unit, conteudo: @Composable (FocusRequester) -> Unit) {
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(150); runCatching { foco.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)).clickable(onClick = onFechar), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 440.dp).padding(20.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF151517))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(20.dp)).clickable(enabled = false) {}.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top,
        ) { conteudo(foco) }
    }
}

@Composable
private fun BotaoJanela(texto: String, principal: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp))
            .background(if (principal) Color(0xFFE50914) else Color(0xFF2A2A2D))
            .border(if (f) 2.5.dp else 0.dp, if (f) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(texto, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}
