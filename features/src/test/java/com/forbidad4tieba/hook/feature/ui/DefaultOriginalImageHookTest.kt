package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.config.SimpleToggle
import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.testing.FakeHookApi
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.io.File
import java.lang.reflect.Proxy
import java.net.URLClassLoader
import java.nio.file.Files
import javax.tools.ToolProvider
import org.junit.Assert.*
import org.junit.Test

/** Runs the installed assist-data callback and its real delayed work with an Android event driver. */
class DefaultOriginalImageHookTest {

    @Test
    fun leavingTheCurrentPageStopsRetryDownloads() = withDriver { d ->
        d.bind(d.data())
        d.tick()
        d.pager.javaClass.getField("current").setInt(d.pager, 1)
        d.drain()
        assertEquals(1, d.count("triggers"))
        assertEquals(0, d.count("downloads"))
        d.pager.javaClass.getField("current").setInt(d.pager, 0)
        d.bind(checkNotNull(d.image.javaClass.getField("data").get(d.image)))
        d.drain()
        assertEquals(3, d.count("triggers"))
        assertEquals(1, d.count("downloads"))
    }

    @Test
    fun rebindingTheViewDoesNotLetOldRetriesAffectTheNewImage() = withDriver { d ->
        val first = d.data()
        val second = d.data()
        d.bind(first)
        d.tick()
        d.bind(second)
        d.drain()
        assertEquals(1, first.javaClass.getField("triggers").getInt(first))
        assertEquals(2, second.javaClass.getField("triggers").getInt(second))
        assertEquals(1, second.javaClass.getField("downloads").getInt(second))
    }

    @Test
    fun disablingAfterTheFirstRetryStopsTheDirectDownload() = withDriver { d ->
        d.bind(d.data())
        d.tick()
        d.tick()
        d.enabled(false)
        d.drain()
        assertEquals(2, d.count("triggers"))
        assertEquals(0, d.count("downloads"))
    }

    @Test
    fun currentImageRetainsTheBoundedRetryAndDirectDownload() = withDriver { d ->
        d.bind(d.data())
        d.drain()
        assertEquals(2, d.count("triggers"))
        assertEquals(1, d.count("downloads"))
        d.bind(checkNotNull(d.image.javaClass.getField("data").get(d.image)))
        d.drain()
        assertEquals(2, d.count("triggers"))
    }

    @Test
    fun detachingDuringRetryStopsWorkEvenWhenThePagerPositionStillMatches() = withDriver { d ->
        d.bind(d.data())
        d.tick()
        d.image.javaClass.getField("attached").setBoolean(d.image, false)
        d.drain()
        assertEquals(1, d.count("triggers"))
        assertEquals(0, d.count("downloads"))
    }

    private inner class Driver(val cl: ClassLoader, val api: FakeHookApi) {
        val imageType = cl.loadClass("fixture.Image")
        val dataType = cl.loadClass("fixture.Image\$Data")
        val pager = cl.loadClass("fixture.Image\$Pager").getConstructor().newInstance()
        val image = imageType.getConstructor().newInstance().apply {
            imageType.getField("parent").set(this, pager)
        }
        val assist = imageType.getMethod("setAssistUrl", dataType)
        fun enabled(value: Boolean) = settingsField.set(ConfigManager,
            SettingsSnapshot.bootstrap().copy(simpleToggles = if (value) setOf(SimpleToggle.DEFAULT_ORIGINAL_IMAGE) else emptySet()))
        fun data(): Any = dataType.getConstructor().newInstance()
        fun bind(data: Any) {
            requireNotNull(api.callbacks[assist]).intercept(Proxy.newProxyInstance(
                javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getThisObject" -> image
                    "getArgs" -> listOf(data)
                    "proceed" -> assist.invoke(image, data)
                    else -> error("Unexpected callback work: ${method.name}")
                }
            } as XposedInterface.Chain)
        }
        fun tick() = cl.loadClass("android.view.View").getMethod("tick").invoke(null)
        fun drain() { repeat(20) { tick() } }
        fun count(field: String): Int = dataType.getField(field).getInt(imageType.getField("data").get(image))
    }

    private val settingsField = ConfigManager::class.java.getDeclaredField("settingsSnapshot").apply { isAccessible = true }

    private fun withDriver(test: (Driver) -> Unit) {
        val moduleField = XposedCompat::class.java.getDeclaredField("module").apply { isAccessible = true }
        val oldSettings = settingsField.get(ConfigManager)
        val oldModule = moduleField.get(XposedCompat)
        fixture().use { cl ->
            try {
                val api = FakeHookApi(allowLog = true)
                XposedCompat.attachModule(object : XposedModule() {}.apply { attachFramework(api.value) {} })
                val d = Driver(cl, api)
                d.enabled(true)
                val targetsType = cl.loadClass("com.forbidad4tieba.hook.symbol.model.DefaultOriginalImageSymbols")
                val targets = targetsType.constructors.single().newInstance(null, d.imageType, d.dataType, null, d.assist,
                    d.imageType.getMethod("getData"), d.imageType.getMethod("getOriginText"),
                    d.dataType.getField("show"), d.dataType.getField("blocked"), d.dataType.getField("process"),
                    d.dataType.getField("url"), null, null, null,
                    d.imageType.getMethod("trigger"), d.imageType.getMethod("download", String::class.java))
                val hook = cl.loadClass(DefaultOriginalImageHook::class.java.name)
                hook.declaredMethods.single { it.parameterTypes.contentEquals(arrayOf(targetsType)) }
                    .apply { isAccessible = true }.invoke(hook.getField("INSTANCE").get(null), targets)
                test(d)
            } finally {
                settingsField.set(ConfigManager, oldSettings)
                moduleField.set(XposedCompat, oldModule)
                val hooks = RuntimeHooks::class.java.getDeclaredField("hooks").apply { isAccessible = true }
                    .get(null) as OwnedHookSet<*, *>
                assertTrue(hooks.rollback().isEmpty())
            }
        }
    }

    private fun fixture(): URLClassLoader {
        val production = listOf(DefaultOriginalImageHook::class.java.name,
            "com.forbidad4tieba.hook.symbol.model.DefaultOriginalImageSymbols", "com.forbidad4tieba.hook.utils.ReflectionUtils")
        return object : URLClassLoader(arrayOf(compiledClassesDir.toURI().toURL()), javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                val loaded = when {
                    name.startsWith("android.") || name.startsWith("fixture.") || name.startsWith("com.baidu.") -> findLoadedClass(name) ?: findClass(name)
                    production.any { name == it || name.startsWith("$it\$") } -> findLoadedClass(name) ?: run {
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
            val root = Files.createTempDirectory("default-original-image-fixture-").toFile()
            Runtime.getRuntime().addShutdownHook(Thread { root.deleteRecursively() })
            val src = File(root, "src").apply { check(mkdirs()) }
            val out = File(root, "classes").apply { check(mkdirs()) }
            val sources = mapOf(
                "android/content/Context.java" to "package android.content; public class Context {}",
                "android/content/ContextWrapper.java" to "package android.content; public class ContextWrapper extends Context { public Context getBaseContext() { return null; } }",
                "android/app/Activity.java" to "package android.app; public class Activity extends android.content.Context { public boolean isFinishing() { return false; } public boolean isDestroyed() { return false; } }",
                "com/baidu/tieba/image/ImageViewerActivity.java" to "package com.baidu.tieba.image; public class ImageViewerActivity extends android.app.Activity {}",
                "android/view/ViewParent.java" to "package android.view; public interface ViewParent {}",
                "android/view/View.java" to """
                    package android.view;
                    public class View implements ViewParent {
                        public ViewParent parent; public boolean attached = true;
                        private final java.util.Map<Integer,Object> tags = new java.util.HashMap<>();
                        private static long now, sequence;
                        private static final java.util.PriorityQueue<Job> queue = new java.util.PriorityQueue<>();
                        private static class Job implements Comparable<Job> { long at, order; Runnable task;
                            Job(Runnable t, long delay) { at=now+delay; order=sequence++; task=t; }
                            public int compareTo(Job other) { int cmp=Long.compare(at,other.at); return cmp!=0?cmp:Long.compare(order,other.order); } }
                        public static void tick() { Job job=queue.poll(); if(job!=null) { now=job.at; job.task.run(); } }
                        public boolean postDelayed(Runnable task, long delay) { queue.add(new Job(task,delay)); return true; }
                        public ViewParent getParent() { return parent; }
                        public Object getTag() { return "0"; }
                        public Object getTag(int key) { return tags.get(key); }
                        public void setTag(int key,Object data) { tags.put(key,data); }
                        public android.content.Context getContext() { return new com.baidu.tieba.image.ImageViewerActivity(); }
                        public boolean isAttachedToWindow() { return attached; }
                    }
                """,
                "android/view/ViewGroup.java" to "package android.view; public class ViewGroup extends View {}",
                "fixture/Image.java" to """
                    package fixture;
                    public class Image extends android.view.View {
                        public Data data;
                        public static class Data { public boolean show=true, blocked; public int process=-1, triggers, downloads; public String url="https://example.com/original"; }
                        public static class Pager extends android.view.ViewGroup { public int current; public int getCurrentItem() { return current; } }
                        public void setAssistUrl(Data value) { data=value; }
                        public Data getData() { return data; }
                        public String getOriginText() { return "original"; }
                        public void trigger() { data.triggers++; }
                        public void download(String name) { data.downloads++; data.process=0; }
                    }
                """,
            )
            val files = sources.map { (name, text) -> src.resolve(name).apply { parentFile?.mkdirs(); writeText(text.trimIndent()) } }
            assertEquals(0, requireNotNull(ToolProvider.getSystemJavaCompiler()).run(null, null, null,
                "-proc:none", "-d", out.absolutePath, *files.map { it.absolutePath }.toTypedArray()))
            out
        }
    }
}
