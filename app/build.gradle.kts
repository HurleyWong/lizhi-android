import java.awt.Color as AwtColor
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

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
        versionCode = 112
        versionName = "0.9.2"
        buildConfigField("String", "REPO", "\"HurleyWong/lizhi-android\"")
    }
    androidResources {
        localeFilters += listOf("zh", "en")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        dex {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/*.version",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/**/LICENSE*",
                "META-INF/**/NOTICE*",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/androidx.*",
                "DebugProbesKt.bin",
                "kotlin/*.kotlin_builtins",
                "kotlin/**/*.kotlin_builtins",
                "kotlin-tooling-metadata.json",
            )
        }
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
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
}

composeCompiler {
    includeSourceInformation = false
    includeTraceMarkers = false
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

// Fetch & SHA-256 verify original PNG artwork on the build machine, then transcode to high-quality
// RGB JPEG (quality 0.85) for compact offline bundling (~90% smaller than raw RGBA PNGs).
val generatedArt = layout.buildDirectory.dir("generated/lizhiAssets")
val coverPngCache = layout.buildDirectory.dir("cache/lizhiCoverPngs")
val coverManifest = layout.projectDirectory.file("src/main/assets/covers.tsv")
val prepareArt by tasks.registering {
    inputs.file(coverManifest)
    outputs.dir(generatedArt)
    doLast {
        val outDir = generatedArt.get().dir("covers").asFile.apply { mkdirs() }
        val cacheDir = coverPngCache.get().asFile.apply { mkdirs() }
        val entries = coverManifest.asFile.readLines().map { it.split('\t') }.distinctBy { it[1] }
        val targetNames = entries.map { it[1] + ".jpg" }.toSet()
        val pool = Executors.newFixedThreadPool(5)
        try {
            val jobs = entries.map { (_, sha, source) ->
                Callable {
                    require(sha.matches(Regex("[a-f0-9]{64}")))
                    require(source.startsWith("https://testingcf.jsdelivr.net/gh/nj-lizhi/song@main/audio/"))
                    require(source.endsWith("/cover.png"))
                    fun valid(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
                        .joinToString("") { "%02x".format(it) } == sha

                    val cachedPng = cacheDir.resolve("$sha.png")
                    val legacyPng = outDir.resolve("$sha.png")
                    val outJpg = outDir.resolve("$sha.jpg")

                    val pngBytes: ByteArray = when {
                        cachedPng.isFile && valid(cachedPng.readBytes()) -> cachedPng.readBytes()
                        legacyPng.isFile && valid(legacyPng.readBytes()) -> legacyPng.readBytes().also {
                            cachedPng.writeBytes(it)
                        }
                        else -> {
                            val mirrors = listOf(
                                source,
                                source.replace("testingcf.", "cdn."),
                                source.replace(
                                    "testingcf.jsdelivr.net/gh/nj-lizhi/song@main/",
                                    "raw.githubusercontent.com/nj-lizhi/song/main/",
                                ),
                            )
                            var fetched: ByteArray? = null
                            for (url in mirrors) {
                                val png = runCatching {
                                    val connection = URI(URI(url).toASCIIString()).toURL().openConnection()
                                    connection.connectTimeout = 12_000
                                    connection.readTimeout = 20_000
                                    connection.getInputStream().use { it.readNBytes(2_000_000) }
                                }.getOrNull() ?: continue
                                if (valid(png)) {
                                    fetched = png
                                    cachedPng.writeBytes(png)
                                    break
                                }
                            }
                            fetched ?: error("Cannot verify album artwork: $source")
                        }
                    }

                    if (outJpg.isFile && outJpg.length() > 0L && outJpg.lastModified() >= cachedPng.lastModified()) {
                        return@Callable
                    }
                    val src = ImageIO.read(ByteArrayInputStream(pngBytes))
                        ?: error("Cannot decode PNG artwork: $sha")
                    val rgb = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_RGB)
                    val g = rgb.createGraphics()
                    try {
                        g.color = AwtColor.BLACK
                        g.fillRect(0, 0, src.width, src.height)
                        g.drawImage(src, 0, 0, null)
                    } finally {
                        g.dispose()
                    }
                    val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
                    val tmp = outDir.resolve("$sha.jpg.tmp")
                    try {
                        val param = writer.defaultWriteParam.apply {
                            compressionMode = ImageWriteParam.MODE_EXPLICIT
                            compressionQuality = 0.85f
                        }
                        ImageIO.createImageOutputStream(tmp).use { ios ->
                            writer.output = ios
                            writer.write(null, IIOImage(rgb, null, null), param)
                        }
                        if (!tmp.renameTo(outJpg)) {
                            tmp.copyTo(outJpg, overwrite = true)
                            tmp.delete()
                        }
                    } finally {
                        writer.dispose()
                    }
                }
            }
            pool.invokeAll(jobs).forEach { it.get() }
        } finally {
            pool.shutdown()
        }
        // Clean up any stale PNGs or orphaned covers after transcoding succeeds
        outDir.listFiles()?.filter { it.name !in targetNames }?.forEach { it.delete() }
    }
}
android.sourceSets.getByName("main").assets.directories.add(generatedArt.get().asFile.absolutePath)
tasks.named("preBuild") { dependsOn(prepareArt) }
