package com.forbidad4tieba.hook.ui.about

import com.forbidad4tieba.hook.core.XposedCompat
import org.json.JSONObject
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Verifies the ECDSA P-256 (SHA256withECDSA) envelope around manifest.json. */
internal object ManifestSignatureVerifier {
    const val SUPPORTED_SCHEMA = 2
    const val SUPPORTED_ALGORITHM = "ES256"
    private const val JCA_SIGNATURE_ALGORITHM = "SHA256withECDSA"

    // SPKI Base64 public key paired with local_docs/manifest-keys/manifest-private.pem.
    // Replace this constant if you rotate keys with `java scripts/SignManifest.java keygen`.
    const val DEFAULT_PUBLIC_KEY_BASE64 =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAESrsI+jDVNP2/oWlb3gyt4OqRsVBIbOyb123H6JmHTsUQOjfbq76NweAkypOoB//paGFdbMCOWV3ZXDB46RVjrg=="

    private val defaultPublicKey: PublicKey by lazy { decodePublicKey(DEFAULT_PUBLIC_KEY_BASE64) }

    fun verifyEnvelope(
        rawEnvelope: String,
        publicKeyBase64: String = DEFAULT_PUBLIC_KEY_BASE64,
        warn: (String) -> Unit = XposedCompat::logW,
    ): String? {
        return try {
            val root = JSONObject(rawEnvelope)
            val schema = root.optInt("schema", -1)
            if (schema != SUPPORTED_SCHEMA) {
                warn("[AboutInfo] manifest envelope rejected: schema=$schema")
                return null
            }
            val alg = root.optString("alg", "").trim()
            if (alg != SUPPORTED_ALGORITHM) {
                warn("[AboutInfo] manifest envelope rejected: alg=$alg")
                return null
            }
            val payloadBase64 = root.optString("payloadBase64", "").trim()
            val sigBase64 = root.optString("sig", "").trim()
            if (payloadBase64.isEmpty() || sigBase64.isEmpty()) {
                warn("[AboutInfo] manifest envelope rejected: missing payloadBase64 or sig")
                return null
            }

            val decoder = Base64.getDecoder()
            val payloadBytes = decoder.decode(payloadBase64)
            if (payloadBytes.size < 2 || payloadBytes.size > AboutPayloadReader.MAX_BYTES) {
                warn("[AboutInfo] manifest envelope rejected: payload size=${payloadBytes.size}")
                return null
            }
            val sigBytes = decoder.decode(sigBase64)
            if (sigBytes.isEmpty()) {
                warn("[AboutInfo] manifest envelope rejected: empty signature")
                return null
            }

            val publicKey = if (publicKeyBase64 == DEFAULT_PUBLIC_KEY_BASE64) {
                defaultPublicKey
            } else {
                decodePublicKey(publicKeyBase64)
            }
            val signature = Signature.getInstance(JCA_SIGNATURE_ALGORITHM)
            signature.initVerify(publicKey)
            signature.update(payloadBytes)
            if (!signature.verify(sigBytes)) {
                warn("[AboutInfo] manifest signature verification failed")
                return null
            }
            String(payloadBytes, Charsets.UTF_8)
        } catch (t: Throwable) {
            warn("[AboutInfo] manifest signature verification error: ${t.message}")
            null
        }
    }

    private fun decodePublicKey(base64: String): PublicKey {
        val cleaned = base64
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace(Regex("\\s+"), "")
        val der = Base64.getDecoder().decode(cleaned)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))
    }
}
