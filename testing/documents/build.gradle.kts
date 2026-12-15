plugins { alias(libs.plugins.android.application) }

android {
    namespace = "ds.cooltool.fixtures"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig {
        applicationId = "ds.cooltool.fixtures"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
}

// Standalone test provider APK: deliberately not a dependency of the production app.
