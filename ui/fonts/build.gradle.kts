plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ds.cooltool.fonts"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
}

dependencies {
    implementation(platform(libs.compose.bom))
    api("androidx.compose.ui:ui-text")
}
