import java.net.URI
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import org.gradle.testing.jacoco.tasks.JacocoReport
import org.gradle.testing.jacoco.tasks.JacocoCoverageVerification

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    jacoco
}
android {
    namespace = "com.example.aplicacinejercito"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.aplicacinejercito"
        minSdk = 24
        targetSdk = 35
        versionCode = 14
        versionName = "1.13"
        val apiUrl = providers.environmentVariable("DEPORTES_API_URL")
            .orElse("https://escuela-militar-api-vnares94.onrender.com/")
            .get().trimEnd('/') + "/"
        val uri = URI(apiUrl)
        require(uri.scheme in listOf("http", "https") && uri.host != null && uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "DEPORTES_API_URL debe ser una URL http(s) sin credenciales ni parámetros."
        }
        buildConfigField("String", "DEPORTES_API_URL", "\"$apiUrl\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.useJUnitPlatform()
            it.maxHeapSize = "1024m"
            it.jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED", "--add-opens=java.base/java.net=ALL-UNNAMED")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    // La clave y las contraseñas se cargan desde el entorno y nunca se publican.
    signingConfigs {
        create("entrega") {
            storeFile = providers.environmentVariable("ESCUELA_KEYSTORE_PATH").orNull?.let { file(it) }
            storePassword = providers.environmentVariable("ESCUELA_KEYSTORE_PASSWORD").orNull
            keyAlias = providers.environmentVariable("ESCUELA_KEY_ALIAS").orNull
            keyPassword = providers.environmentVariable("ESCUELA_KEY_PASSWORD").orNull
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("entrega")
        }
    }
}
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.window.size)
    implementation(libs.androidx.compose.icons)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    coreLibraryDesugaring(libs.desugar.jdk)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.mockk)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.vintage.engine)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}

// La pauta exige cobertura de la lógica. Se incluyen también el modo local conservado
// y las conversiones HTTP; solo se separan UI, datos de muestra y código generado.
jacoco { toolVersion = "0.8.14" }
tasks.withType<Test>().configureEach {
    extensions.configure<JacocoTaskExtension> {
        isIncludeNoLocationClasses = true // Robolectric usa un cargador de clases propio.
        includes = listOf("com.example.aplicacinejercito.*")
    }
    // Las comprobaciones de conectividad son optativas y cambian la ejecución del test.
    inputs.property("apiPruebas", providers.environmentVariable("DEPORTES_TEST_API_URL").orElse(""))
    inputs.property("climaReal", providers.environmentVariable("PROBAR_CLIMA_REAL").orElse("false"))
}
val clasesLogica = files(
    fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/debug")),
    fileTree(layout.buildDirectory.dir("intermediates/javac/debug/compileDebugJavaWithJavac/classes"))
).asFileTree.matching {
    include("com/example/aplicacinejercito/model/**", "com/example/aplicacinejercito/repository/**",
        "com/example/aplicacinejercito/viewmodel/**", "com/example/aplicacinejercito/data/**")
    exclude("**/*_Impl*", "**/DatosDemostracion*")
}
val ejecucionCobertura = layout.buildDirectory.file("jacoco/testDebugUnitTest.exec")
val coberturaLogica by tasks.registering(JacocoReport::class) {
    group = "verification"
    description = "Informe HTML y XML de cobertura de la lógica de Android."
    dependsOn("testDebugUnitTest")
    executionData(ejecucionCobertura)
    classDirectories.setFrom(clasesLogica)
    sourceDirectories.setFrom(files("src/main/java"))
    reports {
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.dir("reports/cobertura/logica/html"))
        xml.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/cobertura/logica/cobertura.xml"))
    }
}
tasks.register<JacocoCoverageVerification>("verificarCoberturaLogica") {
    group = "verification"
    description = "Comprueba al menos un 80% de líneas cubiertas en la lógica de Android."
    dependsOn(coberturaLogica)
    executionData(ejecucionCobertura)
    classDirectories.setFrom(clasesLogica)
    sourceDirectories.setFrom(files("src/main/java"))
    violationRules {
        rule { limit { counter = "LINE"; value = "COVEREDRATIO"; minimum = "0.80".toBigDecimal() } }
        rule {
            element = "PACKAGE"
            limit { counter = "LINE"; value = "COVEREDRATIO"; minimum = "0.80".toBigDecimal() }
        }
    }
}
// El chequeo habitual del proyecto también exige el umbral de la entrega.
tasks.named("check") { dependsOn("verificarCoberturaLogica") }
