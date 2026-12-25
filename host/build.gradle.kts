plugins {
    alias(libs.plugins.android.library)
}
android {
    namespace = "com.forbidad4tieba.host"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlin { compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
}
dependencies {
    implementation(project(":contracts"))
    implementation(libs.dexkit)
    testImplementation(libs.json)
    testImplementation(libs.junit)
}

tasks.withType<Test>().configureEach {
    // SymbolContractCompletenessTest discovers declarations directly in Kotlin source.
    inputs.files(fileTree("src/main/java") { include("**/*.kt") })
        .withPropertyName("contractSources").withPathSensitivity(PathSensitivity.RELATIVE)
}
