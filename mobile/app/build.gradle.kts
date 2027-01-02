import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun propiedades(archivo: String) = Properties().apply {
    val f = rootProject.file(archivo)
    if (f.exists()) f.inputStream().use { load(it) }
}

// local.properties: solo URLs y ajustes, NUNCA claves. La API key y los tokens se escriben en la app
// (pantalla "Conexión") y quedan cifrados con el Android Keystore: el APK no lleva secretos.
val props = propiedades("local.properties")
// keystore.properties (fuera de git): storeFile, storePassword, keyAlias, keyPassword para firmar el release
val firma = propiedades("keystore.properties")

android {
    namespace = "cl.gastos.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "cl.gastos.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 37
        versionName = "0.10.0"
        buildConfigField("String", "API_URL", "\"${props.getProperty("API_URL", "http://10.0.2.2:8080/")}\"")
        buildConfigField("String", "N8N_WEBHOOK_URL", "\"${props.getProperty("N8N_WEBHOOK_URL", "")}\"")
        // Opcional: URL del asistente IA (si se deja vacía se usa .../webhook/gastos-chat)
        buildConfigField("String", "N8N_CHAT_URL", "\"${props.getProperty("N8N_CHAT_URL", "")}\"")
        // Paquetes extra a escuchar, separados por coma (además de Banco Falabella y Google Wallet)
        buildConfigField("String", "PAQUETES_BANCO", "\"${props.getProperty("PAQUETES_BANCO", "")}\"")
        // "ID de cliente" web de Google Cloud para "Continuar con Google" (público). Vacío = solo se puede pegar claves
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${props.getProperty("GOOGLE_CLIENT_ID", "").trim()}\"")
        // true solo en la versión "demo" (datos inventados, sin internet ni claves)
        buildConfigField("Boolean", "DEMO", "false")
    }

    signingConfigs {
        if (firma.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(firma.getProperty("storeFile"))
                storePassword = firma.getProperty("storePassword")
                keyAlias = firma.getProperty("keyAlias")
                keyPassword = firma.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8: reduce el APK y elimina código y recursos sin usar (las reglas para Gson están en proguard-rules.pro)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sin keystore.properties se firma con la llave de siempre (debug.keystore del PC del dueño): es la que tienen
            // las apps instaladas y Android rechaza una actualización con otra. Cambiarla exige un plan de migración.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // Versión DEMO para capturas y videos promocionales: datos inventados (data/DatosDemo.kt), sin internet,
        // sin claves ni huella. Se instala APARTE de la app real (cl.gastos.app.demo):
        //   ./gradlew assembleDemo  →  app/build/outputs/apk/demo/app-demo.apk
        create("demo") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
            buildConfigField("Boolean", "DEMO", "true")
            matchingFallbacks += listOf("debug")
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
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.05.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-core")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")

    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("com.google.code.gson:gson:2.15.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    // Lee el texto de los comprobantes compartidos, en el teléfono (el modelo lo descarga Google Play Services)
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")

    // Desbloqueo con huella, rostro o patrón/PIN del teléfono
    implementation("androidx.biometric:biometric:1.1.0")

    // "Continuar con Google": el selector de cuentas del teléfono
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")

    testImplementation("junit:junit:4.13.2")
}
