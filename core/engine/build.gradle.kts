plugins { alias(libs.plugins.kotlin.jvm) }

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core:metrics"))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
