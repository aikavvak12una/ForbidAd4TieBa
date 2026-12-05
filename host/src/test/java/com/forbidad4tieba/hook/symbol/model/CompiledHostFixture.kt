package com.forbidad4tieba.hook.symbol.model

import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import javax.tools.ToolProvider

/** Compiles only the supplied host relationships; callers own their source models. */
internal class CompiledHostFixture private constructor(
    private val root: File,
    parent: ClassLoader?,
    private val isolatedPackages: List<String>,
) : URLClassLoader(arrayOf(File(root, "out").toURI().toURL()), parent) {
    val loader: ClassLoader get() = this

    override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(this) {
        if (isolatedPackages.none(name::startsWith)) return super.loadClass(name, resolve)
        (findLoadedClass(name) ?: findClass(name)).also { if (resolve) resolveClass(it) }
    }

    override fun close() {
        try {
            super.close()
        } finally {
            check(root.deleteRecursively()) { "Cannot remove compiled host fixture: $root" }
        }
    }

    companion object {
        fun compile(
            sources: Map<String, String>,
            parent: ClassLoader?,
            isolatedPackages: List<String> = emptyList(),
            dependencies: List<Class<*>> = emptyList(),
        ): CompiledHostFixture {
            val compiler = checkNotNull(ToolProvider.getSystemJavaCompiler())
            val root = Files.createTempDirectory("offline-host-fixture-").toFile()
            try {
                val out = File(root, "out").apply { check(mkdirs()) }
                val files = sources.map { (relativePath, content) ->
                    File(root, "src/$relativePath").apply {
                        require(canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
                        parentFile?.mkdirs()
                        writeText(content.trimIndent(), Charsets.UTF_8)
                    }
                }
                val classpath = (listOf(System.getProperty("java.class.path")) + dependencies.map {
                    File(requireNotNull(it.protectionDomain?.codeSource).location.toURI()).absolutePath
                }).joinToString(File.pathSeparator)
                compiler.getStandardFileManager(null, null, Charsets.UTF_8).use { manager ->
                    check(compiler.getTask(null, manager, null,
                        listOf("-encoding", "UTF-8", "-cp", classpath, "-d", out.absolutePath), null,
                        manager.getJavaFileObjectsFromFiles(files)).call() == true) { "Host fixture compilation failed" }
                }
                return CompiledHostFixture(root, parent, isolatedPackages)
            } catch (failure: Throwable) {
                if (!root.deleteRecursively()) failure.addSuppressed(IllegalStateException("Cannot remove host fixture: $root"))
                throw failure
            }
        }
    }
}
