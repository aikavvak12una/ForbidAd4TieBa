package com.forbidad4tieba.hook.ui.about

import com.forbidad4tieba.hook.core.XposedCompat
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal data class AboutPayload(
    val revision: Long,
    val items: List<AboutItem>,
    val update: RemoteUpdateInfo?,
    val telemetry: List<TelemetryConfig>,
    val controls: RemoteControls,
)

internal object AboutPayloadParser {
    private const val MIN_DATE_REVISION = 2020_01_01_01L
    private const val MAX_DATE_REVISION = 2099_12_31_99L

    /** Validates a 10-digit YYYYMMDDNN date sequence (e.g. 2026120801). */
    internal fun isValidDateRevision(revision: Long): Boolean {
        if (revision !in MIN_DATE_REVISION..MAX_DATE_REVISION) return false
        val year = (revision / 1_000_000L).toInt()
        val month = ((revision / 10_000L) % 100L).toInt()
        val day = ((revision / 100L) % 100L).toInt()
        val sequence = (revision % 100L).toInt()
        if (sequence !in 1..99) return false
        return try {
            LocalDate.of(year, month, day)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun parse(payload: String, warn: (String) -> Unit = XposedCompat::logW): AboutPayload? {
        return try {
            val root = JSONObject(payload)
            val schema = root.optInt("schema", -1)
            if (schema != ManifestSignatureVerifier.SUPPORTED_SCHEMA) {
                warn("[AboutInfo] parse failed: schema=$schema")
                return null
            }
            val revision = root.optLong("revision", -1L)
            if (!isValidDateRevision(revision)) {
                warn("[AboutInfo] parse failed: invalid date revision=$revision")
                return null
            }

            AboutPayload(
                revision = revision,
                items = parseItems(root.optJSONArray("items"), warn),
                update = parseUpdate(root.optJSONObject("update"), warn),
                telemetry = AboutTelemetry.parseConfig(root),
                controls = RemoteControlPolicy.parse(root),
            )
        } catch (t: Throwable) {
            warn("[AboutInfo] parse exception: ${t.message}")
            null
        }
    }

    private fun parseItems(itemsArray: JSONArray?, warn: (String) -> Unit): List<AboutItem> {
        if (itemsArray == null || itemsArray.length() == 0) return emptyList()
        val parsed = ArrayList<AboutItem>(itemsArray.length())
        for (i in 0 until itemsArray.length()) {
            val item = itemsArray.optJSONObject(i)
            if (item == null) {
                warn("[AboutInfo] items[$i] ignored: not object")
                continue
            }
            val title = item.optString("title", "").trim()
            val description = item.optString("description", "").trim()
            if (title.isEmpty() || description.isEmpty()) {
                warn("[AboutInfo] items[$i] ignored: title/description empty")
                continue
            }
            val hasLink = item.optBoolean("hasLink", false)
            val itemUrl = item.optString("url", "").trim().ifEmpty { null }
            if (hasLink && (itemUrl == null || !isHttpOrHttpsUrl(itemUrl))) {
                warn("[AboutInfo] items[$i] ignored: invalid url")
                continue
            }
            parsed.add(
                AboutItem(
                    title = title,
                    description = description,
                    url = if (hasLink) itemUrl else null,
                )
            )
        }
        return parsed
    }

    private fun parseUpdate(updateObject: JSONObject?, warn: (String) -> Unit): RemoteUpdateInfo? {
        if (updateObject == null) return null
        val latestVersionCode = updateObject.optInt("latestVersionCode", 0)
        val latestVersionName = updateObject.optString("latestVersionName", "").trim()
        val downloadUrl = updateObject.optString("downloadUrl", "").trim()
        if (latestVersionCode <= 0 || latestVersionName.isEmpty() || !isHttpOrHttpsUrl(downloadUrl)) {
            warn("[AboutInfo] update section ignored: invalid version or downloadUrl")
            return null
        }

        val releasesArray = updateObject.optJSONArray("releases")
        val releases = ArrayList<RemoteReleaseNote>(releasesArray?.length() ?: 0)
        if (releasesArray != null) {
            for (i in 0 until releasesArray.length()) {
                val entry = releasesArray.optJSONObject(i) ?: continue
                val versionCode = entry.optInt("versionCode", 0)
                val versionName = entry.optString("versionName", "").trim()
                if (versionCode <= 0 || versionName.isEmpty()) continue
                val date = entry.optString("date", "").trim().ifEmpty { null }
                val notesArray = entry.optJSONArray("notes")
                val notes = ArrayList<String>(notesArray?.length() ?: 0)
                if (notesArray != null) {
                    for (j in 0 until notesArray.length()) {
                        val line = notesArray.optString(j, "").trim()
                        if (line.isNotEmpty()) notes.add(line)
                    }
                }
                releases.add(
                    RemoteReleaseNote(
                        versionCode = versionCode,
                        versionName = versionName,
                        date = date,
                        notes = notes,
                    )
                )
            }
        }

        return RemoteUpdateInfo(
            latestVersionCode = latestVersionCode,
            latestVersionName = latestVersionName,
            downloadUrl = downloadUrl,
            releases = releases,
        )
    }
}
