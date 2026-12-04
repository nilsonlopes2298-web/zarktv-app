package io.github.axon07.channelbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ZarkTV — Design System.
 * Uma fonte só de cores, espaços, cantos, tipos de texto e componentes para todas as telas
 * (ZarkTV, ZarkTV TV, ZarkTV Mobile, ZarkPlay). Plano, escuro, vermelho só onde importa;
 * sem brilho, sombra ou gradiente pesado. Foco de TV = borda branca + leve clareada (visível de longe).
 */
object ZarkCores {
    val Fundo = Color(0xFF08090B)
    val Superficie = Color(0xFF16171C)
    val Superficie2 = Color(0xFF1F2027)      // elevada (cartões selecionados, campos)
    val Vermelho = Color(0xFFFF1734)
    val VermelhoSuave = Color(0x33FF1734)    // fundos de destaque discretos
    val Texto = Color(0xFFFFFFFF)
    val Texto2 = Color(0xFFA1A1AA)
    val Texto3 = Color(0xFF71717A)
    val Borda = Color(0x1AFFFFFF)
    val Sucesso = Color(0xFF22C55E)
    val Alerta = Color(0xFFFBBF24)
    val Foco = Color(0xFFFFFFFF)
}

/** Espaços: múltiplos de 4. */
object ZarkEspaco {
    val xs = 4.dp; val s = 8.dp; val m = 12.dp; val l = 16.dp; val xl = 24.dp; val xxl = 32.dp
}

/** Cantos. */
object ZarkCanto {
    val pequeno = RoundedCornerShape(8.dp)
    val medio = RoundedCornerShape(12.dp)
    val grande = RoundedCornerShape(16.dp)
    val pilula = RoundedCornerShape(50)
}

/** Tamanhos de texto (sp): título de tela, seção, corpo, legenda. TV usa a escala maior. */
object ZarkTipo {
    fun titulo(tv: Boolean = false) = if (tv) 26.sp else 20.sp
    fun secao(tv: Boolean = false) = if (tv) 20.sp else 16.sp
    fun corpo(tv: Boolean = false) = if (tv) 17.sp else 14.sp
    fun legenda(tv: Boolean = false) = if (tv) 14.sp else 12.sp
}

/** Botão principal (vermelho) ou secundário (superfície). Funciona no toque e no controle remoto. */
@Composable
fun ZarkBotao(
    texto: String,
    modifier: Modifier = Modifier,
    principal: Boolean = true,
    icone: ImageVector? = null,
    tv: Boolean = false,
    onClick: () -> Unit,
) {
    var foco by remember { mutableStateOf(false) }
    Row(
        modifier.clip(ZarkCanto.medio)
            .background(if (principal) ZarkCores.Vermelho else if (foco) ZarkCores.Superficie2 else ZarkCores.Superficie)
            .border(if (foco) 2.dp else 1.dp, if (foco) ZarkCores.Foco else if (principal) ZarkCores.Vermelho else ZarkCores.Borda, ZarkCanto.medio)
            .onFocusChanged { foco = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = if (tv) 22.dp else 16.dp, vertical = if (tv) 14.dp else 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icone != null) {
            AppIcon(icone, tint = ZarkCores.Texto, size = if (tv) 20.dp else 17.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(texto, color = ZarkCores.Texto, fontSize = ZarkTipo.corpo(tv), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Pílula de filtro (campeonatos, gêneros, categorias). */
@Composable
fun ZarkPilula(texto: String, selecionada: Boolean, modifier: Modifier = Modifier, tv: Boolean = false, onClick: () -> Unit) {
    var foco by remember { mutableStateOf(false) }
    Text(
        texto, color = ZarkCores.Texto, fontSize = ZarkTipo.legenda(tv) * 1.08f, maxLines = 1,
        fontWeight = if (selecionada) FontWeight.SemiBold else FontWeight.Normal,
        modifier = modifier.clip(ZarkCanto.pilula)
            .background(if (selecionada) ZarkCores.Vermelho else ZarkCores.Superficie)
            .border(if (foco) 2.dp else 1.dp, if (foco) ZarkCores.Foco else if (selecionada) ZarkCores.Vermelho else ZarkCores.Borda, ZarkCanto.pilula)
            .onFocusChanged { foco = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (tv) 10.dp else 8.dp),
    )
}

/** Cartão de superfície com borda discreta; com foco (TV) ganha a borda branca. */
@Composable
fun ZarkCartao(
    modifier: Modifier = Modifier,
    destaque: Boolean = false,
    onClick: (() -> Unit)? = null,
    conteudo: @Composable () -> Unit,
) {
    var foco by remember { mutableStateOf(false) }
    Box(
        modifier.clip(ZarkCanto.medio)
            .background(if (foco) ZarkCores.Superficie2 else ZarkCores.Superficie)
            .border(if (foco) 2.dp else 1.dp, if (foco) ZarkCores.Foco else if (destaque) ZarkCores.Vermelho.copy(alpha = 0.5f) else ZarkCores.Borda, ZarkCanto.medio)
            .onFocusChanged { foco = it.isFocused }
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) { conteudo() }
}

/** Título de seção com ação opcional à direita ("Ver tudo"). */
@Composable
fun ZarkTituloSecao(texto: String, modifier: Modifier = Modifier, tv: Boolean = false, acao: String? = null, onAcao: () -> Unit = {}) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(texto, color = ZarkCores.Texto, fontSize = ZarkTipo.secao(tv), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (acao != null) Text(acao, color = ZarkCores.Texto2, fontSize = ZarkTipo.legenda(tv), modifier = Modifier.clip(ZarkCanto.pequeno).clickable(onClick = onAcao).padding(6.dp))
    }
}

/** Selo pequeno (AO VIVO, NOVO, 4K…). */
@Composable
fun ZarkSelo(texto: String, cor: Color = ZarkCores.Vermelho, modifier: Modifier = Modifier) {
    Text(
        texto, color = ZarkCores.Texto, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(4.dp)).background(cor).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Faixa de aviso honesto (sem conexão, dados atrasados). */
@Composable
fun ZarkAviso(texto: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(ZarkCanto.pequeno).background(ZarkCores.Alerta.copy(alpha = 0.12f)).border(1.dp, ZarkCores.Alerta.copy(alpha = 0.35f), ZarkCanto.pequeno).padding(10.dp)) {
        Text(texto, color = ZarkCores.Alerta, fontSize = 12.sp)
    }
}
