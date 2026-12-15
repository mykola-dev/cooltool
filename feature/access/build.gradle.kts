plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android {
    namespace = "ds.cooltool.access.runtime"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    buildFeatures { compose = true }
    // Lets JVM tests build a stand-in Context; production code is unaffected.
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    api(project(":core:access"))
    implementation(project(":core:metrics"))
    implementation(project(":feature:shelllink"))
    implementation(project(":ui:designsystem"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.timber)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
