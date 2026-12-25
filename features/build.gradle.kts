plugins {
    alias(libs.plugins.android.library)
}
android {
    namespace = "com.forbidad4tieba.features"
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
    implementation(project(":host"))
    implementation(project(":runtime"))
    implementation(libs.re2j)
    compileOnly(libs.xposed.api)
    compileOnly(libs.androidx.annotation)
    testImplementation(libs.asm)
    testImplementation(libs.xposed.api)
    testImplementation(libs.json)
    testImplementation(libs.junit)
    testImplementation(libs.konsist)
}

val architectureTests = "com/forbidad4tieba/hook/architecture/**"

fun registerDebugSuite(name: String, description: String, select: Test.() -> Unit) = tasks.register<Test>(name) {
    group = "verification"
    this.description = description
    val debugTests = tasks.named<Test>("testDebugUnitTest").get()
    testClassesDirs = debugTests.testClassesDirs
    classpath = debugTests.classpath
    dependsOn(testClassesDirs)
    select()
}

registerDebugSuite("testDebugBehavior", "Run Debug behavior and configuration tests.") {
    exclude(architectureTests)
}
registerDebugSuite("testDebugArchitecture", "Check production architecture and compiled boundaries.") {
    include(architectureTests)
}

tasks.withType<Test>().configureEach {
    // Source checks can fail even when the compiled classes are identical (e.g. an unused import).
    val modules = if (name == "testDebugBehavior") listOf(project) else rootProject.subprojects
    inputs.files(rootProject.fileTree(rootProject.projectDir) {
        modules.forEach { include("${it.name}/src/main/**/*.kt") }
    }).withPropertyName("productionSources").withPathSensitivity(PathSensitivity.RELATIVE)

    if (name != "testDebugArchitecture") {
        inputs.file(rootProject.file("manifest.json"))
            .withPropertyName("repositoryManifest").withPathSensitivity(PathSensitivity.NONE)
    }
    if (name == "testDebugBehavior") return@configureEach
    val outputPath = layout.buildDirectory.get().asFile.toPath()
    doFirst {
        systemProperty("features.production.classpath", classpath.filter {
            it.toPath().startsWith(outputPath) && it !in testClassesDirs.files
        }.asPath)
    }
}
