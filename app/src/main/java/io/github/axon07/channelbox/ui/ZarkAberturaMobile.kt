package io.github.axon07.channelbox.ui

import android.content.Context
import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * PAINEL DE CONFIGURAÇÃO DA ABERTURA (só celular/tablet; a TV continua com a abertura antiga).
 * Mude os valores aqui e gere um APK novo. Nada disso depende de internet.
 */
object ZarkAnimacao {
    /** Liga ou desliga a abertura animada inteira (desligada = abertura antiga, simples). */
    var aberturaAtiva = true
    /** Duração total da abertura, em milissegundos (no máximo 1,5 s: não faz o cliente esperar). */
    var duracaoMs = 1400
    /** Velocidade: 1 = normal, 1.5 = mais rápida, 0.8 = mais lenta. */
    var velocidade = 1f
    /** Intensidade do reflexo que passa pelo símbolo (0 = sem reflexo, 1 = forte). */
    var intensidadeBrilho = 0.55f
    /** Cor principal dos efeitos (vermelho ZarkTV). */
    var corEfeito = ZarkCores.Vermelho
    /** Cor do vermelho luminoso (contorno e raios). */
    var corBrilho = Color(0xFFFF3347)
    /** Quantidade de pontinhos de luz na abertura e no login. */
    var particulas = 22
    /** Pontinhos de luz também no fundo do login (padrão: só na abertura). */
    var particulasNoLogin = false
    /** Liga o efeito elétrico (raios vermelhos) no fundo do login. */
    var efeitoEletrico = true
    /** Nome mostrado na abertura: primeira parte branca, segunda parte vermelha. */
    var nomeParte1 = "Zark"
    var nomeParte2 = if (io.github.axon07.channelbox.BuildConfig.FLAVOR == "zarkplay") "Play" else "TV"
    /** Frase de apresentação. */
    var frase = "Seu entretenimento começa aqui."
    /** Para depois: true = a TV/TV Box também abre com esta animação (hoje só o celular). */
    var aberturaNaTv = true
    /** A abertura já foi mostrada neste uso do app: girar a tela (tela cheia) não mostra de novo. */
    @Volatile var jaMostrou = false
    /** Força o modo de baixo desempenho (menos efeitos) em qualquer aparelho. */
    var modoLeveForcado = false

    /** Menos efeitos: aparelho fraco (detectado sozinho) ou forçado acima. */
    val leve: Boolean get() = modoLeveForcado || ZarkLeve.ativo

    /** O celular pediu para reduzir/remover animações (Opções do desenvolvedor ou Acessibilidade). */
    fun semMovimento(ctx: Context): Boolean = runCatching {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    val fundo = Color(0xFF09090B)
    val fundo2 = Color(0xFF141416)
    val cinza = Color(0xFFA1A1AA)
}

/** true na Android TV / TV Box (lá nada desta tela muda). */
fun ehTv(ctx: Context): Boolean = io.github.axon07.channelbox.system.Aparelho.ehTv(ctx.resources.configuration)

private val suave = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)

/** Símbolo play arredondado com o "Z" dentro, no quadrado 0..120 (igual ao ícone do app). */
private fun caminhoPlay(esc: Float, dx: Float, dy: Float) = Path().apply {
    fun p(x: Float, y: Float) = Offset(dx + x * esc, dy + y * esc)
    val a = p(34f, 22f); moveTo(a.x, a.y)
    val c1 = p(28f, 19f); val b = p(28f, 26f); quadraticBezierTo(c1.x, c1.y, b.x, b.y)
    val d = p(28f, 94f); lineTo(d.x, d.y)
    val c2 = p(28f, 101f); val e = p(34f, 98f); quadraticBezierTo(c2.x, c2.y, e.x, e.y)
    val f = p(98f, 64f); lineTo(f.x, f.y)
    val c3 = p(104f, 60f); val g = p(98f, 56f); quadraticBezierTo(c3.x, c3.y, g.x, g.y)
    close()
}

private fun caminhoZ(esc: Float, dx: Float, dy: Float) = Path().apply {
    moveTo(dx + 44f * esc, dy + 44f * esc)
    lineTo(dx + 68f * esc, dy + 44f * esc)
    lineTo(dx + 44f * esc, dy + 76f * esc)
    lineTo(dx + 68f * esc, dy + 76f * esc)
}

/**
 * Abertura cinematográfica do celular: pontos de luz → contorno desenhado → preenchimento →
 * reflexo → nome → frase → sai com escala e transparência, mostrando a tela que já carregou por baixo
 * (login ou tela inicial). Não segura o carregamento do app: tudo carrega em paralelo.
 */
@Composable
fun ZarkAberturaAnimada(onFim: () -> Unit) {
    val ctx = LocalContext.current
    val semMov = remember { ZarkAnimacao.semMovimento(ctx) }
    val leve = ZarkAnimacao.leve
    val total = remember {
        val base = if (leve) minOf(ZarkAnimacao.duracaoMs, 1100) else ZarkAnimacao.duracaoMs
        (base / ZarkAnimacao.velocidade.coerceIn(0.5f, 3f)).toInt().coerceIn(600, 1500)
    }
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (semMov) { t.snapTo(0.8f); delay(500); onFim(); return@LaunchedEffect }
        t.animateTo(1f, tween(total, easing = LinearEasing))
        onFim()
    }
    AberturaQuadro(t.value, leve)
}

/**
 * Um quadro da abertura no instante [t] (0 a 1). Sem estado: a animação só avança o [t], e as capturas automáticas
 * desenham os quadros principais com este mesmo código.
 *  0,00–0,35  feixe vermelho atravessa a tela (horizontal, do centro para as bordas)
 *  0,08–0,40  contorno do triângulo desenhado
 *  0,32–0,50  triângulo preenche de vermelho; o "Z" aparece
 *  0,46–0,64  reflexo de luz passa pelo símbolo
 *  0,52–0,70  nome; 0,62–0,78 frase
 *  0,86–1,00  sai com leve aproximação e transparência, mostrando a tela que já carregou por baixo
 */
@Composable
internal fun AberturaQuadro(t: Float, leve: Boolean, comFundo: Boolean = true) {
    fun fase(a: Float, b: Float) = suave.transform(((t - a) / (b - a)).coerceIn(0f, 1f))
    val saida = fase(0.86f, 1f)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { val z = 1f + 0.03f * fase(0.45f, 0.86f) + 0.06f * saida; alpha = 1f - saida; scaleX = z; scaleY = z }
            .then(if (comFundo) Modifier.background(ZarkAnimacao.fundo) else Modifier)
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        // Feixe vermelho: uma faixa de luz horizontal na altura do símbolo, que abre do centro e depois se apaga.
        Canvas(Modifier.fillMaxSize()) {
            val abre = fase(0.0f, 0.30f)
            val apaga = 1f - fase(0.40f, 0.70f)
            if (abre > 0f && apaga > 0f) {
                val cy = size.height / 2f - 34.dp.toPx()
                val meia = size.width / 2f * abre
                val cx = size.width / 2f
                val alto = (if (leve) 2.dp else 3.dp).toPx()
                // halo suave (elipse com gradiente radial: sem bordas retas)
                if (!leve && meia > 1f) scale(1f, 0.16f, pivot = Offset(cx, cy)) {
                    drawCircle(
                        Brush.radialGradient(listOf(ZarkAnimacao.corEfeito.copy(alpha = 0.30f * apaga), Color.Transparent), center = Offset(cx, cy), radius = meia),
                        radius = meia, center = Offset(cx, cy),
                    )
                }
                // linha do feixe: forte no centro, sumindo nas pontas
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, ZarkAnimacao.corBrilho.copy(alpha = apaga), Color.White.copy(alpha = apaga), ZarkAnimacao.corBrilho.copy(alpha = apaga), Color.Transparent), startX = cx - meia, endX = cx + meia),
                    topLeft = Offset(cx - meia, cy - alto / 2), size = androidx.compose.ui.geometry.Size(meia * 2, alto),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val zoom = 0.9f + 0.1f * fase(0.08f, 0.55f)
            Canvas(Modifier.size(110.dp).graphicsLayer { scaleX = zoom; scaleY = zoom }) {
                val esc = size.minDimension / 120f
                val tri = caminhoPlay(esc, 0f, 0f)
                val z = caminhoZ(esc, 0f, 0f)
                val mTri = PathMeasure().apply { setPath(tri, false) }
                val mZ = PathMeasure().apply { setPath(z, false) }
                // 1) contorno sendo desenhado (traçado vetorial)
                val pTri = Path().also { mTri.getSegment(0f, mTri.length * fase(0.08f, 0.40f), it, true) }
                drawPath(pTri, ZarkAnimacao.corBrilho, style = Stroke(2.5f * esc, cap = StrokeCap.Round, join = StrokeJoin.Round))
                // 2) preenchimento com a cor original
                val enche = fase(0.32f, 0.50f)
                if (enche > 0f) drawPath(tri, ZarkAnimacao.corEfeito, alpha = enche)
                // 3) "Z" branco
                val pZ = Path().also { mZ.getSegment(0f, mZ.length * fase(0.30f, 0.48f), it, true) }
                drawPath(pZ, Color.White, style = Stroke(7f * esc, cap = StrokeCap.Round, join = StrokeJoin.Round))
                // 4) reflexo de luz percorrendo o símbolo
                val r = fase(0.46f, 0.64f)
                if (!leve && ZarkAnimacao.intensidadeBrilho > 0f && r > 0f && r < 1f) {
                    val x = -40f * esc + r * 200f * esc
                    clipPath(tri) {
                        drawRect(
                            Brush.linearGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = ZarkAnimacao.intensidadeBrilho), Color.Transparent),
                                start = Offset(x - 22f * esc, 0f), end = Offset(x + 22f * esc, 12f * esc),
                            )
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            val nome = fase(0.52f, 0.70f)
            Row(Modifier.graphicsLayer { alpha = nome; translationY = (1f - nome) * 8.dp.toPx() }) {
                Text(ZarkAnimacao.nomeParte1, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, letterSpacing = (4f * (1f - nome)).sp)
                Text(ZarkAnimacao.nomeParte2, color = ZarkAnimacao.corEfeito, fontSize = 32.sp, fontWeight = FontWeight.Black, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, letterSpacing = (4f * (1f - nome)).sp)
            }
            Spacer(Modifier.height(8.dp))
            val frase = fase(0.62f, 0.78f)
            Text(ZarkAnimacao.frase, color = ZarkAnimacao.cinza, fontSize = 13.sp, modifier = Modifier.graphicsLayer { alpha = frase })
        }
    }
}

/**
 * Fundo do login no celular: preto com gradiente discreto e raios vermelhos que piscam.
 * Leve: redesenha ~8 vezes por segundo (não a 60 FPS). Em aparelho fraco, com animações
 * desligadas ou com o efeito desligado no painel acima, fica só o fundo parado.
 */
@Composable
fun FundoEletrico(sobreposto: Boolean = false) {
    val ctx = LocalContext.current
    val anima = remember { ZarkAnimacao.efeitoEletrico && !ZarkAnimacao.leve && !ZarkAnimacao.semMovimento(ctx) }
    var semente by remember { mutableLongStateOf(1L) }
    val ciclo = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    if (anima) LaunchedEffect(Unit) {
        // Só anima com o app aberto na frente: minimizado não gasta bateria.
        ciclo.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) { delay(160); semente = Random.nextLong() }
        }
    }
    val pontos = remember {
        val n = if (ZarkAnimacao.leve || !ZarkAnimacao.particulasNoLogin) 0 else ZarkAnimacao.particulas / 2
        List(n) { floatArrayOf(Random.nextFloat(), Random.nextFloat(), 1f + Random.nextFloat() * 2f) }
    }
    Box(if (sobreposto) Modifier.fillMaxSize() else Modifier.fillMaxSize().background(ZarkAnimacao.fundo)) {
        if (!sobreposto) FundoRiscosVermelhos()
        if (anima) Canvas(Modifier.fillMaxSize()) {
            val rnd = Random(semente)
            val w = size.width
            fun raio(y0: Float, larg: Float, cor: Color) {
                val p = Path().apply { moveTo(0f, y0) }
                var x = 0f
                while (x < w) {
                    x += w * (0.04f + rnd.nextFloat() * 0.06f)
                    p.lineTo(x, y0 + (rnd.nextFloat() - 0.5f) * size.height * 0.1f)
                }
                val alfa = 0.15f + rnd.nextFloat() * 0.3f
                drawPath(p, cor.copy(alpha = alfa), style = Stroke(larg))
            }
            raio(size.height * (0.24f + rnd.nextFloat() * 0.06f), 1.6f * density, ZarkAnimacao.corEfeito)
            raio(size.height * (0.32f + rnd.nextFloat() * 0.08f), 1f * density, ZarkAnimacao.corBrilho)
            pontos.forEach { (x, y, r) ->
                drawCircle(Color.White, r * density / 2f, Offset(x * w, y * size.height), alpha = 0.1f + rnd.nextFloat() * 0.3f)
            }
        }
    }
}
