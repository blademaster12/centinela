plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "es.centinela.movil"
    compileSdk = 36

    defaultConfig {
        applicationId = "es.centinela.movil"
        minSdk = 28
        targetSdk = 36
        // En GitHub sube solo con cada compilación, para poder actualizar encima.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "0.1.$versionCode"
    }

    val almacen = System.getenv("CENTINELA_ALMACEN")
    signingConfigs {
        if (almacen != null) {
            create("propia") {
                storeFile = file(almacen)
                storePassword = System.getenv("CENTINELA_CLAVE")
                keyAlias = "centinela"
                keyPassword = System.getenv("CENTINELA_CLAVE")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("propia")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { abortOnError = false }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
