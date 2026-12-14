package com.forbidad4tieba.hook.ui.about

import com.forbidad4tieba.hook.ui.TiebaAccountIdentity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class AboutPolicyTest {
    private val environment = RuntimeEnvironment(
        tiebaVersionName = "22.15.5.0",
        hostSourceKind = "apk",
        androidSdk = 35,
        xposedApiVersion = "102",
        xposedFrameworkName = "LSPosed",
        xposedFrameworkVersion = "2.2.1",
        xposedFrameworkVersionCode = "7912",
        xposedFrameworkProperties = "1",
        xposedFrameworkCapabilities = listOf("PROP_CAP_SYSTEM"),
        runtimeKind = "lsposed",
        patchMode = "none",
    )

    @Test
    fun boundedReaderCountsUtf8AndLeavesAnOversizedTailUnread() {
        val bytes = "中文abc".toByteArray(Charsets.UTF_8)
        val read = AboutPayloadReader.read(ByteArrayInputStream(bytes), bytes.size)
        assertEquals("中文abc", read.value)
        assertEquals(9, read.bytes)

        val stream = ByteArrayInputStream(ByteArray(100))
        try {
            AboutPayloadReader.read(stream, 10)
            fail("Oversized payload should be rejected")
        } catch (_: IOException) {
            assertEquals(89, stream.available())
        }
    }

    @Test
    fun payloadParserEnforcesSchema2DateRevisionAndIsolatesInvalidItems() {
        val warnings = mutableListOf<String>()
        val parsed = AboutPayloadParser.parse(
            """{
                "schema": 2,
                "revision": 2026120801,
                "items": [
                    {"title": " A ", "description": " first "},
                    {"title": "", "description": "invalid"},
                    {"title": "B", "description": "second", "hasLink": false, "url": "ignored"}
                ],
                "update": {
                    "latestVersionCode": 55,
                    "latestVersionName": "26121001",
                    "downloadUrl": "https://example.com/releases",
                    "releases": [
                        {"versionCode": 55, "versionName": "26121001", "date": "2026-12-10", "notes": ["note 1"]}
                    ]
                }
            }""",
            warnings::add,
        )!!
        assertEquals(2026120801L, parsed.revision)
        assertEquals(listOf("A", "B"), parsed.items.map { it.title })
        assertEquals("first", parsed.items[0].description)
        assertNull(parsed.items[1].url)
        assertEquals(55, parsed.update?.latestVersionCode)
        assertEquals(1, parsed.update?.releases?.size)
        assertTrue(parsed.telemetry.isEmpty())
        assertEquals(1, warnings.size)

        assertTrue(AboutPayloadParser.isValidDateRevision(2026120801L))
        assertTrue(AboutPayloadParser.isValidDateRevision(2028022999L))
        assertFalse(AboutPayloadParser.isValidDateRevision(2026022901L))
        assertFalse(AboutPayloadParser.isValidDateRevision(2026120800L))
        assertFalse(AboutPayloadParser.isValidDateRevision(1L))

        warnings.clear()
        for (raw in listOf(
            "broken",
            """{"schema":1,"revision":2026120801,"items":[]}""",
            """{"schema":2,"items":[]}""",
            """{"schema":2,"revision":0,"items":[]}""",
            """{"schema":2,"revision":7,"items":[]}""",
            """{"schema":2,"revision":2026023001,"items":[]}""",
        )) {
            assertNull(AboutPayloadParser.parse(raw, warnings::add))
        }
        assertEquals(6, warnings.size)
    }

    @Test
    fun manifestSignatureVerifierValidatesEnvelopeRejectsTamperingAndVerifiesRepoManifest() {
        val keyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val publicKeyBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        val payload = """{"schema":2,"revision":2026120801,"items":[]}"""
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        val sigBytes = Signature.getInstance("SHA256withECDSA").run {
            initSign(keyPair.private)
            update(payloadBytes)
            sign()
        }
        val envelope = JSONObject()
            .put("schema", 2)
            .put("alg", "ES256")
            .put("payloadBase64", Base64.getEncoder().encodeToString(payloadBytes))
            .put("sig", Base64.getEncoder().encodeToString(sigBytes))

        val warnings = mutableListOf<String>()
        assertEquals(payload, ManifestSignatureVerifier.verifyEnvelope(envelope.toString(), publicKeyBase64, warnings::add))
        assertTrue(warnings.isEmpty())

        val tamperedPayload = Base64.getEncoder().encodeToString(
            """{"schema":2,"revision":2026120802,"items":[]}""".toByteArray(Charsets.UTF_8),
        )
        val tampered = JSONObject(envelope.toString()).put("payloadBase64", tamperedPayload).toString()
        assertNull(ManifestSignatureVerifier.verifyEnvelope(tampered, publicKeyBase64, warnings::add))
        assertNull(ManifestSignatureVerifier.verifyEnvelope(envelope.toString(), ManifestSignatureVerifier.DEFAULT_PUBLIC_KEY_BASE64, warnings::add))
        assertEquals(2, warnings.size)

        val repoManifest = locateRepoManifestFile()
        assertNotNull("Expected repository root manifest.json to exist", repoManifest)
        val repoWarnings = mutableListOf<String>()
        val verifiedJson = ManifestSignatureVerifier.verifyEnvelope(
            repoManifest!!.readText(Charsets.UTF_8),
            ManifestSignatureVerifier.DEFAULT_PUBLIC_KEY_BASE64,
            repoWarnings::add,
        )
        assertNotNull("Repository manifest.json must verify with DEFAULT_PUBLIC_KEY_BASE64: $repoWarnings", verifiedJson)
        val parsedRepoManifest = AboutPayloadParser.parse(verifiedJson!!, repoWarnings::add)
        assertNotNull("Repository manifest.json payload must parse cleanly: $repoWarnings", parsedRepoManifest)
        assertTrue(AboutPayloadParser.isValidDateRevision(parsedRepoManifest!!.revision))
        assertTrue(parsedRepoManifest.items.isNotEmpty())
        assertTrue(parsedRepoManifest.telemetry.isNotEmpty())
        assertTrue(repoWarnings.isEmpty())
    }

    @Test
    fun remoteUpdatePolicyAggregatesMultiVersionReleasesAndRespectsIgnoreAnd24hSnooze() {
        val update = RemoteUpdateInfo(
            latestVersionCode = 54,
            latestVersionName = "26121501",
            downloadUrl = "https://github.com/aikavvak12una/ForbidAd4TieBa/releases",
            releases = listOf(
                RemoteReleaseNote(52, "26120901", "2026-12-09", listOf("fix A")),
                RemoteReleaseNote(54, "26121501", "2026-12-15", listOf("feat C")),
                RemoteReleaseNote(53, "26121201", "2026-12-12", listOf("feat B")),
                RemoteReleaseNote(53, "26121201", "2026-12-12", listOf("duplicate")),
                RemoteReleaseNote(51, "26120701", "2026-12-07", listOf("current")),
                RemoteReleaseNote(55, "26122001", "2026-12-20", listOf("beyond latest")),
            ),
        )

        assertNull(RemoteUpdatePolicy.resolveNotice(update, 54, "26121501"))
        assertNull(RemoteUpdatePolicy.resolveNotice(update, 55, "26122001"))

        val fullSpan = RemoteUpdatePolicy.resolveNotice(update, 51, "26120701")!!
        assertEquals(3, fullSpan.skippedVersionCount)
        assertEquals(listOf(54, 53, 52), fullSpan.releases.map { it.versionCode })
        assertFalse(fullSpan.hasOlderOmittedVersions)

        val omittedSpan = RemoteUpdatePolicy.resolveNotice(update, 49, "26120101")!!
        assertEquals(5, omittedSpan.skippedVersionCount)
        assertTrue(omittedSpan.hasOlderOmittedVersions)

        val now = 1_000_000L
        assertTrue(RemoteUpdatePolicy.shouldAutoPromptForState(54, ignoredVersionCode = 0, snoozedVersionCode = 0, snoozedUntilMs = 0L, nowMs = now))
        assertFalse(RemoteUpdatePolicy.shouldAutoPromptForState(54, ignoredVersionCode = 54, snoozedVersionCode = 0, snoozedUntilMs = 0L, nowMs = now))
        assertTrue(RemoteUpdatePolicy.shouldAutoPromptForState(55, ignoredVersionCode = 54, snoozedVersionCode = 0, snoozedUntilMs = 0L, nowMs = now))
        assertFalse(RemoteUpdatePolicy.shouldAutoPromptForState(54, ignoredVersionCode = 0, snoozedVersionCode = 54, snoozedUntilMs = now + 1000L, nowMs = now))
        assertTrue(RemoteUpdatePolicy.shouldAutoPromptForState(54, ignoredVersionCode = 0, snoozedVersionCode = 54, snoozedUntilMs = now, nowMs = now))
        assertTrue(RemoteUpdatePolicy.shouldAutoPromptForState(55, ignoredVersionCode = 0, snoozedVersionCode = 54, snoozedUntilMs = now + 1000L, nowMs = now))
    }

    @Test
    fun lateResponseCannotReplaceANewerVerifiedManifest() {
        val cache = AboutStartupCache()
        val initial = AboutPayload(2026120801L, emptyList(), null, emptyList(), RemoteControls.DEFAULT)
        val earlier = initial.copy(revision = 2026120802L)
        val latest = initial.copy(revision = 2026120803L)
        assertSame(initial, cache.getOrRead { initial })
        assertSame(latest, cache.publish(latest) { advanced -> advanced })
        assertSame(latest, cache.publish(earlier) { error("late response wrote disk or metadata") })
        assertSame(latest, cache.publish(initial) { error("late 304 restored obsolete metadata") })
        assertSame(latest, cache.publish(latest.copy()) { advanced -> !advanced })
        assertSame(latest, cache.getOrRead { error("unexpected disk read") })
        assertFalse(cache.applyIfCurrent(initial) { fail("applied stale controls after account resolution") })
        assertTrue(cache.applyIfCurrent(latest) { assertSame(latest, cache.current) })
    }

    @Test
    fun cachedMissDoesNotOutliveTheFirstVerifiedResponse() {
        val cache = AboutStartupCache()
        assertNull(cache.getOrRead { null })
        assertNull(cache.getOrRead { error("repeated disk miss") })
        assertTrue(cache.applyIfCurrent(null) {})
        val verified = AboutPayload(2026120801L, emptyList(), null, emptyList(), RemoteControls.DEFAULT)
        assertSame(verified, cache.publish(verified) { advanced -> advanced })
        assertFalse(cache.applyIfCurrent(null) { fail("defaults superseded verified controls") })
        assertSame(verified, cache.current)
    }

    @Test
    fun failedManifestWriteKeepsVerifiedControlsAndAllowsRetry() {
        val cache = AboutStartupCache()
        val previous = AboutPayload(2026120801L, emptyList(), null, emptyList(), RemoteControls.DEFAULT)
        val next = previous.copy(revision = previous.revision + 1)
        cache.getOrRead { previous }
        assertNull(cache.publish(next) { false })
        assertSame(previous, cache.current)
        assertFalse(cache.applyIfCurrent(next) { fail("applied unpersisted payload") })
        assertSame(next, cache.publish(next) { advanced -> advanced })
        assertSame(next, cache.current)
    }

    @Test
    fun manifestSourceSelectionReusesStickySourceAndInvalidatesStaleEtagsOnRevisionAdvance() {
        assertEquals(listOf(0, 1, 2), ManifestSourceSelection.attemptOrder(3, 0))
        assertEquals(listOf(1, 0, 2), ManifestSourceSelection.attemptOrder(3, 1))
        assertEquals(listOf(2, 0, 1), ManifestSourceSelection.attemptOrder(3, 2))
        assertEquals(listOf(0, 1, 2), ManifestSourceSelection.attemptOrder(3, 99))

        val initial = ManifestCacheMeta(
            preferredSourceIndex = 0,
            cachedRevision = 2026120701L,
            etags = mapOf("https://fastly.jsdelivr.net/gh/example/manifest.json" to "\"e-fastly-1\""),
        )
        val switchedToGithub = AboutInfoRepository.updatedMetaForSuccess(
            previous = initial,
            sourceIndex = 1,
            url = "https://raw.githubusercontent.com/example/manifest.json",
            etag = "\"e-github-2\"",
            revision = 2026120801L,
        )
        assertEquals(1, switchedToGithub.preferredSourceIndex)
        assertEquals(2026120801L, switchedToGithub.cachedRevision)
        assertEquals(
            mapOf("https://raw.githubusercontent.com/example/manifest.json" to "\"e-github-2\""),
            switchedToGithub.etags,
        )

        val fallbackToCfSameRevision = AboutInfoRepository.updatedMetaForSuccess(
            previous = switchedToGithub,
            sourceIndex = 2,
            url = "https://fa4tb.1937773.xyz/manifest.json",
            etag = "\"e-cf-2\"",
            revision = 2026120801L,
        )
        assertEquals(2, fallbackToCfSameRevision.preferredSourceIndex)
        assertEquals(2, fallbackToCfSameRevision.etags.size)
        assertEquals(
            fallbackToCfSameRevision,
            ManifestCacheMeta.fromJson(fallbackToCfSameRevision.toJson().toString()),
        )

        val recoveredAfterCacheCorruption = AboutInfoRepository.updatedMetaForSuccess(
            previous = fallbackToCfSameRevision.copy(cachedRevision = 2026120899L),
            sourceIndex = 2,
            url = "https://fa4tb.1937773.xyz/manifest.json",
            etag = "\"e-cf-recovered\"",
            revision = 2026120802L,
        )
        assertEquals(2026120802L, recoveredAfterCacheCorruption.cachedRevision)
        assertEquals(
            mapOf("https://fa4tb.1937773.xyz/manifest.json" to "\"e-cf-recovered\""),
            recoveredAfterCacheCorruption.etags,
        )
    }

    @Test
    fun telemetryScheduleParsesOncePerDayAndEveryColdStartWithoutHostRestriction() {
        val configs = AboutTelemetry.parseConfig(
            JSONObject(
                """{
                    "telemetry": [
                        {
                            "name": "daily",
                            "enabled": true,
                            "endpoint": "https://telemetry.other-domain.example/v1/heartbeat",
                            "method": "POST",
                            "schedule": {"mode": "once_per_day", "successOncePerDay": true}
                        },
                        {
                            "name": "cold_start",
                            "enabled": true,
                            "endpoint": "https://telemetry.other-domain.example/v1/start",
                            "method": "PUT",
                            "schedule": {"mode": "every_cold_start"}
                        },
                        {
                            "name": "bool_false",
                            "enabled": true,
                            "endpoint": "https://telemetry.other-domain.example/v1/raw",
                            "schedule": {"successOncePerDay": false}
                        },
                        {
                            "name": "disabled",
                            "enabled": false,
                            "endpoint": "https://telemetry.other-domain.example/v1/off"
                        }
                    ]
                }""",
            ),
        )
        assertEquals(3, configs.size)
        assertEquals(TelemetrySchedule.ONCE_PER_DAY, configs[0].schedule)
        assertTrue(configs[0].successOncePerDay)
        assertEquals(TelemetrySchedule.EVERY_COLD_START, configs[1].schedule)
        assertFalse(configs[1].successOncePerDay)
        assertEquals("PUT", configs[1].method)
        assertEquals(TelemetrySchedule.EVERY_COLD_START, configs[2].schedule)
        assertEquals(TelemetrySchedule.ONCE_PER_DAY, AboutTelemetry.parseTelemetrySchedule(JSONObject()))
    }

    @Test
    fun enabledUnknownDisabledAndAccountHashRemoteRulesStayIndependent() {
        val unknown = """{"field":"future_field","op":"eq","value":1}"""
        val current = """{"field":"module_version_code","op":"gte","value":45}"""
        assertTrue(evaluate(current).lockHiddenFeatures)
        assertFalse(evaluate(unknown).lockHiddenFeatures)
        assertFalse(evaluate("""{"not":$unknown}""").lockHiddenFeatures)
        assertTrue(evaluate("""{"all":[$unknown,$current]}""").lockHiddenFeatures)
        assertTrue(evaluate("""{"any":[$unknown,$current]}""").lockHiddenFeatures)

        val disabled = rule(current).copy(enabled = false)
        val result = RemoteControlPolicy.evaluate(listOf(disabled), context(null))
        assertFalse(result.lockHiddenFeatures)
        assertEquals(0, result.matchedRuleCount)

        val accountHash = TiebaAccountIdentity.accountIdSha256("123456789")
        val hashRule = rule("""{"field":"account_id_sha256","op":"eq","value":"$accountHash"}""")
        assertTrue(RemoteControlPolicy.dependsOnAccountId(RemoteControls(listOf(hashRule))))
        assertTrue(RemoteControlPolicy.evaluate(listOf(hashRule), context("123456789")).lockHiddenFeatures)
        assertFalse(RemoteControlPolicy.evaluate(listOf(hashRule), context("987654321")).lockHiddenFeatures)
        assertFalse(RemoteControlPolicy.evaluate(listOf(hashRule), context("invalid_id")).lockHiddenFeatures)

        // Legacy removed environment_level field is ignored and fails closed.
        assertFalse(evaluate("""{"field":"environment_level","op":"eq","value":0}""").lockHiddenFeatures)
    }

    @Test
    fun remoteRulesMatchHeartbeatFieldsInSnakeAndCamelCaseIncludingCapabilitiesAndUuid() {
        val expectedUuid = AboutTelemetry.telemetryUuidForAccountId("123456789")
        val uuidRule = rule("""{"field":"uuid","op":"eq","value":"$expectedUuid"}""")
        assertTrue(RemoteControlPolicy.dependsOnAccountId(RemoteControls(listOf(uuidRule))))
        assertTrue(RemoteControlPolicy.evaluate(listOf(uuidRule), context("123456789")).lockHiddenFeatures)
        assertFalse(RemoteControlPolicy.evaluate(listOf(uuidRule), context(null)).lockHiddenFeatures)

        val envOnlyRule = rule("""{"field":"tieba_version_name","op":"eq","value":"22.15.5.0"}""")
        assertFalse(RemoteControlPolicy.dependsOnAccountId(RemoteControls(listOf(envOnlyRule))))

        val matchingConditions = listOf(
            """{"field":"module_version","op":"eq","value":"26120801(51)"}""",
            """{"field":"moduleVersion","op":"contains","value":"26120801"}""",
            """{"field":"module_version_name","op":"eq","value":"26120801"}""",
            """{"field":"tieba_version_name","op":"eq","value":"22.15.5.0"}""",
            """{"field":"tiebaVersionName","op":"matches","value":"^22\\.15\\."}""",
            """{"field":"host_source_kind","op":"eq","value":"apk"}""",
            """{"field":"hostSourceKind","op":"in","value":["apk","npatch-origin"]}""",
            """{"field":"android_sdk","op":"gte","value":35}""",
            """{"field":"androidSdk","op":"eq","value":35}""",
            """{"field":"xposed_api_version","op":"gte","value":102}""",
            """{"field":"xposedFrameworkName","op":"contains","value":"LSP"}""",
            """{"field":"xposed_framework_version","op":"eq","value":"2.2.1"}""",
            """{"field":"xposed_framework_version_code","op":"eq","value":7912}""",
            """{"field":"xposed_framework_properties","op":"eq","value":"1"}""",
            """{"field":"xposed_framework_capabilities","op":"contains","value":"PROP_CAP_SYSTEM"}""",
            """{"field":"xposedFrameworkCapabilities","op":"not_contains","value":"PROP_CAP_REMOTE"}""",
            """{"field":"runtime_kind","op":"eq","value":"lsposed"}""",
            """{"field":"patchMode","op":"eq","value":"none"}""",
        )
        for (condition in matchingConditions) {
            assertTrue("Expected condition to match: $condition", evaluate(condition).lockHiddenFeatures)
        }

        val noCapEnv = environment.copy(
            hostSourceKind = "npatch-origin",
            xposedFrameworkCapabilities = emptyList(),
            patchMode = "integrated",
        )
        val noSystemCapRule = rule(
            """{"all":[
                {"field":"xposed_framework_capabilities","op":"not_contains","value":"PROP_CAP_SYSTEM"},
                {"field":"host_source_kind","op":"in","value":["npatch-origin","lspatch-origin"]}
            ]}""",
        )
        assertTrue(
            RemoteControlPolicy.evaluate(
                listOf(noSystemCapRule),
                RemoteControlPolicy.RemoteConditionContext(noCapEnv, null, 51, "26120801"),
            ).lockHiddenFeatures,
        )
        assertFalse(RemoteControlPolicy.evaluate(listOf(noSystemCapRule), context(null)).lockHiddenFeatures)
        assertFalse(environment.toJson().has("environmentRatingLevel"))
    }

    private fun context(account: String?) =
        RemoteControlPolicy.RemoteConditionContext(environment, account, 51, "26120801")

    private fun rule(condition: String) =
        RemoteRule("test", true, JSONObject(condition), listOf(RemoteAction.LockHiddenFeatures))

    private fun evaluate(condition: String) =
        RemoteControlPolicy.evaluate(listOf(rule(condition)), context(null))

    private fun locateRepoManifestFile(): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(4) {
            val candidate = File(dir, "manifest.json")
            if (candidate.isFile) return candidate
            dir = dir?.parentFile
        }
        return null
    }
}
