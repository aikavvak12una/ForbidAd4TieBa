package com.forbidad4tieba.hook

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Share immutable production sources within a test worker. Fixtures are always read separately. */
internal object ProductionSources {
    val root = File(checkNotNull(System.getProperty("project.root")))
    private val modules = ConcurrentHashMap<String, Map<File, String>>()
    val features get() = kotlinFiles("features")

    fun kotlinFiles(module: String): Map<File, String> = modules.computeIfAbsent(module) {
        val directory = File(root, "$module/src/main")
        val sources = directory.walkTopDown().onFail { _, error -> throw error }
            .filter { it.isFile && it.extension == "kt" }
            .associateWith { it.readText() }
        check(sources.isNotEmpty()) { "No production Kotlin sources in $directory" }
        sources
    }
}
