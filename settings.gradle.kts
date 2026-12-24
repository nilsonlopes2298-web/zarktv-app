pluginManagement {
    // Otimizador (R8) mais novo que o do Android Gradle Plugin 8.7.3: o de fábrica gerou código errado na tela
    // principal do ZarkTV TV (o app fechava ao abrir). tools/verifica_apk.py confere cada APK.
    buildscript {
        repositories {
            google()
            mavenCentral()
        }
        dependencies {
            classpath("com.android.tools:r8:8.9.35")
        }
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Channelbox"
include(":app")
include(":exo213")
