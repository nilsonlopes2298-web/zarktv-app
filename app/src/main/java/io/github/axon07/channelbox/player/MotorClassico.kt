package io.github.axon07.channelbox.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import androidx.media3.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.DefaultRenderersFactory
import com.google.android.exoplayer2.ExoPlaybackException
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.ext.okhttp.OkHttpDataSourceFactory
import com.google.android.exoplayer2.extractor.DefaultExtractorsFactory
import com.google.android.exoplayer2.source.MediaSource
import com.google.android.exoplayer2.source.ProgressiveMediaSource
import com.google.android.exoplayer2.source.hls.HlsMediaSource
import com.google.android.exoplayer2.upstream.HttpDataSource
import com.google.android.exoplayer2.video.VideoListener
import io.github.axon07.channelbox.data.StreamSpec
import io.github.axon07.channelbox.data.StreamSpecs
import okhttp3.OkHttpClient

/**
 * ZarkTV: motor clássico para os canais ao vivo — o ExoPlayer 2.13 (código aberto, Apache 2.0), o mesmo
 * motor que o XCIPTV usa. No Fire Stick 4K ele toca Full HD liso no decodificador do aparelho, onde o motor
 * novo (Media3) travava. Filmes e séries continuam no motor novo (áudio/legenda/continuar de onde parou).
 *
 * Só toca, para e avisa o estado; quem decide quando usar é o [TvPlayer].
 */
class MotorClassico(
    private val context: Context,
    private val http: OkHttpClient,
    /** Estado para a tela: true = tocando, false = carregando. */
    private val aoMudar: (tocando: Boolean) -> Unit,
    /** Não conseguiu tocar este canal (o [TvPlayer] tenta no motor novo). */
    private val aoFalhar: (motivo: String) -> Unit,
    /** Outros endereços (DNS) do mesmo servidor no painel + o caminho do Web Play (tv.zarktvqx.cfd/v/…). */
    private val alternativos: (host: String) -> List<String> = { emptyList() },
) {
    /** Endereços que ainda dá para tentar quando o servidor recusa este canal neste DNS. */
    private var hostsRestantes: MutableList<String>? = null
    private val handler = Handler(Looper.getMainLooper())
    private var tela: AspectRatioFrameLayout? = null
    private var superficie: SurfaceView? = null
    private var atual: StreamSpec? = null
    private var urlAtual: String? = null
    private var tentativas = 0
    private var jaTocou = false
    /** Já apareceu imagem neste canal? (senão o vigia religa a tela) */
    private var quadroVisto = false
    private var religadas = 0
    private val vigiaTela = Runnable {
        // Tocando, mas sem nenhuma imagem: a tela foi criada depois do vídeo começar (1º canal ao abrir o app).
        // Religa o vídeo na tela; se mesmo assim não vier imagem, abre o canal de novo.
        if (!quadroVisto && player.playWhenReady && atual != null && player.videoFormat != null && religadas < 1) {
            religadas++
            android.util.Log.w("ZarkClassico", "sem imagem – religando a tela")
            superficie?.let { sv -> player.clearVideoSurface(); player.setVideoSurfaceView(sv) }
            handler.postDelayed({ if (!quadroVisto && player.playWhenReady && atual != null) reabrir() }, 3_000)
        }
    }

    val player: SimpleExoPlayer by lazy {
        SimpleExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true)).build().also { p ->
            p.addListener(object : Player.EventListener {
                override fun onPlaybackStateChanged(state: Int) {
                    when (state) {
                        Player.STATE_READY -> {
                            jaTocou = true; tentativas = 0; aoMudar(true)
                            if (!quadroVisto) { handler.removeCallbacks(vigiaTela); handler.postDelayed(vigiaTela, 2_500) }
                        }
                        Player.STATE_BUFFERING -> aoMudar(false)
                        Player.STATE_ENDED -> reabrir() // ao vivo não termina: o servidor fechou, abre de novo
                        else -> {}
                    }
                }

                // Garantia extra: imagem andando = está tocando (o aviso de "carregando" não pode ficar por cima do vídeo).
                override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) { jaTocou = true; aoMudar(true) } }

                override fun onPlayerError(error: ExoPlaybackException) = erro(error)

                // ZarkTV: canal com áudio que este aparelho não decodifica (Dolby AC3/E-AC3, DTS…): o motor clássico
                // não tem FFmpeg e o canal ficaria mudo. Manda este canal para o motor novo, que tem o FFmpeg.
                override fun onTracksChanged(
                    trackGroups: com.google.android.exoplayer2.source.TrackGroupArray,
                    trackSelections: com.google.android.exoplayer2.trackselection.TrackSelectionArray,
                ) {
                    if (atual == null || trackGroups.length == 0) return
                    fun audio(f: com.google.android.exoplayer2.Format?) =
                        com.google.android.exoplayer2.util.MimeTypes.isAudio(f?.sampleMimeType)
                    val temAudio = (0 until trackGroups.length).any { g ->
                        val grupo = trackGroups.get(g)
                        (0 until grupo.length).any { audio(grupo.getFormat(it)) }
                    }
                    if (!temAudio) return
                    val audioEscolhido = (0 until trackSelections.length).any { i ->
                        val s = trackSelections.get(i) ?: return@any false
                        s.length() > 0 && audio(s.getFormat(0))
                    }
                    if (!audioEscolhido) {
                        android.util.Log.w("ZarkClassico", "áudio sem decodificador neste aparelho – indo para o motor com FFmpeg")
                        handler.post { aoFalhar("áudio sem suporte") }
                    }
                }
            })
            p.addVideoListener(object : VideoListener {
                override fun onVideoSizeChanged(width: Int, height: Int, unappliedRotationDegrees: Int, pixelWidthHeightRatio: Float) {
                    if (height > 0) tela?.setAspectRatio(width * pixelWidthHeightRatio / height)
                }

                override fun onRenderedFirstFrame() {
                    quadroVisto = true
                    handler.removeCallbacks(vigiaTela)
                    if (player.playWhenReady) { jaTocou = true; aoMudar(true) }
                }
            })
        }
    }

    /** A tela onde o motor clássico desenha (SurfaceView, direto para a TV). */
    fun criarTela(ctx: Context): AspectRatioFrameLayout {
        val moldura = AspectRatioFrameLayout(ctx)
        val sv = SurfaceView(ctx).apply { setZOrderMediaOverlay(true) }
        moldura.addView(sv, android.widget.FrameLayout.LayoutParams(-1, -1, android.view.Gravity.CENTER))
        tela = moldura
        superficie = sv
        player.setVideoSurfaceView(sv)
        player.videoFormat?.let { f -> if (f.height > 0) moldura.setAspectRatio(f.width * f.pixelWidthHeightRatio / f.height) }
        return moldura
    }

    fun tocar(spec: StreamSpec) {
        handler.removeCallbacksAndMessages(null)
        atual = spec
        urlAtual = spec.url
        tentativas = 0
        jaTocou = false
        hostsRestantes = null
        religadas = 0
        abrir(spec.url)
    }

    private fun abrir(url: String) {
        val spec = atual ?: return
        urlAtual = url
        val ua = spec.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
            ?: io.github.axon07.channelbox.data.UserAgent.current
        val fabrica = OkHttpDataSourceFactory(http, ua).also { f ->
            f.defaultRequestProperties.set(spec.headers.filterKeys { !it.equals("User-Agent", true) })
        }
        val item = MediaItem.fromUri(Uri.parse(url))
        val fonte: MediaSource = if (url.contains(".m3u8", true) || spec.mime == StreamSpecs.MIME_HLS) {
            HlsMediaSource.Factory(fabrica).setAllowChunklessPreparation(true).createMediaSource(item)
        } else {
            ProgressiveMediaSource.Factory(fabrica, DefaultExtractorsFactory()).createMediaSource(item)
        }
        aoMudar(false)
        quadroVisto = false
        handler.removeCallbacks(vigiaTela)
        player.setMediaSource(fonte)
        player.prepare()
        player.playWhenReady = true
    }

    private fun codigoHttp(e: Throwable?): Int? {
        var c = e
        while (c != null && c !is HttpDataSource.InvalidResponseCodeException) c = c.cause
        return (c as? HttpDataSource.InvalidResponseCodeException)?.responseCode
    }

    private fun erro(e: ExoPlaybackException) {
        android.util.Log.w("ZarkClassico", "erro no motor clássico: ${e.message}", e)
        val url = urlAtual ?: return
        // Erro do decodificador / formato: este canal vai para o motor novo.
        if (e.type == ExoPlaybackException.TYPE_RENDERER) { aoFalhar("decodificador"); return }
        // Canal .ts que não abriu: tenta a versão .m3u8 do mesmo canal (como o motor novo faz).
        if (!jaTocou && tentativas == 0 && Regex("""\.ts(\?|$)""").containsMatchIn(url)) {
            tentativas++
            abrir(url.replace(Regex("""\.ts(\?|$)"""), ".m3u8$1"))
            return
        }
        // Servidor recusou neste endereço (403 etc.): tenta o mesmo canal nos outros DNS do painel e, por último,
        // pelo servidor do Web Play (que funciona mesmo quando o aparelho é barrado).
        val codigo = codigoHttp(e)
        if (codigo != null && codigo in setOf(401, 403, 404, 451, 456, 458)) {
            val host = Regex("""^(https?://[^/]+)""").find(url)?.value
            if (hostsRestantes == null && host != null) {
                hostsRestantes = alternativos(host).filter { !it.equals(host, true) }.distinct().toMutableList()
            }
            val prox = hostsRestantes?.removeFirstOrNull()
            if (prox != null && host != null) {
                android.util.Log.w("ZarkClassico", "servidor recusou ($codigo) em $host – tentando $prox (${hostsRestantes?.size} restantes)")
                abrir(url.replaceFirst(host, prox.trimEnd('/')))
                return
            }
        }
        tentativas++
        if (tentativas > 6) { aoFalhar("servidor (${codigoHttp(e) ?: e.type})"); return }
        // Servidor recusou / caiu / internet oscilou: espera um pouco e abre de novo, sem mostrar erro.
        aoMudar(false)
        handler.postDelayed({ reabrir() }, 1_500L * tentativas)
    }

    private fun reabrir() { urlAtual?.let { abrir(it) } }

    val tocando: Boolean get() = player.isPlaying

    fun pausar() { player.playWhenReady = false }
    fun continuar() { player.playWhenReady = true }

    fun parar() {
        handler.removeCallbacksAndMessages(null)
        atual = null
        urlAtual = null
        player.stop()
        player.clearMediaItems()
    }

    fun liberar() {
        handler.removeCallbacksAndMessages(null)
        player.release()
    }
}
