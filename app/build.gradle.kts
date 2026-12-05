import java.time.Duration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Release builds get their version from the git tag (see .github/workflows/release.yml):
//   ./gradlew assembleRelease -PappVersionName=0.2.0   ->  versionName 0.2.0, versionCode 200
val appVersionName = (findProperty("appVersionName") as String?)?.removePrefix("v") ?: "0.1.0"
val appVersionCode = appVersionName.split('.', '-').take(3).map { it.toIntOrNull() ?: 0 }
    .let { (it + listOf(0, 0, 0)).take(3) }
    .let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }
    .coerceAtLeast(1)

// The permanent release key comes from environment variables (GitHub secrets in CI).
val releaseKeystore: String? = System.getenv("SIGNING_KEYSTORE_PATH")

android {
    namespace = "io.github.axon07.channelbox"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.axon07.channelbox"
        // 21 = Android 5.0, so old/cheap Android TV boxes still work.
        minSdk = 21
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        // GitHub repo the in-app updater checks for new releases.
        buildConfigField("String", "UPDATE_REPO", "\"nilsonlopes2298-web/zarktv-app\"")
        // Motor esportivo: vazio = segue a chave "esportes" do config.json (padrão: desligado).
        buildConfigField("String", "ESPORTES_URL", "\"\"")
        buildConfigField("boolean", "HOMOLOG", "false")
    }

    // ZarkTV: três versões do mesmo código.
    //  - unico  = o app que os clientes já usam (mesmo pacote, celular + TV num APK só). NÃO MUDA.
    //  - tv     = ZarkTV TV (TV Box, Android TV, Fire Stick): sempre no modo controle remoto.
    //  - mobile = ZarkTV Mobile (celular e tablet): toque, gira a tela, janelinha (PiP).
    // TV e Mobile têm pacote próprio, então instalam ao lado do app atual sem substituir nada.
    flavorDimensions += "aparelho"
    productFlavors {
        create("unico") {
            dimension = "aparelho"
            buildConfigField("String", "PRODUTO", "\"zarktv\"")
            // applicationId continua io.github.axon07.channelbox (atualiza por cima do app dos clientes)
            buildConfigField("String", "APARELHO", "\"auto\"")
            buildConfigField("String", "APK_NOME", "\"zarktv.apk\"")
            buildConfigField("String", "VERSAO_JSON", "\"version.json\"")
        }
        create("tv") {
            dimension = "aparelho"
            buildConfigField("String", "PRODUTO", "\"zarktv\"")
            applicationId = "cfd.zarktvqx.tv"
            buildConfigField("String", "APARELHO", "\"tv\"")
            buildConfigField("String", "APK_NOME", "\"zarktv-tv.apk\"")
            buildConfigField("String", "VERSAO_JSON", "\"version-tv.json\"")
        }
        create("zarkplay") {
            // ZarkPlay: app no estilo XCIPTV (menu de blocos, guia, catch up, multitela, gravações),
            // mesma base e mesmo painel ZarkTV Cloud. Pacote próprio: instala ao lado do ZarkTV.
            dimension = "aparelho"
            buildConfigField("String", "PRODUTO", "\"zarkplay\"")
            applicationId = "cfd.zarktvqx.zarkplay"
            buildConfigField("String", "APARELHO", "\"auto\"")
            buildConfigField("String", "APK_NOME", "\"zarkplay.apk\"")
            buildConfigField("String", "VERSAO_JSON", "\"version-zarkplay.json\"")
        }
        create("mobile") {
            dimension = "aparelho"
            buildConfigField("String", "PRODUTO", "\"zarktv\"")
            applicationId = "cfd.zarktvqx.mobile"
            buildConfigField("String", "APARELHO", "\"mobile\"")
            buildConfigField("String", "APK_NOME", "\"zarktv-mobile.apk\"")
            buildConfigField("String", "VERSAO_JSON", "\"version-mobile.json\"")
        }
    }

    signingConfigs {
        // Chave FIXA só dos APKs de homologação (teste): assim cada APK novo instala por cima do anterior
        // sem apagar login e histórico. Não serve para o app oficial (que usa a chave permanente do release).
        create("homologTeste") {
            storeFile = file("homolog-teste.keystore")
            storePassword = "homologteste"
            keyAlias = "homolog"
            keyPassword = "homologteste"
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // ZarkTV: R8 ligado para o app ficar leve e rápido na TV (regras em proguard-rules.pro).
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Official releases are signed with the permanent key so in-app updates install over
            // the old version. Local/CI test builds fall back to the debug key.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // HOMOLOGAÇÃO: APK de teste que instala AO LADO do oficial (pacote com ".homolog"), não se atualiza
        // sozinho e já usa o motor esportivo de teste. Nunca vai para os clientes (só sai como artefato do GitHub).
        create("homolog") {
            initWith(getByName("release"))
            applicationIdSuffix = ".homolog"
            versionNameSuffix = "-homolog"
            signingConfig = signingConfigs.getByName("homologTeste")
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "HOMOLOG", "true")
            buildConfigField("String", "ESPORTES_URL", "\"https://painel.zarktvqx.cfd/homolog/checkout/api/sports/v1\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Capturas de tela automáticas (Robolectric desenha as telas Compose sem emulador).
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    packaging {
        resources.excludes += listOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            "/META-INF/DEPENDENCIES",
            "/META-INF/INDEX.LIST",
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.tv.material)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.exoplayer.smoothstreaming)
    implementation(libs.media3.exoplayer.rtsp)
    implementation(libs.media3.datasource.rtmp)
    implementation(libs.media3.ffmpeg.decoder)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource.okhttp)
    // ZarkTV: motor clássico dos canais ao vivo = ExoPlayer 2.13.2 (Apache 2.0), o mesmo do XCIPTV.
    // Código no módulo :exo213 (sem o "exoplayer-ui", cujos recursos têm os mesmos nomes dos do Media3).
    implementation(project(":exo213"))

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)
    implementation(libs.okhttp)
    implementation(libs.okhttp.doh)
    implementation(libs.wireguard.tunnel)
    implementation(libs.smbj)
    implementation(libs.coil.compose)
    // ZarkTV Mobile: transmitir para Chromecast / Google TV (o mesmo botão do YouTube).
    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("androidx.profileinstaller:profileinstaller:1.3.1") // telas compiladas já na instalação (abre mais rápido)
    implementation(libs.zxing.core) // QR code for "add a playlist from your phone"
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.gson) // streaming JSON for Stalker portals (huge guides without filling memory)

    testImplementation(libs.junit)
    testImplementation(libs.kxml2)
    testImplementation(libs.okhttp.mockwebserver)
    // Capturas de tela automáticas no GitHub (sem emulador): Robolectric + teste de UI do Compose.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform(libs.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Testes rápidos (APKs de homologação e Build APK): as capturas de tela rodam no workflow próprio delas.
tasks.withType<Test>().configureEach {
    if (project.hasProperty("semCapturas")) filter.excludeTestsMatching("*Capturas*")
    // Nenhum teste pode ficar preso para sempre.
    timeout.set(Duration.ofMinutes(20))
}
