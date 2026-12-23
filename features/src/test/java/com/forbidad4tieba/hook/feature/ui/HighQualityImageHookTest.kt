package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.feature.shared.ImageOriginalUrlPolicy
import com.forbidad4tieba.hook.utils.toLowerHex
import com.forbidad4tieba.hook.testing.setTestSettings
import com.forbidad4tieba.hook.testing.withHookRuntime
import com.sun.net.httpserver.HttpServer
import io.github.libxposed.api.XposedInterface
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Proxy
import java.net.InetSocketAddress
import java.net.URLClassLoader
import java.nio.file.Files
import java.security.MessageDigest
import javax.imageio.ImageIO
import javax.tools.ToolProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HighQualityImageHookTest {
    @After
    fun tearDown() {
        ImageOriginalUrlPolicy.clearRuntimeCachesForTest()
        HighQualityImageHook.resetForTest()
    }

    @Test
    fun resolveViewOriginalRewriteReplacesWqUrlWithStrippedUrlAndMd5Name() {
        val rawUrl = "https://tiebapic.baidu.com/forum/w%3D580%3Bq%3D80/sign=abc123/0123456789abcdef0123456789abcdef.jpg"
        val expectedUrl = "https://tiebapic.baidu.com/forum/pic/item/0123456789abcdef0123456789abcdef.jpg"
        val rawMd5 = md5(rawUrl)
        val expectedMd5 = md5(expectedUrl)

        val rewrite = HighQualityImageHook.resolveViewOriginalRewrite(
            requestedMd5 = rawMd5,
            assistOriginalUrl = rawUrl,
            imageUrl = rawUrl,
            tbMd5Method = null,
        )

        assertNotNull(rewrite)
        assertEquals(expectedUrl, rewrite!!.preferredUrl)
        assertEquals(expectedMd5, rewrite.preferredMd5)
    }

    @Test
    fun resolveViewOriginalRewriteStillUpdatesAssistUrlWhenDirectStartPassedStrippedMd5() {
        val rawUrl = "https://tiebapic.baidu.com/forum/w%3D580/sign=abc123/0123456789abcdef0123456789abcdef.jpg"
        val expectedUrl = "https://tiebapic.baidu.com/forum/pic/item/0123456789abcdef0123456789abcdef.jpg"
        val expectedMd5 = md5(expectedUrl)

        val rewrite = HighQualityImageHook.resolveViewOriginalRewrite(
            requestedMd5 = expectedMd5,
            assistOriginalUrl = rawUrl,
            imageUrl = null,
            tbMd5Method = null,
        )

        assertNotNull(rewrite)
        assertEquals(expectedUrl, rewrite!!.preferredUrl)
        assertEquals(expectedMd5, rewrite.preferredMd5)
    }

    @Test
    fun resolveViewOriginalRewriteReturnsNullWhenAlreadyCleanAndMd5Matches() {
        val cleanUrl = "https://tiebapic.baidu.com/forum/pic/item/0123456789abcdef0123456789abcdef.jpg"
        val rewrite = HighQualityImageHook.resolveViewOriginalRewrite(
            requestedMd5 = md5(cleanUrl),
            assistOriginalUrl = cleanUrl,
            imageUrl = null,
            tbMd5Method = null,
        )

        assertNull(rewrite)
    }

    @Test
    fun resolveViewOriginalRewriteDoesNotBreakTbpicauSignedWqUrl() {
        val signedWqUrl =
            "https://tiebapic.baidu.com/forum/w%3D960%3Bq%3D100/sign=abc123/0123456789abcdef0123456789abcdef.jpg?tbpicau=2027-01-03-05_deadbeef"
        val rewrite = HighQualityImageHook.resolveViewOriginalRewrite(
            requestedMd5 = md5(signedWqUrl),
            assistOriginalUrl = signedWqUrl,
            imageUrl = signedWqUrl,
            tbMd5Method = null,
        )

        assertNull(rewrite)
    }

    @Test
    fun resolveViewOriginalRewriteUsesHostMd5MethodWhenAvailable() {
        val rawUrl = "https://tiebapic.baidu.com/forum/pic/item/test.jpg?w=580&q=80"
        val expectedUrl = "https://tiebapic.baidu.com/forum/pic/item/test.jpg"
        val customMd5Method = FakeHostMd5::class.java.getMethod("getNameMd5FromUrl", String::class.java)

        val rewrite = HighQualityImageHook.resolveViewOriginalRewrite(
            requestedMd5 = FakeHostMd5.getNameMd5FromUrl(rawUrl),
            assistOriginalUrl = rawUrl,
            imageUrl = null,
            tbMd5Method = customMd5Method,
        )

        assertNotNull(rewrite)
        assertEquals(expectedUrl, rewrite!!.preferredUrl)
        assertEquals(FakeHostMd5.getNameMd5FromUrl(expectedUrl), rewrite.preferredMd5)
    }

    @Test
    fun matchingSaveKeyNeedsNoViewerLookup() {
        val data = FakeImageUrlData("photo", "original")
        val match = HighQualityImageHook.resolveSaveTarget(
            urlMap = mapOf("photo*256" to data),
            taskUrl = "photo",
            readAssistData = { error("Matched save target must not query the current page") },
            imageUrlField = null,
            originalUrlField = null,
        )
        assertSame(data, match?.imageUrlData)
    }

    @Test
    fun staleSaveUsesTheRequestedImageAfterPagingAndSyncsBaseKey() {
        val stalePbUrl = "https://tiebapic.baidu.com/forum/w%3D960/sign=old111/0123456789abcdef0123456789abcdef.jpg?tbpicau=old"
        val picpageUrl = "https://tiebapic.baidu.com/forum/w%3D1200/sign=new222/0123456789abcdef0123456789abcdef.jpg?tbpicau=new"
        val mapKey = "$picpageUrl*256"
        val data = FakeImageUrlData(
            imageUrl = picpageUrl,
            originalUrl = "https://tiebapic.baidu.com/forum/pic/item/0123456789abcdef0123456789abcdef.jpg?tbpicau=orig",
        )
        val urlMap = linkedMapOf<Any, Any>(
            "https://tiebapic.baidu.com/forum/pic/item/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.jpg*1" to FakeImageUrlData("a", "b"),
            mapKey to data,
        )

        val resolution = HighQualityImageHook.resolveSaveTarget(
            urlMap = urlMap,
            taskUrl = stalePbUrl,
            readAssistData = { urlMap.values.first() },
            imageUrlField = FakeImageUrlData::class.java.getDeclaredField("imageUrl").apply { isAccessible = true },
            originalUrlField = FakeImageUrlData::class.java.getDeclaredField("originalUrl").apply { isAccessible = true },
        )

        assertNotNull(resolution)
        assertSame(data, resolution!!.imageUrlData)
        assertEquals(mapKey, resolution.matchedMapKey)
        assertNull(HighQualityImageHook.resolveSaveTarget(
            urlMap, "https://example.com/unrelated.jpg", { data }, null, null,
        ))

        val synced = HighQualityImageHook.computeSyncedTaskUrl(
            taskUrl = stalePbUrl,
            matchedMapKey = resolution.matchedMapKey,
            mapKeys = urlMap.keys,
        )
        assertEquals(picpageUrl, synced)
        assertTrue(mapKey.contains(synced!!))
    }

    @Test
    fun computeSyncedTaskUrlKeepsFullIndexedKeyWhenBaseUrlIsDuplicatedInMap() {
        val stalePbUrl = "https://tiebapic.baidu.com/forum/w%3D960/sign=old111/0123456789abcdef0123456789abcdef.jpg"
        val picpageUrl = "https://tiebapic.baidu.com/forum/w%3D1200/sign=new222/0123456789abcdef0123456789abcdef.jpg"
        val firstKey = "$picpageUrl*10"
        val secondKey = "$picpageUrl*256"
        val firstData = FakeImageUrlData(picpageUrl, "orig1")
        val secondData = FakeImageUrlData(picpageUrl, "orig2")
        val urlMap = linkedMapOf<Any, Any>(
            firstKey to firstData,
            secondKey to secondData,
        )

        val resolution = HighQualityImageHook.resolveSaveTarget(
            urlMap = urlMap,
            taskUrl = stalePbUrl,
            readAssistData = { secondData },
            imageUrlField = FakeImageUrlData::class.java.getDeclaredField("imageUrl").apply { isAccessible = true },
            originalUrlField = FakeImageUrlData::class.java.getDeclaredField("originalUrl").apply { isAccessible = true },
        )

        assertNotNull(resolution)
        assertSame(secondData, resolution!!.imageUrlData)
        assertEquals(secondKey, resolution.matchedMapKey)

        val synced = HighQualityImageHook.computeSyncedTaskUrl(
            taskUrl = stalePbUrl,
            matchedMapKey = resolution.matchedMapKey,
            mapKeys = urlMap.keys,
        )
        assertEquals(secondKey, synced)
        assertTrue(secondKey.contains(synced!!))
    }

    @Test
    fun resolveSaveTargetFallsBackToCanonicalFileNameWhenAssistDataUnavailable() {
        val stalePbUrl = "https://tiebapic.baidu.com/forum/w%3D960/sign=old111/0123456789abcdef0123456789abcdef.jpg?tbpicau=old"
        val picpageUrl = "https://tiebapic.baidu.com/forum/w%3D1200/sign=new222/0123456789abcdef0123456789abcdef.jpg?tbpicau=new"
        val mapKey = "$picpageUrl*256"
        val data = FakeImageUrlData(
            imageUrl = picpageUrl,
            originalUrl = "https://tiebapic.baidu.com/forum/pic/item/0123456789abcdef0123456789abcdef.jpg?tbpicau=orig",
        )
        val urlMap = linkedMapOf<Any, Any>(mapKey to data)

        val resolution = HighQualityImageHook.resolveSaveTarget(
            urlMap = urlMap,
            taskUrl = stalePbUrl,
            readAssistData = { null },
            imageUrlField = FakeImageUrlData::class.java.getDeclaredField("imageUrl").apply { isAccessible = true },
            originalUrlField = FakeImageUrlData::class.java.getDeclaredField("originalUrl").apply { isAccessible = true },
        )

        assertNotNull(resolution)
        assertSame(data, resolution!!.imageUrlData)
        assertEquals(mapKey, resolution.matchedMapKey)
    }

    @Test
    fun computeSyncedTaskUrlReturnsNullWhenTaskUrlAlreadyMatchesMapKey() {
        val picpageUrl = "https://tiebapic.baidu.com/forum/w%3D1200/sign=new222/0123456789abcdef0123456789abcdef.jpg"
        val mapKey = "$picpageUrl*256"

        val synced = HighQualityImageHook.computeSyncedTaskUrl(
            taskUrl = picpageUrl,
            matchedMapKey = mapKey,
            mapKeys = listOf(mapKey),
        )

        assertNull(synced)
    }

    class Viewer(val data: Any) {
        fun start(name: String) = name
    }

    @Test
    fun saveUsesOnlyValidatedCandidatesAndKeepsTheHostViewUrlAfterEvictionWithoutRetry() = withHookRuntime { api ->
        val validPng = ByteArrayOutputStream().also { out ->
            ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "png", out)
        }.toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/forum/pic/item/0123456789abcdef0123456789abcdef.png") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.createContext("/forum/w=960/sign=raw/0123456789abcdef0123456789abcdef.png") { exchange ->
            exchange.sendResponseHeaders(500, -1)
            exchange.close()
        }
        server.createContext("/forum/pic/item/fedcba9876543210fedcba9876543210.png") { exchange ->
            exchange.sendResponseHeaders(200, validPng.size.toLong())
            exchange.responseBody.use { it.write(validPng) }
        }
        server.start()
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        val cacheDir = Files.createTempDirectory("hq-save-cache-").toFile()
        try {
            saveFixtureClassLoader().use { cl ->
                setTestSettings(
                    SettingsSnapshot.bootstrap().copy(
                        isImageMediaEnabled = true,
                        isPreferHighQualityImageEnabled = true,
                    ),
                )
                val appType = cl.loadClass("fixture.SaveEnv\$CoreApp")
                appType.getField("cacheDirValue").set(null, cacheDir)
                val storageType = cl.loadClass("fixture.SaveEnv\$Storage")
                val md5Type = cl.loadClass("fixture.SaveEnv\$Md5")
                val dataType = cl.loadClass("fixture.SaveEnv\$UrlData")
                val activityType = cl.loadClass("fixture.SaveEnv\$ViewerActivity")
                val hostType = cl.loadClass("fixture.SaveEnv\$Controller")
                val taskType = cl.loadClass("fixture.SaveEnv\$SaveTask")
                val doInBg = taskType.getMethod("doInBackground", Array<String>::class.java)
                val start = Viewer::class.java.getMethod("start", String::class.java)

                val hqTargetsType = cl.loadClass("com.forbidad4tieba.hook.symbol.model.HighQualityImageSymbols")
                val hqTargets = hqTargetsType.getConstructor(
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Field::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Field::class.java,
                    java.lang.reflect.Field::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Field::class.java,
                    java.lang.reflect.Field::class.java,
                    java.lang.reflect.Field::class.java,
                    java.lang.reflect.Field::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Method::class.java,
                    java.lang.reflect.Method::class.java,
                ).newInstance(
                    start,
                    Viewer::class.java.getMethod("getData"),
                    null,
                    null,
                    null,
                    null,
                    dataType.getField("originalUrl"),
                    dataType.getField("imageUrl"),
                    doInBg,
                    taskType.getField("url"),
                    taskType.getField("host"),
                    hostType.getField("activity"),
                    null,
                    null,
                    activityType.getMethod("getUrlMap"),
                    appType.getMethod("getInst"),
                    md5Type.getMethod("getNameMd5FromUrl", String::class.java),
                    storageType.getMethod("getInstance"),
                    storageType.getMethod("getDirectoryName", String::class.java),
                )
                val hqHook = cl.loadClass(HighQualityImageHook::class.java.name)
                hqHook.declaredMethods.single { it.name.startsWith("hook") && it.parameterTypes.singleOrNull() == hqTargetsType }
                    .apply { isAccessible = true }
                    .invoke(hqHook.getField("INSTANCE").get(null), hqTargets)

                fun invoke(method: java.lang.reflect.Method, receiver: Any, arg: Any): Any? =
                    api.callbacks.getValue(method).intercept(Proxy.newProxyInstance(
                        javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java),
                    ) { _, call, args ->
                        when (call.name) {
                            "getThisObject" -> receiver
                            "getArgs" -> listOf(arg)
                            "proceed" -> method.invoke(receiver, *(args?.firstOrNull() as? Array<*> ?: arrayOf(arg)))
                            else -> error("Unexpected chain method: ${call.name}")
                        }
                    } as XposedInterface.Chain)

                val staleUrl = "$baseUrl/forum/w=580/sign=stale/0123456789abcdef0123456789abcdef.png"
                val mapUrl = "$baseUrl/forum/w=1200/sign=map/0123456789abcdef0123456789abcdef.png"
                val rawOrigUrl = "$baseUrl/forum/w=960/sign=raw/0123456789abcdef0123456789abcdef.png"
                val failingData = dataType.getConstructor(String::class.java, String::class.java)
                    .newInstance(mapUrl, rawOrigUrl)
                val activity1 = activityType.getConstructor(Map::class.java)
                    .newInstance(linkedMapOf("$mapUrl*0" to failingData))
                val controller1 = hostType.getConstructor(activityType).newInstance(activity1)
                val task1 = taskType.getConstructor(String::class.java, hostType).newInstance(staleUrl, controller1)

                assertEquals(rawOrigUrl, invoke(doInBg, task1, emptyArray<String>()))
                assertEquals(staleUrl, taskType.getField("url").get(task1))
                assertEquals(rawOrigUrl, dataType.getField("originalUrl").get(failingData))

                val staleOkUrl = "$baseUrl/forum/w=580/sign=stale/fedcba9876543210fedcba9876543210.png"
                val mapOkUrl = "$baseUrl/forum/w=1200/sign=map/fedcba9876543210fedcba9876543210.png"
                val rawOkOrig = "$baseUrl/forum/w=960/sign=raw/fedcba9876543210fedcba9876543210.png"
                val strippedOkOrig = "$baseUrl/forum/pic/item/fedcba9876543210fedcba9876543210.png"
                val okData = dataType.getConstructor(String::class.java, String::class.java)
                    .newInstance(mapOkUrl, rawOkOrig)
                val activity2 = activityType.getConstructor(Map::class.java)
                    .newInstance(linkedMapOf("$mapOkUrl*0" to okData))
                val controller2 = hostType.getConstructor(activityType).newInstance(activity2)
                val task2 = taskType.getConstructor(String::class.java, hostType).newInstance(staleOkUrl, controller2)

                assertEquals(strippedOkOrig, invoke(doInBg, task2, emptyArray<String>()))
                assertEquals(mapOkUrl, taskType.getField("url").get(task2))
                assertTrue(File(cacheDir, "orig/${md5(strippedOkOrig)}").delete())
                val rebound = dataType.getConstructor(String::class.java, String::class.java)
                    .newInstance(mapOkUrl, rawOkOrig)
                assertEquals(md5(rawOkOrig), invoke(start, Viewer(rebound), md5(rawOkOrig)))
                assertEquals(rawOkOrig, dataType.getField("originalUrl").get(rebound))
                assertEquals(rawOkOrig, dataType.getField("originalUrl").get(okData))
                val policy = cl.loadClass("com.forbidad4tieba.hook.feature.shared.ImageOriginalUrlPolicy")
                policy.declaredMethods.single { it.name.startsWith("clearRuntimeCachesForTest") }
                    .apply { isAccessible = true }
                    .invoke(policy.getField("INSTANCE").get(null))
            }
        } finally {
            server.stop(0)
            cacheDir.deleteRecursively()
        }
    }

    private fun saveFixtureClassLoader(): URLClassLoader {
        val production = listOf(
            HighQualityImageHook::class.java.name,
            ImageOriginalUrlPolicy::class.java.name,
            "com.forbidad4tieba.hook.symbol.model.HighQualityImageSymbols",
        )
        return object : URLClassLoader(arrayOf(compiledSaveStubDir.toURI().toURL()), javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                val loaded = when {
                    name.startsWith("android.content.") ||
                        name.startsWith("android.graphics.") ||
                        name.startsWith("fixture.") -> findLoadedClass(name) ?: findClass(name)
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

    private class FakeImageUrlData(
        val imageUrl: String?,
        val originalUrl: String?,
    )

    object FakeHostMd5 {
        @JvmStatic
        fun getNameMd5FromUrl(url: String): String =
            MessageDigest.getInstance("MD5").digest("host:$url".toByteArray(Charsets.UTF_8)).toLowerHex()
    }

    private fun md5(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8)).toLowerHex()

    private companion object {
        val compiledSaveStubDir: File by lazy {
            val root = Files.createTempDirectory("hq-save-fixture-").toFile()
            Runtime.getRuntime().addShutdownHook(Thread { root.deleteRecursively() })
            val src = File(root, "src").apply { check(mkdirs()) }
            val out = File(root, "classes").apply { check(mkdirs()) }
            val sources = mapOf(
                "android/content/Context.java" to """
                    package android.content;
                    import java.io.File;
                    public class Context { public File getCacheDir() { return null; } }
                """,
                "android/graphics/Bitmap.java" to """
                    package android.graphics;
                    public class Bitmap {}
                """,
                "android/graphics/BitmapFactory.java" to """
                    package android.graphics;
                    import java.awt.image.BufferedImage;
                    import java.io.File;
                    import javax.imageio.ImageIO;
                    public class BitmapFactory {
                        public static class Options {
                            public boolean inJustDecodeBounds;
                            public int outWidth;
                            public int outHeight;
                        }
                        public static Bitmap decodeFile(String path, Options opts) {
                            try {
                                BufferedImage img = ImageIO.read(new File(path));
                                if (img != null && opts != null) {
                                    opts.outWidth = img.getWidth();
                                    opts.outHeight = img.getHeight();
                                }
                            } catch (Exception ignored) {}
                            return null;
                        }
                    }
                """,
                "fixture/SaveEnv.java" to """
                    package fixture;
                    import java.io.File;
                    import java.security.MessageDigest;
                    import java.util.Map;
                    public class SaveEnv {
                        public static class CoreApp extends android.content.Context {
                            public static File cacheDirValue;
                            public static CoreApp getInst() { return new CoreApp(); }
                            @Override public File getCacheDir() { return cacheDirValue; }
                        }
                        public static class Storage {
                            public static Storage getInstance() { return new Storage(); }
                            public String getDirectoryName(String md5) { return "/orig/"; }
                        }
                        public static class Md5 {
                            public static String getNameMd5FromUrl(String url) throws Exception {
                                byte[] d = MessageDigest.getInstance("MD5").digest(url.getBytes("UTF-8"));
                                StringBuilder sb = new StringBuilder(32);
                                for (byte b : d) sb.append(String.format("%02x", b));
                                return sb.toString();
                            }
                        }
                        public static class UrlData {
                            public String imageUrl;
                            public String originalUrl;
                            public UrlData(String imageUrl, String originalUrl) {
                                this.imageUrl = imageUrl;
                                this.originalUrl = originalUrl;
                            }
                        }
                        public static class ViewerActivity {
                            private final Map<?, ?> map;
                            public ViewerActivity(Map<?, ?> map) { this.map = map; }
                            public Map<?, ?> getUrlMap() { return map; }
                        }
                        public static class Controller {
                            public final ViewerActivity activity;
                            public Controller(ViewerActivity activity) { this.activity = activity; }
                        }
                        public static class SaveTask {
                            public String url;
                            public final Controller host;
                            public SaveTask(String url, Controller host) {
                                this.url = url;
                                this.host = host;
                            }
                            public String doInBackground(String[] params) {
                                return ((UrlData) host.activity.getUrlMap().values().iterator().next()).originalUrl;
                            }
                        }
                    }
                """,
            )
            val files = sources.map { (path, content) ->
                File(src, path).apply {
                    parentFile?.mkdirs()
                    writeText(content.trimIndent())
                }
            }
            assertEquals(
                0,
                requireNotNull(ToolProvider.getSystemJavaCompiler()).run(
                    null,
                    null,
                    null,
                    "-proc:none",
                    "-d",
                    out.absolutePath,
                    *files.map { it.absolutePath }.toTypedArray(),
                ),
            )
            out
        }
    }
}
