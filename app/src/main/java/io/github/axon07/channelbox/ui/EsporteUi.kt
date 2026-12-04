package io.github.axon07.channelbox.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/*
 * Componentes esportivos compartilhados (celular, TV e ZarkPlay).
 * Todos funcionam sem internet: escudo e símbolo de campeonato têm uma versão desenhada (cores + iniciais)
 * que aparece enquanto a imagem real carrega ou quando a fonte não manda imagem.
 */

/** Duas cores estáveis por nome (o mesmo time sempre com as mesmas cores). */
private fun coresDoNome(nome: String): Pair<Color, Color> {
    val paleta = listOf(
        Color(0xFFB91C1C) to Color(0xFF111111), Color(0xFF15803D) to Color(0xFFFFFFFF), Color(0xFF1D4ED8) to Color(0xFFFFFFFF),
        Color(0xFF111111) to Color(0xFFFFFFFF), Color(0xFFF59E0B) to Color(0xFF111111), Color(0xFF7C3AED) to Color(0xFFFFFFFF),
        Color(0xFF0E7490) to Color(0xFFFFFFFF), Color(0xFFBE123C) to Color(0xFFFFFFFF), Color(0xFF334155) to Color(0xFFF8FAFC),
    )
    return paleta[(nome.lowercase().hashCode() and 0x7fffffff) % paleta.size]
}

private fun iniciais(nome: String): String {
    val partes = nome.trim().split(Regex("\\s+")).filter { it.isNotEmpty() && it.lowercase() !in setOf("de", "da", "do", "fc", "ec", "sc", "cf") }
    return when {
        partes.isEmpty() -> "?"
        partes.size == 1 -> partes[0].take(3).uppercase()
        else -> (partes[0].take(1) + partes[1].take(1)).uppercase()
    }
}

/** Escudo: a imagem da fonte por cima de um escudo desenhado (cores do time + iniciais). */
@Composable
fun Escudo(url: String?, nome: String, tamanho: Int, modifier: Modifier = Modifier) {
    val (cor1, cor2) = remember(nome) { coresDoNome(nome) }
    // Logo que não carregou (sem internet, link quebrado): fica o escudo desenhado, nunca um buraco vazio.
    var falhou by remember(url) { mutableStateOf(false) }
    Box(modifier.size(tamanho.dp), contentAlignment = Alignment.Center) {
        if (url == null || falhou) {
            Canvas(Modifier.size(tamanho.dp)) {
                val w = size.width; val h = size.height
                val p = Path().apply {
                    moveTo(w * 0.5f, h * 0.04f); lineTo(w * 0.92f, h * 0.18f); lineTo(w * 0.88f, h * 0.58f)
                    quadraticBezierTo(w * 0.82f, h * 0.84f, w * 0.5f, h * 0.97f)
                    quadraticBezierTo(w * 0.18f, h * 0.84f, w * 0.12f, h * 0.58f); lineTo(w * 0.08f, h * 0.18f); close()
                }
                drawPath(p, cor1)
                drawPath(p, Color.White.copy(alpha = 0.85f), style = Stroke(width = w * 0.05f))
                drawRect(cor2.copy(alpha = 0.18f), topLeft = Offset(w * 0.12f, h * 0.36f), size = androidx.compose.ui.geometry.Size(w * 0.76f, h * 0.12f))
            }
            Text(iniciais(nome), color = cor2, fontSize = (tamanho * 0.28f).sp, fontWeight = FontWeight.Black, maxLines = 1)
        } else AsyncImage(url, nome, modifier = Modifier.size(tamanho.dp), onError = { falhou = true })
    }
}

/** Símbolo do campeonato: logo da fonte ou um selo redondo com a sigla. */
@Composable
fun LigaSimbolo(url: String?, nome: String, tamanho: Int = 18) {
    var falhou by remember(url) { mutableStateOf(false) }
    if (url != null && !falhou) AsyncImage(url, nome, modifier = Modifier.size(tamanho.dp), onError = { falhou = true })
    else {
        val (cor, _) = remember(nome) { coresDoNome(nome + "liga") }
        val sigla = remember(nome) {
            nome.split(Regex("\\s+")).filter { it.firstOrNull()?.isLetter() == true }.take(2).joinToString("") { it.take(1) }.uppercase()
        }
        Box(Modifier.size(tamanho.dp).clip(CircleShape).background(cor), contentAlignment = Alignment.Center) {
            Text(sigla, color = Color.White, fontSize = (tamanho * 0.42f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/**
 * Fundo de estádio desenhado (vetor, sem imagem baixada): arquibancada escura, gramado em perspectiva,
 * linhas do campo e refletores discretos. Leve para aparelhos antigos e sem direitos de terceiros.
 */
@Composable
fun FundoEstadio(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0B0D12), Color(0xFF12161F), Color(0xFF0B0D12))))
        // Arquibancada: faixas escuras com pontinhos (público) bem discretos.
        for (i in 0 until 5) {
            val y = h * (0.10f + i * 0.07f)
            drawRect(Color.White.copy(alpha = 0.025f + i * 0.006f), topLeft = Offset(0f, y), size = androidx.compose.ui.geometry.Size(w, h * 0.04f))
        }
        // Refletores.
        // Ficam fora do quadro (acima da borda): só o brilho aparece, sem pontos sobre o texto do campeonato.
        for (x in listOf(0.08f, 0.36f, 0.64f, 0.92f)) {
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), center = Offset(w * x, -h * 0.02f), radius = w * 0.18f), radius = w * 0.18f, center = Offset(w * x, -h * 0.02f))
        }
        // Gramado em perspectiva.
        val topo = h * 0.50f
        val campo = Path().apply { moveTo(w * 0.18f, topo); lineTo(w * 0.82f, topo); lineTo(w * 1.15f, h); lineTo(-w * 0.15f, h); close() }
        drawPath(campo, Brush.verticalGradient(listOf(Color(0xFF0F2A17), Color(0xFF14361E)), startY = topo, endY = h))
        val linha = Color.White.copy(alpha = 0.12f)
        drawPath(campo, linha, style = Stroke(width = 2f))
        drawLine(linha, Offset(w * 0.5f, topo), Offset(w * 0.5f, h), strokeWidth = 2f)
        drawOval(linha, topLeft = Offset(w * 0.40f, h * 0.66f), size = androidx.compose.ui.geometry.Size(w * 0.20f, h * 0.12f), style = Stroke(width = 2f))
        // Véu escuro embaixo para o texto ler bem.
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE608090B)), startY = h * 0.35f, endY = h))
    }
}
