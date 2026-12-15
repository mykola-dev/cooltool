plugins { alias(libs.plugins.android.library) }

android {
    namespace = "ds.cooltool.sensors"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
}

dependencies {
    implementation(project(":core:metrics"))
    implementation(project(":data:preferences"))
    implementation(project(":feature:access"))
    implementation(libs.androidx.core)
    implementation(libs.timber)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
