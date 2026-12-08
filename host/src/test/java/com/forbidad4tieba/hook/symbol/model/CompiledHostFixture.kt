package com.forbidad4tieba.hook.symbol.model

import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import javax.tools.ToolProvider

/**
 * Compiles only the supplied host relationships; callers own their source models.
 * Identical source/dependency sets share one compiled output directory for speed while each
 * returned fixture still uses its own isolated [URLClassLoader].
 */
internal class CompiledHostFixture private constructor(
    outputDir: File,
    parent: ClassLoader?,
    private val isolatedPackages: List<String>,
) : URLClassLoader(arrayOf(outputDir.toURI().toURL()), parent) {
    val loader: ClassLoader get() = this

    override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(this) {
        if (isolatedPackages.none(name::startsWith)) return super.loadClass(name, resolve)
        (findLoadedClass(name) ?: findClass(name)).also { if (resolve) resolveClass(it) }
    }

    companion object {
        private data class CacheKey(
            val sources: Map<String, String>,
            val dependencyPaths: List<String>,
        )

        private val compiledOutputs = ConcurrentHashMap<CacheKey, File>()
        private val tempRoots = ConcurrentHashMap.newKeySet<File>()

        init {
            Runtime.getRuntime().addShutdownHook(Thread {
                tempRoots.forEach { it.deleteRecursively() }
            })
        }

        fun compile(
            sources: Map<String, String>,
            parent: ClassLoader?,
            isolatedPackages: List<String> = emptyList(),
            dependencies: List<Class<*>> = emptyList(),
        ): CompiledHostFixture {
            val normalizedSources = sources.mapValues { (_, content) -> content.trimIndent() }
            val dependencyPaths = dependencies.map {
                File(requireNotNull(it.protectionDomain?.codeSource).location.toURI()).absolutePath
            }
            val outputDir = compiledOutputs.computeIfAbsent(CacheKey(normalizedSources, dependencyPaths)) { key ->
                compileToDirectory(key.sources, key.dependencyPaths)
            }
            return CompiledHostFixture(outputDir, parent, isolatedPackages)
        }

        private fun compileToDirectory(
            sources: Map<String, String>,
            dependencyPaths: List<String>,
        ): File {
            val compiler = checkNotNull(ToolProvider.getSystemJavaCompiler())
            val root = Files.createTempDirectory("offline-host-fixture-").toFile()
            try {
                val out = File(root, "out").apply { check(mkdirs()) }
                val files = sources.map { (relativePath, content) ->
                    File(root, "src/$relativePath").apply {
                        require(canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
                        parentFile?.mkdirs()
                        writeText(content, Charsets.UTF_8)
                    }
                }
                val classpath = (listOf(System.getProperty("java.class.path")) + dependencyPaths)
                    .joinToString(File.pathSeparator)
                compiler.getStandardFileManager(null, null, Charsets.UTF_8).use { manager ->
                    check(compiler.getTask(null, manager, null,
                        listOf("-encoding", "UTF-8", "-proc:none", "-cp", classpath, "-d", out.absolutePath), null,
                        manager.getJavaFileObjectsFromFiles(files)).call() == true) { "Host fixture compilation failed" }
                }
                tempRoots.add(root)
                return out
            } catch (failure: Throwable) {
                if (!root.deleteRecursively()) failure.addSuppressed(IllegalStateException("Cannot remove host fixture: $root"))
                throw failure
            }
        }
    }
}
