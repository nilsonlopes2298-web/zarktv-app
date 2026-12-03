package io.github.axon07.channelbox.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.axon07.channelbox.data.ChannelEntity

/**
 * ZarkTV: "Modo simples" (ideia do "Boomer mode" do IPVIO Stream) para quem só quer ver TV — pais, avós.
 * Tela inicial só com os canais em blocos grandes; OK abre o canal; no canal ◀ ▶ trocam de canal e
 * Voltar volta para os blocos. Só na TV. Liga/desliga em Configurações → Tela e tamanho.
 */
object ModoSimples {
    val ativo = mutableStateOf(false)

    fun carregar(c: Context) {
        ativo.value = c.getSharedPreferences("zarktv", Context.MODE_PRIVATE).getBoolean("modo_simples", false)
    }

    fun salvar(c: Context, on: Boolean) {
        c.getSharedPreferences("zarktv", Context.MODE_PRIVATE).edit().putBoolean("modo_simples", on).apply()
        ativo.value = on
    }
}

@Composable
fun InicioSimples(canais: List<ChannelEntity>, onCanal: (ChannelEntity) -> Unit, onSair: () -> Unit) {
    val primeiro = remember { FocusRequester() }
    LaunchedEffect(canais.isNotEmpty()) { if (canais.isNotEmpty()) runCatching { primeiro.requestFocus() } }
    Column(Modifier.fillMaxSize().background(Color(0xFF0A0A0A)).padding(horizontal = 40.dp, vertical = 24.dp)) {
        Text("Escolha o canal e aperte OK", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("No canal: ◀ ▶ trocam de canal · Voltar volta para cá", color = Color(0xB3FFFFFF), fontSize = 16.sp)
        Spacer(Modifier.height(16.dp))
        if (canais.isEmpty()) {
            Text("Os canais ainda estão carregando…", color = Color.White, fontSize = 20.sp)
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = PaddingValues(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(canais.size, key = { canais[it].id }) { i ->
                val ch = canais[i]
                BlocoSimples(Modifier.then(if (i == 0) Modifier.focusRequester(primeiro) else Modifier), onClick = { onCanal(ch) }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ChannelLogo(ch.logoUrl, ch.name, Modifier.height(64.dp).fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Text(
                            ch.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            item(key = "sair") {
                BlocoSimples(Modifier, onClick = onSair) {
                    Text("Sair do modo simples", color = Color(0xB3FFFFFF), fontSize = 16.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun BlocoSimples(modifier: Modifier, onClick: () -> Unit, conteudo: @Composable () -> Unit) {
    var foco by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier.height(150.dp).onFocusChanged { foco = it.isFocused }
            .border(if (foco) 4.dp else 0.dp, if (foco) Color.White else Color.Transparent, RoundedCornerShape(16.dp)),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(16.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color(0xFF1C1C1F), focusedContainerColor = Color(0xFFB00710)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) { conteudo() }
    }
}
