import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.hurleywong.lizhi"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.hurleywong.lizhi"
        minSdk = 28
        targetSdk = 37
        versionCode = 109
        versionName = "0.8.0"
        buildConfigField("String", "REPO", "\"HurleyWong/lizhi-android\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    val signingFile = System.getenv("LIZHI_KEYSTORE")
    if (!signingFile.isNullOrBlank()) {
        signingConfigs.create("official") {
            storeFile = file(signingFile)
            storePassword = System.getenv("LIZHI_KEY_PASSWORD")
            keyAlias = "lizhi"
            keyPassword = storePassword
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            if (signingFile != null) signingConfig = signingConfigs.getByName("official")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.window:window:1.5.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    val haze = "2.3.0"
    implementation("dev.chrisbanes.haze:haze:$haze")
    implementation("dev.chrisbanes.haze:haze-blur:$haze")
    implementation("dev.chrisbanes.haze:haze-glass:$haze")
    val media3 = "1.11.2"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-datasource:$media3")
    implementation("androidx.media3:media3-database:$media3")
    testImplementation("junit:junit:4.13.2")
}

// Fetch only the PNG artwork on the build machine. No network access at playback time.
val generatedArt = layout.buildDirectory.dir("generated/lizhiAssets")
val coverManifest = layout.projectDirectory.file("src/main/assets/covers.tsv")
val prepareArt by tasks.registering {
    inputs.file(coverManifest)
    outputs.dir(generatedArt)
    doLast {
        val dir = generatedArt.get().dir("covers").asFile.apply { mkdirs() }
        val entries = coverManifest.asFile.readLines().map { it.split('\t') }.distinctBy { it[1] }
        val names = entries.map { it[1] + ".png" }.toSet()
        dir.listFiles()?.filter { it.name !in names }?.forEach { it.delete() }
        val pool = Executors.newFixedThreadPool(5)
        try {
            val jobs = entries.map { (_, sha, source) ->
                Callable {
                    require(sha.matches(Regex("[a-f0-9]{64}")))
                    require(source.startsWith("https://testingcf.jsdelivr.net/gh/nj-lizhi/song@main/audio/"))
                    require(source.endsWith("/cover.png"))
                    val out = dir.resolve("$sha.png")
                    fun valid(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
                        .joinToString("") { "%02x".format(it) } == sha
                    if (out.isFile && valid(out.readBytes())) return@Callable
                    val mirrors = listOf(source, source.replace("testingcf.", "cdn."),
                        source.replace("testingcf.jsdelivr.net/gh/nj-lizhi/song@main/", "raw.githubusercontent.com/nj-lizhi/song/main/"))
                    for (url in mirrors) {
                        val png = runCatching {
                            val connection = URI(URI(url).toASCIIString()).toURL().openConnection()
                            connection.connectTimeout = 12_000
                            connection.readTimeout = 20_000
                            connection.getInputStream().use { it.readNBytes(2_000_000) }
                        }.getOrNull() ?: continue
                        if (valid(png)) {
                            out.writeBytes(png)
                            return@Callable
                        }
                    }
                    error("Cannot verify album artwork: $source")
                }
            }
            pool.invokeAll(jobs).forEach { it.get() }
        } finally {
            pool.shutdown()
        }
    }
}
android.sourceSets.getByName("main").assets.directories.add(generatedArt.get().asFile.absolutePath)
tasks.named("preBuild") { dependsOn(prepareArt) }
