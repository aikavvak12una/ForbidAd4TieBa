package com.forbidad4tieba.hook.feature.ui

import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import javax.tools.ToolProvider
import org.junit.Assert.*
import org.junit.Test

/** Executes the production lifecycle against a small Android event driver, without launching a UI. */
class NativeOfflineTrialVisitTest {

    @Test
    fun attachesWithoutLaunchingAndFlushesOnceAfterConfigurationReattachment() = fixture().use { cl ->
        val activityType = cl.loadClass("android.app.Activity")
        val intentType = cl.loadClass("android.content.Intent")
        val appType = cl.loadClass("android.app.Application")
        val bundleType = cl.loadClass("android.os.Bundle")
        val type = cl.loadClass(NativeOfflineTrialVisit::class.java.name)
        val intent = intentType.getDeclaredConstructor().newInstance()
        val app = appType.getDeclaredConstructor().newInstance()
        fun page() = activityType.getConstructor(intentType).newInstance(intent)
        var attached = 0
        var exited = 0
        var abandoned = 0
        val onAttached: (Any) -> Unit = { attached++ }
        val onExit: () -> Unit = { exited++ }
        val onAbandoned: () -> Unit = { abandoned++ }
        val visit = type.constructors.single().newInstance(app, intent, onAttached, onExit, onAbandoned)
        val first = page()
        type.getMethod("attach", activityType).invoke(visit, first)
        assertEquals(1, attached)
        assertEquals(0, activityType.getField("launches").getInt(first))
        assertTrue(type.getMethod("owns", activityType).invoke(visit, first) as Boolean)
        activityType.getField("changing").setBoolean(first, true)
        type.getMethod("onActivityDestroyed", activityType).invoke(visit, first)
        assertEquals(0, exited)
        val second = page()
        type.getMethod("onActivityCreated", activityType, bundleType).invoke(visit, second, null)
        assertEquals(2, attached)
        type.getMethod("onActivityDestroyed", activityType).invoke(visit, second)
        type.getMethod("onActivityDestroyed", activityType).invoke(visit, second)
        assertEquals(1, exited)
        assertEquals(0, abandoned)
        assertEquals(1, appType.getField("unregisters").getInt(app))
        assertFalse(type.getMethod("owns", activityType).invoke(visit, second) as Boolean)
    }

    @Test
    fun abandoningAFinishedPageDoesNotLaunchOrRegister() = fixture().use { cl ->
        val activity = cl.loadClass("android.app.Activity")
        val intent = cl.loadClass("android.content.Intent").getDeclaredConstructor().newInstance()
        val app = cl.loadClass("android.app.Application").getDeclaredConstructor().newInstance()
        val page = activity.getConstructor(intent.javaClass).newInstance(intent)
        activity.getField("finishing").setBoolean(page, true)
        var abandoned = 0
        val attached: (Any) -> Unit = { fail("Finished page attached") }
        val exited: () -> Unit = { fail("Finished page flushed") }
        val failed: () -> Unit = { abandoned++ }
        val type = cl.loadClass(NativeOfflineTrialVisit::class.java.name)
        val visit = type.constructors.single().newInstance(app, intent, attached, exited, failed)
        type.getMethod("attach", activity).invoke(visit, page)
        type.getMethod("cancel").invoke(visit)
        assertEquals(1, abandoned)
        assertEquals(0, activity.getField("launches").getInt(page))
        assertEquals(0, app.javaClass.getField("registers").getInt(app))
    }

    private fun fixture(): URLClassLoader {
        val productionType = NativeOfflineTrialVisit::class.java.name
        return object : URLClassLoader(arrayOf(compiledClassesDir.toURI().toURL()), javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                val loaded = when {
                    name.startsWith("android.") -> findLoadedClass(name) ?: findClass(name)
                    name == productionType || name.startsWith("${productionType}\$") -> findLoadedClass(name) ?: run {
                        val bytes = parent.getResourceAsStream(name.replace('.', '/') + ".class")!!.use { it.readBytes() }
                        defineClass(name, bytes, 0, bytes.size)
                    }
                    else -> return super.loadClass(name, resolve)
                }
                if (resolve) resolveClass(loaded)
                return loaded
            }
        }
    }

    private companion object {
        val compiledClassesDir: File by lazy {
            val root = Files.createTempDirectory("offline-visit-fixture-").toFile()
            Runtime.getRuntime().addShutdownHook(Thread { root.deleteRecursively() })
            val src = File(root, "src").apply { check(mkdirs()) }
            val out = File(root, "classes").apply { check(mkdirs()) }
            val sources = mapOf(
                "android/os/Bundle.java" to "package android.os; public class Bundle {}",
                "android/os/Looper.java" to """
                    package android.os;
                    public class Looper { private static final Looper MAIN = new Looper();
                        public static Looper getMainLooper() { return MAIN; }
                        public static Looper myLooper() { return MAIN; } }
                """,
                "android/os/Handler.java" to """
                    package android.os;
                    public class Handler { public Handler(Looper looper) {}
                        public boolean postDelayed(Runnable task, long delay) { return true; }
                        public void removeCallbacks(Runnable task) {} }
                """,
                "android/content/Intent.java" to """
                    package android.content;
                    public class Intent { private final java.util.Map<String, String> extras = new java.util.HashMap<>();
                        public Intent putExtra(String key, String value) { extras.put(key, value); return this; }
                        public String getStringExtra(String key) { return extras.get(key); }
                        public void removeExtra(String key) { extras.remove(key); } }
                """,
                "android/app/Activity.java" to """
                    package android.app;
                    public class Activity { private final android.content.Intent intent;
                        public boolean changing, finishing, destroyed; public int launches;
                        public Activity(android.content.Intent intent) { this.intent = intent; }
                        public android.content.Intent getIntent() { return intent; }
                        public boolean isChangingConfigurations() { return changing; }
                        public boolean isFinishing() { return finishing; }
                        public boolean isDestroyed() { return destroyed; }
                        public void startActivity(android.content.Intent intent) { launches++; } }
                """,
                "android/app/Application.java" to """
                    package android.app;
                    public class Application { public int registers, unregisters;
                        public interface ActivityLifecycleCallbacks {
                            void onActivityCreated(Activity a, android.os.Bundle b); void onActivityDestroyed(Activity a);
                            void onActivityStarted(Activity a); void onActivityResumed(Activity a);
                            void onActivityPaused(Activity a); void onActivityStopped(Activity a);
                            void onActivitySaveInstanceState(Activity a, android.os.Bundle b); }
                        public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks cb) { registers++; }
                        public void unregisterActivityLifecycleCallbacks(ActivityLifecycleCallbacks cb) { unregisters++; } }
                """,
            )
            val files = sources.map { (name, content) -> src.resolve(name).apply { parentFile?.mkdirs(); writeText(content.trimIndent()) } }
            assertEquals(0, requireNotNull(ToolProvider.getSystemJavaCompiler()).run(null, null, null,
                "-proc:none", "-d", out.absolutePath, *files.map { it.absolutePath }.toTypedArray()))
            out
        }
    }
}
