package io.github.axon07.channelbox

import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import io.github.axon07.channelbox.data.AppDatabase
import io.github.axon07.channelbox.data.NetworkSettings
import io.github.axon07.channelbox.data.Recorder
import io.github.axon07.channelbox.data.RecordingStorage
import io.github.axon07.channelbox.data.SettingsStore
import io.github.axon07.channelbox.data.TvRepository
import io.github.axon07.channelbox.data.Updater
import io.github.axon07.channelbox.data.UserAgent
import io.github.axon07.channelbox.data.createHttpClient
import io.github.axon07.channelbox.system.RefreshWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class App : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // ZarkTV: se o app fechar por erro, guarda o motivo e manda para o painel na próxima abertura.
        io.github.axon07.channelbox.player.ZarkRelatorio.vigiarTravamentos(this)
        io.github.axon07.channelbox.ui.ZarkLeve.detectar(this)
        io.github.axon07.channelbox.ui.ZarkLayout.atualizar(this)
        io.github.axon07.channelbox.data.ZarkEsportes.iniciar(this)
        // ZarkTV: refaz os avisos dos jogos marcados (o Android apaga os alarmes quando o aparelho reinicia).
        runCatching {
            io.github.axon07.channelbox.data.ZarkLembretes.lista(this).filter { !it.id.startsWith("epg:") }
                .forEach { io.github.axon07.channelbox.system.LembreteJogo.agendar(this, it.id, it.inicio, it.titulo) }
        }
        val settings = SettingsStore(this)
        // Network options (proxy, DNS, user agent) are read once here; changing them restarts the app.
        val network = runBlocking { settings.current().network }
        UserAgent.apply(network.userAgent)
        container = AppContainer(this, settings, network)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        // The chosen language, before the first screen draws (English needs nothing).
        runCatching {
            val code = kotlinx.coroutines.runBlocking { container.settings.current().language }
            if (code != "en") io.github.axon07.channelbox.ui.I18n.load(this, code)
        }
        scope.launch {
            RefreshWorker.schedule(this@App, container.settings.current().refreshHours)
            container.recorder.tidyUp()
        }
        // "Start when the box wakes up": the screen-on broadcast only reaches running apps, so it's
        // listened for here (the app is kept around in the background on most boxes).
        val wake = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                scope.launch {
                    if (container.settings.current().startOnWake) {
                        io.github.axon07.channelbox.system.SetTopBox.bringToFront(this@App, listOf(1_500L, 2_500L, 4_000L))
                    }
                }
            }
        }
        val filter = android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_ON)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(wake, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(wake, filter)
    }

    /**
     * Logos and posters go through the app's HTTP client (proxy / DNS / user agent) and are kept on
     * the device, so each picture is downloaded once. Many IPTV image servers send "don't cache"
     * headers, which would otherwise make every scroll download them again; those are ignored.
     * The cache is capped (small devices) and Android may clear it when space runs low.
     */
    /** Pouca memória no aparelho: cai para o modo leve e esvazia o cache de imagens em memória. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            io.github.axon07.channelbox.ui.ZarkLeve.pressaoDeMemoria()
            runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            // Posters come from slow servers: more downloads at once, and give up sooner on stuck ones.
            .okHttpClient {
                container.http.newBuilder()
                    .dispatcher(okhttp3.Dispatcher().apply {
                        // TV Box fraca: menos imagens baixando ao mesmo tempo (não trava a navegação).
                        val leve = io.github.axon07.channelbox.ui.ZarkLeve.ativo
                        maxRequests = if (leve) 16 else 64
                        maxRequestsPerHost = if (leve) 6 else 16
                    })
                    .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
            }
            .respectCacheHeaders(false)
            .allowRgb565(io.github.axon07.channelbox.ui.ZarkLeve.ativo)
            .crossfade(!io.github.axon07.channelbox.ui.ZarkLeve.ativo)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(io.github.axon07.channelbox.ui.ZarkLeve.fracaoCacheImagens).build() }
            .diskCache {
                DiskCache.Builder()
                    // Igual XCIPTV/IPTV: as capas ficam no armazenamento do aparelho (Android/data/<app>/cache,
                    // no cartão/armazenamento externo quando existe), não junto do app. Sem permissão extra.
                    .directory((externalCacheDir?.takeIf { it.canWrite() } ?: cacheDir).resolve("images"))
                    // Capas guardadas no aparelho: 60 MB (30 MB no modo leve). Antes era 200 MB e o app crescia sozinho.
                    .maxSizeBytes(if (io.github.axon07.channelbox.ui.ZarkLeve.ativo) 30L * 1024 * 1024 else 60L * 1024 * 1024)
                    .build()
            }
            .build()
}

/** Hand-rolled dependency container — small enough that a DI framework isn't worth it. */
class AppContainer(context: Context, val settings: SettingsStore, val startupNetwork: NetworkSettings) {
    val database = AppDatabase.create(context)
    val http = createHttpClient(startupNetwork)
    val repository = TvRepository(database, settings, http).also {
        // ZarkTV: DNS de reserva de cada servidor (config.json do painel) para quando o salvo não carregar.
        it.dnsDoServidor = { nome ->
            io.github.axon07.channelbox.data.ZarkConfig.cached(context)
                .firstOrNull { s -> s.name.equals(nome.trim(), ignoreCase = true) }?.dns.orEmpty()
        }
        // Stalker channels, movies and episodes get a fresh portal link when they're played.
        io.github.axon07.channelbox.data.StreamResolver.stalker = it.stalker
    }
    val storage = RecordingStorage(context, http, settings)
    val recorder = Recorder(context, database, http, storage)
    val updater = Updater(context, http)
    val backup = io.github.axon07.channelbox.data.Backup(context, database, settings)
}

val Context.container: AppContainer get() = (applicationContext as App).container
