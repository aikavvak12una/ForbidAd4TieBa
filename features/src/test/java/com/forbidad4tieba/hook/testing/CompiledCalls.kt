package com.forbidad4tieba.hook.testing

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Handle
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.io.File
import java.io.InputStream
import java.util.jar.JarFile

internal fun forEachCompiledClass(
    classpath: List<File>, include: (String) -> Boolean, visit: (ClassReader) -> Unit,
) {
    val inspected = mutableSetOf<String>()
    fun inspect(path: String, open: () -> InputStream) {
        if (!path.endsWith(".class") || !include(path.removeSuffix(".class")) || !inspected.add(path)) return
        val reader = open().use { ClassReader(it) }
        visit(reader)
    }
    for (entry in classpath) {
        if (entry.isDirectory) {
            entry.walkTopDown().filter { it.isFile }.forEach { file ->
                inspect(file.relativeTo(entry).invariantSeparatorsPath) { file.inputStream() }
            }
        } else {
            JarFile(entry).use { jar ->
                jar.entries().asSequence().forEach { item ->
                    inspect(item.name) { jar.getInputStream(item) }
                }
            }
        }
    }
}

private const val CONSTANT_METHOD_HANDLE = 15 // JVMS 4.4.8

internal fun ClassReader.forEachCall(
    onStaticRead: ((caller: String, owner: String, name: String) -> Unit)? = null,
    record: (caller: String, owner: String, name: String, descriptor: String) -> Unit,
) {
    // Method references can live in bootstrap arguments without a direct invoke instruction.
    val buffer = CharArray(maxStringLength)
    for (index in 1 until itemCount) {
        val offset = getItem(index)
        if (offset == 0 || readByte(offset - 1) != CONSTANT_METHOD_HANDLE) continue
        val handle = readConst(index, buffer) as Handle
        record("<method-reference>", handle.owner, handle.name, handle.desc)
    }
    accept(object : ClassVisitor(Opcodes.ASM9) {
        override fun visitMethod(
            access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?,
        ): MethodVisitor {
            val caller = name
            return object : MethodVisitor(Opcodes.ASM9) {
                override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
                    if (opcode == Opcodes.GETSTATIC) onStaticRead?.invoke(caller, owner, name)
                }

                override fun visitMethodInsn(
                    opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean,
                ) = record(caller, owner, name, descriptor)
            }
        }
    }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
}
