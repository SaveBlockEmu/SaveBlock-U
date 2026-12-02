import com.android.build.gradle.internal.tasks.factory.dependsOn
import java.io.IOException
import java.security.MessageDigest
import java.util.regex.Pattern
import javax.xml.bind.DatatypeConverter

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlinx.gettext)
    alias(libs.plugins.aboutlibraries.android)
}

fun String.runCommand(workingDir: File = File(".")): String? {
    try {
        val proc = ProcessBuilder(*trim().split("\\s".toRegex()).toTypedArray())
            .directory(workingDir)
            .redirectOutput(ProcessBuilder.Redirect.PIPE)
            .redirectError(ProcessBuilder.Redirect.PIPE)
            .start()
        assert(proc.waitFor(1, TimeUnit.MINUTES))
        return proc.inputStream.bufferedReader().readText()
    } catch (e: IOException) {
        e.printStackTrace()
        return null
    }
}

fun getGitHash(): String? = "git log --format=%h -1".runCommand()?.trim()

val versionMajor: Int? = System.getenv("EMULATOR_VERSION_MAJOR")?.toIntOrNull()
val versionMinor: Int? = System.getenv("EMULATOR_VERSION_MINOR")?.toIntOrNull()

// release builds: FRACTAL_VERSION_NAME=0.1-beta FRACTAL_VERSION_CODE=1 (the code must grow with every published APK)
fun getVersionName(): String {
    System.getenv("FRACTAL_VERSION_NAME")?.takeIf { it.isNotBlank() }?.let { return it }
    if (versionMajor != null && versionMinor != null)
        return "$versionMajor.$versionMinor"
    return getGitHash() ?: "1.0"
}

val cemuDataFilesFolder = "../../../bin"

android {
    namespace = "dev.dfd.fractal"
    compileSdk = 36
    ndkVersion = "29.0.14206865"
    defaultConfig {
        // SaveBlock U has its own package, data folder and name, so it installs next to the official Fractal instead of
        // replacing it. FRACTAL_TEST_BUILD=1: a release build for testers that installs next to both
        val testBuild = System.getenv("FRACTAL_TEST_BUILD") == "1"
        applicationId = if (testBuild) "io.github.saveblockemu.u.test" else "io.github.saveblockemu.u"
        manifestPlaceholders["appLabel"] = if (testBuild) "SaveBlock U Test" else "SaveBlock U"
        minSdk = 30
        targetSdk = 35
        versionName = getVersionName()
        versionCode = System.getenv("FRACTAL_VERSION_CODE")?.toIntOrNull() ?: 1
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // the emulator is arm64-only: no native libraries of dependencies for other ABIs either
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    androidResources {
        // bin/ is also where the PC build runs: its portable/ folder (the PC's saves, shader and driver caches, dumps) and the
        // PC executable are not data files and must not end up in the APK (the app only extracts gameProfiles/ and resources/)
        ignoreAssetsPattern = "!*cemu.mo:!<dir>portable:!Cemu_release:!Cemu_debug"
    }

    sourceSets.getByName("main") {
        assets {
            directories.add(cemuDataFilesFolder)
        }
    }

    packaging {
        jniLibs.useLegacyPackaging = true
    }

    val keystoreFilePath: String? = System.getenv("ANDROID_STORE_FILE")

    signingConfigs {
        if (keystoreFilePath != null) {
            create("release") {
                storeFile = file(keystoreFilePath)
                storePassword = System.getenv("ANDROID_KEY_STORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_STORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (keystoreFilePath != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    externalNativeBuild {
        cmake {
            version = "3.25.0+"
            path = file("../../../CMakeLists.txt")
        }
    }

    defaultConfig {
        @Suppress("UnstableApiUsage")
        externalNativeBuild {
            cmake {
                arguments(
                    "-DANDROID_STL=c++_shared",
                    "-DENABLE_VCPKG=ON",
                    "-DVCPKG_TARGET_ANDROID=ON",
                    "-DBUNDLE_SPEEX=ON",
                )
                // PGO (see the root CMakeLists.txt): FRACTAL_PGO=generate for the instrumented build, FRACTAL_PGO=off to
                // build without a profile; otherwise the profile in src/android/pgo/fractal.profdata is used when present
                val pgo = System.getenv("FRACTAL_PGO")?.trim().orEmpty()
                val pgoProfile = rootProject.file("pgo/fractal.profdata")
                when {
                    pgo == "generate" -> arguments.add("-DFRACTAL_PGO=generate")
                    pgo == "off" -> arguments.add("-DFRACTAL_PGO=")
                    pgo.isNotEmpty() -> arguments.add("-DFRACTAL_PGO=" + file(pgo).absolutePath)
                    pgoProfile.exists() -> arguments.add("-DFRACTAL_PGO=" + pgoProfile.absolutePath)
                    else -> arguments.add("-DFRACTAL_PGO=")
                }
                if (versionMajor != null && versionMinor != null) {
                    arguments.addAll(
                        arrayOf(
                            "-DEMULATOR_VERSION_MAJOR=$versionMajor",
                            "-DEMULATOR_VERSION_MINOR=$versionMinor"
                        )
                    )
                }
                // abiFilters("arm64-v8a", "x86_64")
                abiFilters("arm64-v8a")
            }
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }
}

abstract class ComputeCemuDataFilesHashTask : DefaultTask() {
    private val ignoreFilePatterns = arrayOf(
        Pattern.compile(".*cemu\\.mo"),
        Pattern.compile(".*Cemu_(?:debug|release)"),
        Pattern.compile(".*/portable/.*"),
    )

    @get:InputDirectory
    abstract val cemuDataFolder: DirectoryProperty

    @get:OutputFile
    val hashFile: RegularFileProperty = project.objects.fileProperty().convention(
        project.layout.projectDirectory.dir("src/main/assets").file("hash.txt")
    )

    private fun isFileIgnored(file: File): Boolean {
        return ignoreFilePatterns.any { pattern -> pattern.matcher(file.path).matches() }
    }

    @TaskAction
    fun computeCemuDataFilesHash() {
        val cemuDataFilesDir = cemuDataFolder.get().asFile
        val hashOutFile = hashFile.get().asFile

        val digest = MessageDigest.getInstance("SHA-256")

        if (!cemuDataFilesDir.isDirectory) {
            hashOutFile.writeText("invalid")
            return
        }

        cemuDataFilesDir.walkTopDown()
            .filter { it.isFile && !isFileIgnored(it) }
            .sortedBy { it.path }
            .forEach {
                val relativePath = it.relativeTo(cemuDataFilesDir).path.toByteArray()
                digest.update(relativePath)
                digest.update(it.readBytes())
            }

        hashOutFile.writeText(DatatypeConverter.printHexBinary(digest.digest()))
    }
}

/**
 * 存档按符号记“游戏会回头调用的模拟器函数”（callable export，见 src/Cafe/SaveState/CallableSymbols.h），
 * 这样新编译的版本也能读旧版本的存档。这个任务从打包前、还带着符号表的 libCemuAndroid.so 里，
 * 列出参数带 PPCInterpreter_t 的函数（callable export 都是这样），写成资源 callable_symbols.txt：
 * 每行“<十六进制位置> <符号>”。
 */
abstract class GenerateCallableSymbolsTask : DefaultTask() {
    @get:InputDirectory
    abstract val nativeLibs: DirectoryProperty

    @get:InputFile
    abstract val nm: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val library = nativeLibs.get().asFile.resolve("arm64-v8a/libCemuAndroid.so")
        check(library.isFile) { "$library is missing" }
        val process = ProcessBuilder(nm.get().asFile.path, "--defined-only", "--no-demangle", library.path)
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start()
        val lines = process.inputStream.bufferedReader().readLines()
        check(process.waitFor() == 0) { "llvm-nm failed on $library" }
        // "<地址> <类型> <符号>"：只要代码段里的函数，符号里带 PPCInterpreter_t。
        // 类型 t、T 是普通函数，w、W 是弱符号（类里定义的成员函数、模板实例常是这种）
        val table = lines.map { it.split(' ', limit = 3) }
            .filter { it.size == 3 && it[1] in CODE_SYMBOL_TYPES && it[2].contains("PPCInterpreter_t") }
            .distinctBy { it[0] }
            .joinToString("") { "${it[0].trimStart('0').ifEmpty { "0" }} ${it[2]}\n" }
        check(table.isNotEmpty()) { "no callable symbols in $library; was it stripped?" }
        val out = outputDir.get().asFile
        out.mkdirs()
        out.resolve("callable_symbols.txt").writeText(table)
    }

    private companion object {
        val CODE_SYMBOL_TYPES = setOf("t", "T", "w", "W")
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val hostTag = if (System.getProperty("os.name").startsWith("Mac")) "darwin-x86_64" else "linux-x86_64"
        val task = tasks.register<GenerateCallableSymbolsTask>("generate${name}CallableSymbols") {
            dependsOn("merge${name}NativeLibs")
            nativeLibs.set(layout.buildDirectory.dir("intermediates/merged_native_libs/${variant.name}/merge${name}NativeLibs/out/lib"))
            nm.set(sdkComponents.ndkDirectory.map { it.file("toolchains/llvm/prebuilt/$hostTag/bin/llvm-nm") })
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, GenerateCallableSymbolsTask::outputDir)
    }
}

val computeCemuDataFilesHashTask =
    tasks.register<ComputeCemuDataFilesHashTask>("computeCemuDataFilesHash") {
        cemuDataFolder.set(File(cemuDataFilesFolder))
    }
tasks.preBuild.dependsOn(computeCemuDataFilesHashTask)

gettext {
    potFile.set(File(projectDir, "cemu_kt.pot"))
    keywords.set(listOf("tr", "trNoop"))
}

dependencies {
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.androidx.datastore)
    implementation(libs.kotlinx.gettext)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    testImplementation(libs.junit)
    testImplementation(libs.archunit.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.android.material)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.core.ktx)
}
