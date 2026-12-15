import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
}

val releaseCredentials = Properties().apply {
    rootProject.file("signing/release.properties").takeIf { it.isFile }?.inputStream()?.use(::load)
}
fun signingValue(name: String, environment: String): String? =
    providers.environmentVariable(environment).orNull ?: releaseCredentials.getProperty(name)
val releaseStore = signingValue("storeFile", "COOLTOOL_KEYSTORE_FILE")
val releaseStorePassword = signingValue("storePassword", "COOLTOOL_STORE_PASSWORD")
val releaseAlias = signingValue("keyAlias", "COOLTOOL_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "COOLTOOL_KEY_PASSWORD")
val signingValues = listOf(releaseStore, releaseStorePassword, releaseAlias, releaseKeyPassword)
require(signingValues.all { it == null } || signingValues.all { !it.isNullOrEmpty() }) {
    "Release signing requires all four keystore settings. See docs/release-builds.md."
}
val releaseAbi = providers.gradleProperty("releaseAbi").orNull
require(releaseAbi == null || releaseAbi in listOf("armeabi-v7a", "arm64-v8a")) {
    "releaseAbi must be armeabi-v7a or arm64-v8a."
}

/** The one version to edit; a release tag must be `v` + this. The code follows it: 1.2.3 -> 10203. */
val appVersion = "0.1.1"
val appVersionCode = appVersion.split('.').map(String::toInt).let { (major, minor, patch) ->
    require(minor < 100 && patch < 100) { "Minor and patch versions must stay below 100." }
    major * 10_000 + minor * 100 + patch
}
providers.gradleProperty("releaseTag").orNull?.let { tag ->
    require(tag == "v$appVersion") { "Tag $tag does not match versionName $appVersion." }
}

android {
    namespace = "ds.cooltool"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig {
        applicationId = "ds.cooltool"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        // Self-update (docs/self-update.md) is a release-only feature; see the build types.
        buildConfigField("boolean", "SELF_UPDATE", "false")
        buildConfigField("String", "RELEASE_ABI", "\"\"")
        testInstrumentationRunner = "ds.cooltool.CpuAccessProbe"
    }
    signingConfigs {
        if (releaseStore != null) create("legacyRelease") {
            storeFile = rootProject.file(releaseStore)
            storePassword = releaseStorePassword
            keyAlias = releaseAlias
            keyPassword = releaseKeyPassword
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk.abiFilters += releaseAbi?.let(::listOf) ?: listOf("armeabi-v7a", "arm64-v8a")
            if (releaseStore != null) signingConfig = signingConfigs.getByName("legacyRelease")
            buildConfigField("boolean", "SELF_UPDATE", "true")
            // Empty for a both-ABI build: the updater then picks the device's preferred ARM ABI.
            buildConfigField("String", "RELEASE_ABI", "\"${releaseAbi.orEmpty()}\"")
        }
        // Release code under R8 in a separate debug-signed package, for performance measurements.
        // Every ABI, so emulators can run it. Its seeding activity lives in src/benchmark only.
        create("benchmark") {
            applicationIdSuffix = ".bench"
            versionNameSuffix = "-bench"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        localeFilters += listOf("en", "uk")
        generateLocaleConfig = true
    }
    lint {
        checkDependencies = true
        error += listOf("LogNotTimber", "MissingTranslation", "ExtraTranslation")
    }
}

abstract class CopyChangelogAssetTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val sourceFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = outputDir.get().file("CHANGELOG.md").asFile
        target.parentFile.mkdirs()
        sourceFile.get().asFile.copyTo(target, overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val taskName = "copy${variant.name.replaceFirstChar { it.uppercase() }}ChangelogAsset"
        val taskProvider = tasks.register<CopyChangelogAssetTask>(taskName) {
            sourceFile.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(taskProvider, CopyChangelogAssetTask::outputDir)
    }
}

dependencies {
    implementation(project(":core:metrics"))
    implementation(project(":core:engine"))
    implementation(project(":sensors:android"))
    implementation(project(":ui:panel"))
    implementation(project(":ui:designsystem"))
    implementation(project(":feature:overlay"))
    implementation(project(":feature:shelllink"))
    implementation(project(":feature:access"))
    implementation(project(":data:preferences"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.androidx.splashscreen)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.coroutines.android)
    implementation(libs.timber)
    testImplementation(libs.junit)
}
