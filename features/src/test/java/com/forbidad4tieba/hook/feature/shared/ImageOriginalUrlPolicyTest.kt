package com.forbidad4tieba.hook.feature.shared

import com.sun.net.httpserver.HttpServer
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.URLClassLoader
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.tools.ToolProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageOriginalUrlPolicyTest {
    @After
    fun tearDown() {
        ImageOriginalUrlPolicy.clearRuntimeCachesForTest()
    }

    @Test
    fun stripsEncodedWqSignSegmentForUnsignedUrls() {
        val wqUrl =
            "https://tiebapic.baidu.com/forum/w%3D960%3Bq%3D100/sign=0123456789abcdef0123456789abcdef/abcdef123456.jpg"
        assertTrue(ImageOriginalUrlPolicy.hasWqTransform(wqUrl))
        assertFalse(ImageOriginalUrlPolicy.hasSignedAuthQuery(wqUrl))
        assertEquals(
            "https://tiebapic.baidu.com/forum/pic/item/abcdef123456.jpg",
            ImageOriginalUrlPolicy.stripWqTransform(wqUrl),
        )
    }

    @Test
    fun preservesTbpicauSignedUrlsWithoutPathRewrite() {
        val signedWqUrl =
            "https://tiebapic.baidu.com/forum/w%3D960%3Bq%3D100/sign=0123456789abcdef0123456789abcdef/abcdef123456.jpg?tbpicau=2026-05-01-05_deadbeef"
        assertTrue(ImageOriginalUrlPolicy.hasWqTransform(signedWqUrl))
        assertTrue(ImageOriginalUrlPolicy.hasSignedAuthQuery(signedWqUrl))
        assertEquals(signedWqUrl, ImageOriginalUrlPolicy.stripWqTransform(signedWqUrl))
        assertEquals(
            signedWqUrl,
            ImageOriginalUrlPolicy.selectPreferredOriginalUrl(originalUrl = signedWqUrl, imageUrl = null),
        )
        assertNull(
            ImageOriginalUrlPolicy.selectPreferredOriginalUrl(originalUrl = null, imageUrl = signedWqUrl),
        )
        assertEquals(
            listOf(signedWqUrl),
            ImageOriginalUrlPolicy.buildHighQualityCandidates(signedWqUrl, signedWqUrl),
        )
        assertEquals(
            emptyList<String>(),
            ImageOriginalUrlPolicy.buildHighQualityCandidates(originalUrl = null, imageUrl = signedWqUrl),
        )
    }

    @Test
    fun stripsWhfpfAndQueryWqParamsTogetherForUnsignedUrls() {
        val url =
            "https://tiebapic.baidu.com/forum/whfpf%3D720%2C4096%2C0%3Bq%3D60/sign=abcdef/test.webp?w=720&foo=1&q=60&wq=1#frag"
        assertTrue(ImageOriginalUrlPolicy.hasWqTransform(url))
        assertEquals(
            "https://tiebapic.baidu.com/forum/pic/item/test.webp?foo=1#frag",
            ImageOriginalUrlPolicy.stripWqTransform(url),
        )
    }

    @Test
    fun leavesCleanOriginalUrlAndNonHttpUrlsUnchanged() {
        val cleanUrl = "https://tiebapic.baidu.com/forum/pic/item/abcdef123456.jpg?tbpicau=2026-05-01"
        assertFalse(ImageOriginalUrlPolicy.hasWqTransform(cleanUrl))
        assertEquals(cleanUrl, ImageOriginalUrlPolicy.stripWqTransform(cleanUrl))

        val fileUrl = "file:///sdcard/Pictures/w=960.jpg"
        assertFalse(ImageOriginalUrlPolicy.hasWqTransform(fileUrl))
        assertEquals(fileUrl, ImageOriginalUrlPolicy.stripWqTransform(fileUrl))
    }

    @Test
    fun selectsPreferredOriginalUrlWithFallbackToStrippedDisplayUrl() {
        val displayWq =
            "https://imgsa.baidu.com/forum/w%3D580%3Bq%3D80/sign=1234/photo.jpg"
        assertEquals(
            "https://imgsa.baidu.com/forum/pic/item/photo.jpg",
            ImageOriginalUrlPolicy.selectPreferredOriginalUrl(originalUrl = null, imageUrl = displayWq),
        )
        assertNull(ImageOriginalUrlPolicy.selectPreferredOriginalUrl(originalUrl = "", imageUrl = ""))
    }

    @Test
    fun buildsDeduplicatedCandidatesWithNonWqFirst() {
        val rawOriginalWq =
            "https://tiebapic.baidu.com/forum/w%3D960%3Bq%3D100/sign=aaaa/hash.jpg"
        val displayWq =
            "https://tiebapic.baidu.com/forum/whfpf%3D720%2C4096%2C0%3Bq%3D60/sign=bbbb/hash.jpg"

        val candidates = ImageOriginalUrlPolicy.buildHighQualityCandidates(rawOriginalWq, displayWq)
        assertEquals(
            listOf(
                "https://tiebapic.baidu.com/forum/pic/item/hash.jpg",
                rawOriginalWq,
            ),
            candidates,
        )
    }

    @Test
    fun prefersServerSignedOriginSrcDirectlyWhenAvailable() {
        val originSrc =
            "https://tiebapic.baidu.com/forum/pic/item/ea11632762d0f70334b843d64efa513d2697c5b1.jpg?tbpicau=2027-01-03-05_8fe3f720"
        val bigCdnSrc =
            "https://tiebapic.baidu.com/forum/w%3D960%3Bq%3D100/sign=dedbb7dd/ea11632762d0f70334b843d64efa513d2697c5b1.jpg?tbpicau=2027-01-03-05_c3c274bb"

        assertEquals(originSrc, ImageOriginalUrlPolicy.selectPreferredOriginalUrl(originSrc, bigCdnSrc))
        assertEquals(
            listOf(originSrc),
            ImageOriginalUrlPolicy.buildHighQualityCandidates(originSrc, bigCdnSrc),
        )
    }

    @Test
    fun rejectedStrippedUrlFallsBackToRawHostOriginalUrl() {
        val rawWqUrl =
            "https://tiebapic.baidu.com/forum/w%3D960%3Bq%3D100/sign=aaaa/0123456789abcdef0123456789abcdef.jpg"
        val strippedUrl =
            "https://tiebapic.baidu.com/forum/pic/item/0123456789abcdef0123456789abcdef.jpg"

        assertEquals(strippedUrl, ImageOriginalUrlPolicy.selectPreferredOriginalUrl(rawWqUrl, rawWqUrl))
        ImageOriginalUrlPolicy.markRejectedHighQualityUrl(strippedUrl)

        assertEquals(rawWqUrl, ImageOriginalUrlPolicy.selectPreferredOriginalUrl(rawWqUrl, rawWqUrl))
        assertEquals(
            listOf(rawWqUrl),
            ImageOriginalUrlPolicy.buildHighQualityCandidates(rawWqUrl, rawWqUrl),
        )
    }

    @Test
    fun downloadMarks404AndInvalidBodyAsRejectedButTreats500AsTransient() {
        val validPng = ByteArrayOutputStream().also { out ->
            ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "png", out)
        }.toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/forum/pic/item/missing.png") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.createContext("/forum/pic/item/invalid.png") { exchange ->
            val body = "not-an-image".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/forum/pic/item/transient.png") { exchange ->
            exchange.sendResponseHeaders(500, -1)
            exchange.close()
        }
        val requests = java.util.concurrent.atomic.AtomicInteger()
        server.createContext("/forum/pic/item/ok.png") { exchange ->
            requests.incrementAndGet()
            exchange.sendResponseHeaders(200, validPng.size.toLong())
            exchange.responseBody.use { it.write(validPng) }
        }
        server.start()
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        val tmpDir = Files.createTempDirectory("url-policy-dl-").toFile()
        try {
            bitmapFixtureClassLoader().use { cl ->
                val policyClass = cl.loadClass(ImageOriginalUrlPolicy::class.java.name)
                val instance = policyClass.getField("INSTANCE").get(null)
                val downloadMethod = policyClass.getMethod("downloadVerifiedImageToFile", String::class.java, File::class.java)
                val isRejectedMethod = policyClass.getMethod("isRejectedHighQualityUrl", String::class.java)
                val isValid = policyClass.getMethod("isValidImageFile", File::class.java)
                val clearMethod = policyClass.declaredMethods
                    .single { it.name.startsWith("clearRuntimeCachesForTest") }
                    .apply { isAccessible = true }

                try {
                    val missingUrl = "$baseUrl/forum/pic/item/missing.png"
                    val missingFile = File(tmpDir, "missing.png")
                    assertFalse(downloadMethod.invoke(instance, missingUrl, missingFile) as Boolean)
                    assertFalse(missingFile.exists())
                    assertTrue(isRejectedMethod.invoke(instance, missingUrl) as Boolean)

                    val invalidUrl = "$baseUrl/forum/pic/item/invalid.png"
                    val invalidFile = File(tmpDir, "invalid.png")
                    assertFalse(downloadMethod.invoke(instance, invalidUrl, invalidFile) as Boolean)
                    assertFalse(invalidFile.exists())
                    assertTrue(isRejectedMethod.invoke(instance, invalidUrl) as Boolean)

                    val transientUrl = "$baseUrl/forum/pic/item/transient.png"
                    val transientFile = File(tmpDir, "transient.png")
                    assertFalse(downloadMethod.invoke(instance, transientUrl, transientFile) as Boolean)
                    assertFalse(isRejectedMethod.invoke(instance, transientUrl) as Boolean)

                    val okUrl = "$baseUrl/forum/pic/item/ok.png"
                    val okFile = File(tmpDir, "ok.png")
                    assertTrue(downloadMethod.invoke(instance, okUrl, okFile) as Boolean)
                    assertTrue(okFile.isFile && okFile.length() == validPng.size.toLong())
                    assertTrue(isValid.invoke(instance, okFile) as Boolean)
                    assertTrue(okFile.delete())
                    assertFalse(isValid.invoke(instance, okFile) as Boolean)

                    val ensure = policyClass.getMethod("ensureOriginal", String::class.java, File::class.java)
                    val signed = "$okUrl?w=960&tbpicau=test"
                    val signedFile = File(tmpDir, "signed.png").apply { writeBytes(validPng) }
                    repeat(2) { assertTrue(ensure.invoke(instance, signed, signedFile) as Boolean) }
                    assertEquals(1, requests.get())
                    signedFile.writeText("broken")
                    val callers = List(6) {
                        java.util.concurrent.CompletableFuture.supplyAsync { ensure.invoke(instance, signed, signedFile) as Boolean }
                    }
                    callers.forEach { assertTrue(it.get(10, java.util.concurrent.TimeUnit.SECONDS)) }
                    assertEquals(2, requests.get())
                } finally {
                    clearMethod.invoke(instance)
                }
            }
        } finally {
            server.stop(0)
            tmpDir.deleteRecursively()
        }
    }

    private fun bitmapFixtureClassLoader(): URLClassLoader {
        val production = listOf(ImageOriginalUrlPolicy::class.java.name)
        return object : URLClassLoader(arrayOf(compiledBitmapStubDir.toURI().toURL()), javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                val loaded = when {
                    name.startsWith("android.graphics.") -> findLoadedClass(name) ?: findClass(name)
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
        val compiledBitmapStubDir: File by lazy {
            val root = Files.createTempDirectory("bitmap-stub-fixture-").toFile()
            Runtime.getRuntime().addShutdownHook(Thread { root.deleteRecursively() })
            val src = File(root, "src").apply { check(mkdirs()) }
            val out = File(root, "classes").apply { check(mkdirs()) }
            val bitmapJava = File(src, "android/graphics/Bitmap.java").apply {
                parentFile?.mkdirs()
                writeText("package android.graphics; public class Bitmap {}")
            }
            val bitmapFactoryJava = File(src, "android/graphics/BitmapFactory.java").apply {
                parentFile?.mkdirs()
                writeText(
                    """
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
                    """.trimIndent(),
                )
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
                    bitmapJava.absolutePath,
                    bitmapFactoryJava.absolutePath,
                ),
            )
            out
        }
    }
}
