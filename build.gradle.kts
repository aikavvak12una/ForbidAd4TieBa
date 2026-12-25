// Top-level build file where you can add configuration options common to all sub-projects/modules.
import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.DeviceTestBuilder
import com.android.build.api.variant.HasDeviceTestsBuilder

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

// The same entry point is used locally, on pull requests, and before signing releases.
tasks.register("verify") {
    group = "verification"
    description = "Run architecture and unit tests, release Lint, and build the release APK."
    dependsOn("verifyQuick", ":features:testDebugArchitecture", ":app:testDebugUnitTest",
        ":app:lintRelease", ":app:assembleRelease")
}

// AGP skips the vital report during full Lint but still schedules its analysis for each module.
// Only skip that duplicate work when the same module is in the full Release analysis graph.
gradle.taskGraph.whenReady {
    if (hasTask(":verify") && hasTask(":app:lintRelease")) {
        for (task in allTasks) {
            if (task.name == "lintVitalAnalyzeRelease" && hasTask("${task.project.path}:lintAnalyzeRelease")) {
                task.enabled = false
            }
        }
    }
}

tasks.register("verifyQuick") {
    group = "verification"
    description = "Compile Debug and run behavior/configuration tests; use verify before delivery."
    dependsOn("verifyModuleGraph", ":contracts:test", ":app:compileDebugSources",
        ":host:testDebugUnitTest", ":runtime:testDebugUnitTest", ":features:testDebugBehavior")
}

val allowedProjectDependencies = mapOf(
    ":contracts" to emptySet(),
    ":host" to setOf(":contracts"),
    ":runtime" to setOf(":contracts"),
    ":features" to setOf(":contracts", ":host", ":runtime"),
    ":app" to setOf(":contracts", ":host", ":runtime", ":features"),
)

tasks.register("verifyModuleGraph") {
    group = "verification"
    description = "Reject reverse project dependencies, including unused ones."
    val violations = providers.provider {
        subprojects.flatMap { owner ->
            val allowed = allowedProjectDependencies.getValue(owner.path)
            owner.configurations.flatMap { configuration ->
                configuration.dependencies.withType<ProjectDependency>()
                    .filterNot { it.path == owner.path || it.path in allowed }
                    .map { "Forbidden project dependency: ${owner.path} -> ${it.path} (${configuration.name})" }
            }
        }
    }
    doLast {
        val errors = violations.get()
        check(errors.isEmpty()) { errors.joinToString("\n") }
    }
}

subprojects {
    pluginManager.withPlugin("com.android.base") {
        extensions.configure<AndroidComponentsExtension<*, *, *>>("androidComponents") {
            beforeVariants { variantBuilder ->
                if (variantBuilder is HasDeviceTestsBuilder) {
                    variantBuilder.deviceTests[DeviceTestBuilder.ANDROID_TEST_TYPE]?.enable = false
                }
            }
        }
    }
    tasks.withType<Test>().configureEach {
        // Test workers start in the module directory. Keep cache keys independent of the checkout.
        systemProperty("project.root", rootProject.projectDir.relativeTo(projectDir).path)
    }
}
