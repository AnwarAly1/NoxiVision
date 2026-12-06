import javax.inject.Inject

plugins {
    alias(libs.plugins.noxivision.android.library)
    alias(libs.plugins.noxivision.hilt)
}

android {
    namespace = "com.noxideus.noxivision.media.audio"

    defaultConfig {
        // On-device tests run the wake-word model with the phone's own native libraries.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

/**
 * The "Hey Claude" keyword model (ARCHITECTURE.md §6.6): sherpa-onnx's English keyword spotter,
 * Apache-2.0. Only the files the app loads go into its assets, under `wakeword/`; one of the
 * archive's sample recordings goes into the on-device tests' assets only.
 */
val wakeModel: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

/**
 * The phone's own voice for English (ARCHITECTURE.md §6.4): Kokoro v1.0, Apache-2.0, full precision
 * (int8 was twice as slow on the S26). Only what English needs goes into the assets, under `kokoro/`:
 * the model, every speaker's style vectors, the tokens, the British lexicon and the licence.
 */
val kokoroModel: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

abstract class ExtractModelFiles : DefaultTask() {
    @get:InputFiles
    abstract val archive: ConfigurableFileCollection

    /** Paths in the archive (under its top folder) to the names they get under [folder]. */
    @get:Input
    abstract val wanted: MapProperty<String, String>

    @get:Input
    abstract val folder: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @get:Inject
    abstract val archives: ArchiveOperations

    @TaskAction
    fun extract() {
        val wanted = wanted.get()
        val folder = folder.get()
        fun FileTreeElement.inArchive() = relativePath.segments.drop(1).joinToString("/")
        fileSystem.sync {
            from(archives.tarTree(archives.bzip2(archive.singleFile))) {
                include { it.isDirectory || it.inArchive() in wanted }
                eachFile { path = "$folder/" + wanted.getValue(inArchive()) }
                includeEmptyDirs = false
            }
            into(outputDir)
        }
        val found = outputDir.get().dir(folder).asFile.list()?.toSet().orEmpty()
        check(found == wanted.values.toSet()) { "model files missing: ${wanted.values - found}" }
    }
}

val extractWakeModel = tasks.register<ExtractModelFiles>("extractWakeModel") {
    archive.from(wakeModel)
    wanted.set(
        mapOf(
            "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx" to "encoder.int8.onnx",
            "decoder-epoch-12-avg-2-chunk-16-left-64.onnx" to "decoder.onnx",
            "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx" to "joiner.int8.onnx",
            "tokens.txt" to "tokens.txt",
        ),
    )
    folder.set("wakeword")
    outputDir.set(layout.buildDirectory.dir("generated/wakeword/assets"))
}

/** "After early nightfall the yellow lamps would light up here and there …" (16 kHz mono). */
val extractWakeTestAudio = tasks.register<ExtractModelFiles>("extractWakeTestAudio") {
    archive.from(wakeModel)
    wanted.set(mapOf("test_wavs/0.wav" to "light-up.wav"))
    folder.set("wakeword-test")
    outputDir.set(layout.buildDirectory.dir("generated/wakeword-test/assets"))
}

val extractKokoro = tasks.register<ExtractModelFiles>("extractKokoro") {
    archive.from(kokoroModel)
    wanted.set(
        mapOf(
            "model.onnx" to "model.onnx",
            "voices.bin" to "voices.bin",
            "tokens.txt" to "tokens.txt",
            "lexicon-gb-en.txt" to "lexicon-gb-en.txt",
            "LICENSE" to "LICENSE",
        ),
    )
    folder.set("kokoro")
    outputDir.set(layout.buildDirectory.dir("generated/kokoro/assets"))
}

// The unit tests read Kokoro's own lexicon too.
val kokoroAssets = extractKokoro.flatMap { it.outputDir }
tasks.withType<Test>().configureEach {
    inputs.dir(kokoroAssets)
    systemProperty("kokoro.assets", kokoroAssets.get().asFile.absolutePath)
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(extractWakeModel, ExtractModelFiles::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(extractKokoro, ExtractModelFiles::outputDir)
        variant.deviceTests.values.forEach { test ->
            test.sources.assets?.addGeneratedSourceDirectory(extractWakeTestAudio, ExtractModelFiles::outputDir)
        }
    }
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:network"))
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.core)
    // From GitHub releases (settings.gradle.kts), checked against gradle/verification-metadata.xml.
    // Release files without module metadata: the artifact says what file to fetch.
    implementation(libs.sherpa.onnx) {
        artifact {
            type = "aar"
            extension = "aar"
        }
    }
    wakeModel(libs.sherpa.onnx.kws.model) {
        artifact {
            type = "tar.bz2"
            extension = "tar.bz2"
        }
    }
    kokoroModel(libs.sherpa.onnx.kokoro.model) {
        artifact {
            type = "tar.bz2"
            extension = "tar.bz2"
        }
    }

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.truth)
}
