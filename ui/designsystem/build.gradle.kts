plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android {
    namespace = "ds.cooltool.cockpit"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    buildFeatures { compose = true }
}

dependencies {
    api(project(":ui:fonts"))
    api(platform(libs.compose.bom))
    api(libs.compose.material3)
    testImplementation(libs.junit)
}
