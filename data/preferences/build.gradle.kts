plugins { alias(libs.plugins.android.library) }

android {
    namespace = "ds.cooltool.preferences"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
}

dependencies {
    implementation(project(":core:metrics"))
    implementation(libs.datastore.preferences)
    implementation(libs.timber)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
