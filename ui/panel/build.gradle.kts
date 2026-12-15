plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android {
    namespace = "ds.cooltool.panel"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:metrics"))
    implementation(project(":ui:fonts"))
    // Label icons reuse the Cockpit glyph set.
    implementation(project(":ui:designsystem"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    testImplementation(libs.junit)
}
