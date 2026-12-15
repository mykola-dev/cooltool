plugins {
    base
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose) apply false
}

val composeStability = layout.projectDirectory.file("compose-stability.conf")
subprojects {
    pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") {
        extensions.configure<org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension> {
            stabilityConfigurationFiles.add(composeStability)
        }
    }
}

if (providers.gradleProperty("composeReports").orNull == "true") {
    subprojects {
        pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") {
            val output = layout.buildDirectory.dir("reports/compose")
            extensions.configure<org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension> {
                reportsDestination.set(output)
                metricsDestination.set(output)
            }
        }
    }
}

val kotlinSources = files(subprojects.map { it.fileTree("src") { include("**/*.kt") } })
val checkLogging by tasks.registering {
    group = "verification"
    description = "Rejects direct Android Log references in project Kotlin sources."
    inputs.files(kotlinSources).withPathSensitivity(PathSensitivity.RELATIVE)
    doLast {
        // Also catches aliased imports, fully qualified calls and wildcard imports.
        val platformLog = Regex("""\bandroid\s*\.\s*util\s*\.\s*(?:Log\b|\*)""")
        val violations = kotlinSources.files.sortedBy { it.path }.flatMap { source ->
            source.readLines().mapIndexedNotNull { index, line ->
                if (platformLog.containsMatchIn(line)) "${source.path}:${index + 1}" else null
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException("Use Timber instead of Android Log:\n${violations.joinToString("\n")}")
        }
    }
}

tasks.check {
    dependsOn(":data:preferences:testDebugUnitTest", ":app:assembleDebugAndroidTest")
    dependsOn(checkLogging, ":core:access:test", ":core:metrics:test", ":core:engine:test", ":ui:panel:testDebugUnitTest", ":ui:designsystem:testDebugUnitTest",
        ":feature:overlay:testDebugUnitTest", ":feature:shelllink:testDebugUnitTest",
        ":feature:access:testDebugUnitTest", ":sensors:android:testDebugUnitTest", ":app:testDebugUnitTest", ":app:assembleDebug", ":app:lintDebug")
}

tasks.wrapper {
    gradleVersion = "9.4.1"
    distributionSha256Sum = "2ab2958f2a1e51120c326cad6f385153bb11ee93b3c216c5fccebfdfbb7ec6cb"
}
