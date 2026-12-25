package com.forbidad4tieba.hook.architecture

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.widget.Toast
import com.forbidad4tieba.hook.testing.forEachCall
import com.forbidad4tieba.hook.testing.forEachCompiledClass
import com.forbidad4tieba.hook.ui.showSettingsDialog
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import android.app.AlertDialog as DialogAlias

class SettingsDialogBoundaryTest {
    @Test fun onlyTheSharedEntryShowsPlatformDialogs() {
        val classpath = checkNotNull(System.getProperty("features.production.classpath"))
            .split(File.pathSeparator).filter(String::isNotBlank).map(::File)
        assertEquals(
            "Use showSettingsDialog instead of calling a platform dialog's show directly",
            listOf("com.forbidad4tieba.hook.ui.SettingsMenuUiKt#showSettingsDialog"),
            platformDialogShows(classpath),
        )
    }

    @Test fun compiledExamplesRejectAliasesBuildersHelpersAndBaseReferences() {
        val fixture = DialogBoundaryExamples::class.java
        val location = checkNotNull(fixture.protectionDomain?.codeSource?.location)
        val calls = platformDialogShows(listOf(File(location.toURI())), fixture.name.replace('.', '/'))
        assertEquals(
            listOf("direct", "builder", "aliased", "qualified", "helper", "base", "inherited", "<method-reference>", "showSettingsDialog").sorted(),
            calls.map { it.substringAfterLast('#') }.sorted(),
        )
        // The same examples include a Toast and the real shared entry; neither is a violation.
    }

    private fun platformDialogShows(classpath: List<File>, prefix: String = ""): List<String> {
        val calls = mutableListOf<String>()
        forEachCompiledClass(classpath, { it.startsWith(prefix) }) { reader ->
            reader.forEachCall { caller, owner, name, descriptor ->
                if (name != "show" || !descriptor.startsWith("()")) return@forEachCall
                val type = Class.forName(owner.replace('/', '.'), false, javaClass.classLoader)
                if (Dialog::class.java.isAssignableFrom(type) || AlertDialog.Builder::class.java.isAssignableFrom(type)) {
                    calls += reader.className.replace('/', '.') + "#" + caller
                }
            }
        }
        return calls
    }
}

// Compiled, never executed: exercise the same bytecode check as production without constructing Android views.
private object DialogBoundaryExamples {
    fun direct(dialog: AlertDialog) = dialog.show()
    fun builder(context: Context): AlertDialog = AlertDialog.Builder(context).show()
    fun aliased(dialog: DialogAlias) = dialog.show()
    fun qualified(context: Context): AlertDialog = android.app.AlertDialog.Builder(context).show()
    fun throughHelper(dialog: AlertDialog) = helper(dialog)
    private fun helper(dialog: AlertDialog) = dialog.show()
    fun base(dialog: Dialog) = dialog.show()
    fun inherited(dialog: DerivedDialog) = dialog.show()
    fun reference(dialog: AlertDialog): Runnable = Runnable(dialog::show)
    fun showSettingsDialog(dialog: Dialog) = dialog.show()
    fun valid(dialog: AlertDialog, density: Float) = dialog.showSettingsDialog(density)
    fun unrelated(toast: Toast) = toast.show()
    class DerivedDialog(context: Context) : AlertDialog(context)
}
