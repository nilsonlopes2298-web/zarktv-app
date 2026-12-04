package io.github.axon07.channelbox.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.axon07.channelbox.App
import io.github.axon07.channelbox.data.RefreshState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Capturas com o app de verdade (classe App, ViewModel real, banco vazio, sem internet): a tela de entrada é a mesma
 * que o cliente vê. Servidores do painel não chegam no teste, então a lista aparece vazia/carregando.
 */
abstract class CapturasAppBase(private val sufixo: String) {
    @get:Rule val regra = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun salvar(nome: String) {
        regra.waitForIdle()
        regra.mainClock.advanceTimeBy(1_500)
        var bmp: Bitmap? = null
        regra.runOnUiThread {
            val v = regra.activity.window.decorView.rootView
            bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        val dir = File("build/capturas").apply { mkdirs() }
        File(dir, "$nome-$sufixo.png").outputStream().use { bmp!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun a01_login() {
        val app = regra.activity.application as App
        val vm = TvViewModel(app)
        regra.setContent { ZarkLoginScreen(vm, RefreshState.Idle, {}, {}) }
        salvar("a01-login")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "w411dp-h891dp-xxhdpi")
class CapturasAppCelularTest : CapturasAppBase("411x891")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "w960dp-h540dp-land-xhdpi")
class CapturasAppTvTest : CapturasAppBase("tv960x540")
