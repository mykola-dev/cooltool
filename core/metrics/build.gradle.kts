plugins { alias(libs.plugins.kotlin.jvm) }

kotlin { jvmToolchain(17) }

dependencies {
    api(project(":core:access"))
    implementation(libs.re2j)
    api(libs.coroutines.core)
    api(libs.serialization.json)
    testImplementation(libs.junit)
}
