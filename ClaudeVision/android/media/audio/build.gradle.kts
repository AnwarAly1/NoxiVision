import javax.inject.Inject

plugins {
    alias(libs.plugins.visionclaude.android.library)
    alias(libs.plugins.visionclaude.hilt)
}

android {
    namespace = "com.noxideus.visionclaude.media.audio"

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

abstract class ExtractWakeModel : DefaultTask() {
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
        check(found == wanted.values.toSet()) { "wake-word files missing: ${wanted.values - found}" }
    }
}

val extractWakeModel = tasks.register<ExtractWakeModel>("extractWakeModel") {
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
val extractWakeTestAudio = tasks.register<ExtractWakeModel>("extractWakeTestAudio") {
    archive.from(wakeModel)
    wanted.set(mapOf("test_wavs/0.wav" to "light-up.wav"))
    folder.set("wakeword-test")
    outputDir.set(layout.buildDirectory.dir("generated/wakeword-test/assets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(extractWakeModel, ExtractWakeModel::outputDir)
        variant.deviceTests.values.forEach { test ->
            test.sources.assets?.addGeneratedSourceDirectory(extractWakeTestAudio, ExtractWakeModel::outputDir)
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

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.truth)
}
