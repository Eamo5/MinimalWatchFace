import com.android.build.api.artifact.SingleArtifact
import org.gradle.process.internal.ExecException

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// Watch faces built from this project, mapped to their application ID suffix. Each one is built for
// every Wear OS version that has a src/<face>Wear<version>/res/raw/watchface.xml
val watchFaces = mapOf(
    "classic" to null,
    "material" to ".material",
)

fun wffFile(flavorName: String) = file("src/$flavorName/res/raw/watchface.xml")

android {
    namespace = "com.eamo5.minimalwatchface"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eamo5.minimalwatchface"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionName = libs.versions.versionName.get()
    }

    productFlavors {
        flavorDimensions += listOf("face", "sdk")
        watchFaces.forEach { (face, idSuffix) ->
            create(face) {
                dimension = "face"
                applicationIdSuffix = idSuffix
            }
        }
        create("wear4") {
            dimension = "sdk"
            manifestPlaceholders["wffVersion"] = "1"
            minSdk = 33
            versionCode = libs.versions.wear4VersionCode.get().toInt()
        }
        create("wear5") {
            dimension = "sdk"
            manifestPlaceholders["wffVersion"] = "2"
            minSdk = 34
            versionCode = libs.versions.wear5VersionCode.get().toInt()
        }
        create("wear6") {
            dimension = "sdk"
            manifestPlaceholders["wffVersion"] = "4"
            minSdk = 36
            versionCode = libs.versions.wear6VersionCode.get().toInt()
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

abstract class ValidateWffXmlTask @Inject constructor(
    private val execOps: ExecOperations,
) : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    lateinit var validatorDir: File

    @get:Input
    lateinit var gradleBuildTask: String

    @get:OutputFile
    lateinit var jarFile: File

    @get:Internal
    lateinit var versionedWffFiles: Map<File, Int>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val wffFiles: Collection<File>
        get() = versionedWffFiles.keys

    @get:Input
    val wffVersions: List<Int>
        get() = versionedWffFiles.toSortedMap().values.toList()

    @get:Input
    lateinit var gradlewScript: String

    @TaskAction
    fun run() {
        if (!validatorDir.exists() || !validatorDir.isDirectory) {
            throw GradleException("The specified relative directory does not exist: $validatorDir")
        }
        println("Running Gradle build task in $validatorDir...")
        execOps.exec {
            workingDir(validatorDir)
            commandLine(gradlewScript, gradleBuildTask)
        }
        if (!jarFile.exists()) {
            // Attempt dynamic resolution of jar files
            val libsDir = File(validatorDir, "specification/validator/build/libs")
            if (libsDir.exists()) {
                val candidate = libsDir.listFiles()?.firstOrNull { f ->
                    f.isFile && f.name.startsWith("wff-validator") && f.extension == "jar"
                }
                if (candidate != null) {
                    println("Discovered validator jar: ${candidate.name}")
                    jarFile = candidate
                }
            }
        }
        if (!jarFile.exists()) {
            throw GradleException("Validator JAR file not found (looked for ${jarFile.absolutePath})")
        }
        versionedWffFiles.forEach { (wffFile, version) ->
            if (!wffFile.exists()) {
                throw GradleException("Input file not found at ${wffFile.absolutePath}")
            }
            val validatorArgs = listOf(version.toString(), wffFile.absolutePath)
            try {
                println("Running JAR file $jarFile with arguments: $validatorArgs")
                execOps.exec {
                    commandLine("java",
                        "-jar",
                        jarFile.absolutePath,
                        *validatorArgs.toTypedArray()
                    )
                }
            } catch (e: ExecException) {
                throw GradleException(
                    "The JAR execution failed: ${e.message}. "
                            + "Check the JAR's output for more details."
                )
            }
        }
    }
}

// Builds a jar from one of the watchface-tools projects so variant tasks can share it
abstract class BuildToolJarTask @Inject constructor(
    private val execOps: ExecOperations,
    private val fs: FileSystemOperations,
) : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val toolDir: DirectoryProperty

    @get:Input
    abstract val gradlewScript: Property<String>

    @get:Input
    abstract val gradleBuildTask: Property<String>

    @get:OutputFile
    abstract val jarFile: RegularFileProperty

    // Prefix used to discover a versioned jar if the expected one isn't produced
    @get:Input
    @get:Optional
    abstract val jarPrefix: Property<String>

    @TaskAction
    fun run() {
        val dir = toolDir.get().asFile
        if (!dir.isDirectory) {
            throw GradleException("The specified relative directory does not exist: $dir")
        }
        println("Running Gradle build task in $dir...")
        execOps.exec {
            workingDir(dir)
            commandLine(gradlewScript.get(), gradleBuildTask.get())
        }
        val jar = jarFile.get().asFile
        if (!jar.exists() && jarPrefix.isPresent) {
            val discovered = jar.parentFile.listFiles()
                ?.filter { f -> f.isFile && f.name.startsWith(jarPrefix.get()) && f.extension == "jar" }
                ?.maxByOrNull { it.lastModified() }
            if (discovered != null) {
                println("Using discovered jar: ${discovered.name}")
                fs.copy { from(discovered); into(jar.parentFile); rename { jar.name } }
            }
        }
        if (!jar.exists()) {
            throw GradleException("JAR file not found (looked for ${jar.absolutePath})")
        }
    }
}

abstract class ValidateMemoryFootprintTask @Inject constructor(
    private val execOps: ExecOperations,
) : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jarFile: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @get:Input
    val ambientLimitMb = 10

    @get:Input
    val activeLimitMb = 100

    @get:Input
    var additionalArgs: List<String> = emptyList()

    @TaskAction
    fun run() {
        val jar = jarFile.get().asFile
        val apks = apkDirectory.get().asFile
            .listFiles { f -> f.isFile && f.extension == "apk" }
            .orEmpty()
        if (apks.isEmpty()) {
            throw GradleException("No APK files found in ${apkDirectory.get().asFile.absolutePath}")
        }
        apks.forEach { apk ->
            try {
                println("Running JAR file $jar with arguments for APK: ${apk.absolutePath}")
                execOps.exec {
                    commandLine(
                        "java", "-jar", jar.absolutePath,
                        "--watch-face", apk.absolutePath,
                        // No --schema-version: use the WFF version from the APK's manifest
                        "--ambient-limit-mb", ambientLimitMb.toString(),
                        "--active-limit-mb", activeLimitMb.toString(),
                        *additionalArgs.toTypedArray()
                    )
                }
            } catch (e: ExecException) {
                throw GradleException(
                    "The JAR execution failed with an error: ${e.message}. "
                            + "Please check the JAR's output for more details."
                )
            }
        }
    }
}

abstract class OptimizeWffTask @Inject constructor(
    private val execOps: ExecOperations,
    private val archives: ArchiveOperations,
    private val fs: FileSystemOperations,
) : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jarFile: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @get:OutputDirectory
    lateinit var unzipDir: File

    // The optimized WFF is written back into the flavor's source set
    @get:Internal
    lateinit var targetDir: File

    @TaskAction
    fun run() {
        val jar = jarFile.get().asFile
        val apk = apkDirectory.get().asFile
            .listFiles { f -> f.isFile && f.extension == "apk" }
            ?.singleOrNull()
            ?: throw GradleException("Expected a single APK in ${apkDirectory.get().asFile.absolutePath}")
        if (unzipDir.exists()) unzipDir.deleteRecursively()
        unzipDir.mkdirs()
        fs.copy { from(archives.zipTree(apk)); into(unzipDir) }
        try {
            println("Running JAR file $jar with arguments for APK: ${apk.absolutePath}")
            execOps.exec { commandLine("java", "-jar", jar.absolutePath, "--source", unzipDir) }
        } catch (e: ExecException) {
            throw GradleException(
                "The JAR execution failed with an error: ${e.message}. "
                    + "Please check the JAR's output for more details."
            )
        }
        val optimizedWff = unzipDir.resolve("res/raw/watchface.xml")
        if (optimizedWff.exists()) {
            fs.copy { from(optimizedWff); into(targetDir) }
        } else {
            throw GradleException("Optimized WFF not found at $optimizedWff")
        }
    }
}

val gradlew = if (System.getProperty("os.name").lowercase().contains("win"))
    "gradlew.bat" else "./gradlew"

tasks.register<ValidateWffXmlTask>("validateWffXml") {
    validatorDir = file("../watchface-tools/third_party/wff")
    gradleBuildTask = ":specification:validator:build"
    jarFile = file("../watchface-tools/third_party/wff/specification/validator/build/libs/wff-validator.jar")
    // Validate each flavor against the WFF version declared in its manifest
    versionedWffFiles = android.productFlavors.filter { it.dimension == "sdk" }.flatMap { sdk ->
        val version = sdk.manifestPlaceholders.getValue("wffVersion").toString().toInt()
        watchFaces.keys
            .map { face -> wffFile(face + sdk.name.replaceFirstChar { it.uppercase() }) }
            .filter { it.exists() }
            .map { it to version }
    }.toMap()
    gradlewScript = gradlew
}

val buildMemoryFootprintJar = tasks.register<BuildToolJarTask>("buildMemoryFootprintJar") {
    toolDir.set(file("../watchface-tools/play-validations"))
    gradleBuildTask.set(":memory-footprint:build")
    jarFile.set(file("../watchface-tools/play-validations/memory-footprint/build/libs/memory-footprint.jar"))
    jarPrefix.set("memory-footprint")
    gradlewScript.set(gradlew)
}

val buildWffOptimizerJar = tasks.register<BuildToolJarTask>("buildWffOptimizerJar") {
    toolDir.set(file("../watchface-tools/tools"))
    gradleBuildTask.set(":wff-optimizer:jar")
    jarFile.set(file("../watchface-tools/tools/wff-optimizer/build/libs/wff-optimizer.jar"))
    gradlewScript.set(gradlew)
}

// Aggregate tasks that run the per-variant tasks registered below
val validateMemoryFootprint = tasks.register("validateMemoryFootprint") {
    group = "verification"
    description = "Validates the memory footprint of all variants."
}
val optimizeWff = tasks.register("optimizeWff") {
    description = "Optimizes the WFF of all debug variants."
}

androidComponents {
    beforeVariants { variant ->
        variant.enable = wffFile(requireNotNull(variant.flavorName)).exists()
    }
    onVariants { variant ->
        val variantName = variant.name.replaceFirstChar { it.uppercase() }
        val apkDirectory = variant.artifacts.get(SingleArtifact.APK)

        val memoryTask = tasks.register<ValidateMemoryFootprintTask>("validateMemoryFootprint$variantName") {
            group = "verification"
            description = "Validates the memory footprint of the ${variant.name} variant."
            jarFile.set(buildMemoryFootprintJar.flatMap { it.jarFile })
            this.apkDirectory.set(apkDirectory)
            additionalArgs = listOf("--apply-v1-offload-limitations", "--estimate-optimization")
        }
        validateMemoryFootprint.configure { dependsOn(memoryTask) }

        // Release builds cannot be optimized due to obfuscation
        if (variant.buildType == "debug") {
            val flavor = requireNotNull(variant.flavorName)
            val optimizeTask = tasks.register<OptimizeWffTask>("optimizeWff$variantName") {
                description = "Optimizes the WFF of the ${variant.name} variant."
                jarFile.set(buildWffOptimizerJar.flatMap { it.jarFile })
                this.apkDirectory.set(apkDirectory)
                unzipDir = layout.buildDirectory.dir("intermediates/unzipped_apk/${variant.name}").get().asFile
                targetDir = wffFile(flavor).parentFile
            }
            optimizeWff.configure { dependsOn(optimizeTask) }
        }
    }
}
