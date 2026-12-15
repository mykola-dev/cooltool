plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ds.cooltool.shelllink"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
}

dependencies {
    implementation(project(":core:metrics"))
    implementation(project(":data:preferences"))
    implementation(libs.androidx.core)
    implementation(libs.coroutines.android)
    implementation(libs.timber)
    implementation(libs.libadb)
    implementation(libs.conscrypt.android)
    implementation(libs.bouncycastle.pkix)
    testImplementation(libs.junit)
}
