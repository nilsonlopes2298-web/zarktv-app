package io.github.axon07.channelbox.player

import android.content.Context
import io.github.axon07.channelbox.data.RefreshState
import io.github.axon07.channelbox.ui.TvViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * ZarkTV: botão "Enviar diagnóstico". Manda para o painel (ZarkTV Cloud → Diagnósticos) tudo o que o suporte
 * precisa saber deste aparelho: usuário, servidor, endereço do servidor em uso (só o domínio), internet,
 * situação do carregamento, canal atual e o resumo de erros. NUNCA manda a senha.
 * Devolve o código do diagnóstico (para o cliente informar ao suporte) ou null se não conseguiu enviar.
 */
object ZarkDiagEnvio {
    private const val URL = "https://painel.zarktvqx.cfd/checkout/api/diagnostico"

    suspend fun enviar(ctx: Context, vm: TvViewModel): String? = withContext(Dispatchers.IO) {
        runCatching {
            ZarkDiag.iniciar(ctx)
            val pl = vm.settings.value?.playlists?.firstOrNull { it.enabled }
            val dominio = runCatching { java.net.URI(pl?.xtServer.orEmpty().let { if ("://" in it) it else "http://$it" }).host }.getOrNull().orEmpty()
            val mbs = runCatching { vm.player.velocidadeMBs() }.getOrDefault(0.0)
            val carga = when (val r = vm.refreshState.value) {
                is RefreshState.Failed -> "Falhou: ${r.message}"
                is RefreshState.Running -> "Carregando: ${r.message}"
                is RefreshState.Done -> "Carregado"
                else -> "Parado"
            }
            val corpo = buildJsonObject {
                put("usuario", pl?.xtUser.orEmpty())
                put("servidor", pl?.name.orEmpty())
                put("dns", dominio)
                put("internet", String.format(java.util.Locale("pt", "BR"), "%.0f Mb/s", mbs * 8))
                put("canais", vm.allChannels.value.size)
                put("carregamento", carga.take(200))
                put("canalAtual", vm.current.value?.name.orEmpty())
                put("app", io.github.axon07.channelbox.BuildConfig.VERSION_NAME)
                put("versao", io.github.axon07.channelbox.BuildConfig.APARELHO)
                put("aparelho", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}")
                put("texto", ZarkDiag.texto(ctx, io.github.axon07.channelbox.BuildConfig.VERSION_NAME, mbs).take(1500))
            }
            val http = vm.zarkHttp.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
            http.newCall(
                Request.Builder().url(URL).post(corpo.toString().toRequestBody("application/json".toMediaType())).build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val j = Json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject
                (j?.get("codigo") as? JsonPrimitive)?.content
            }
        }.getOrNull()
    }
}
