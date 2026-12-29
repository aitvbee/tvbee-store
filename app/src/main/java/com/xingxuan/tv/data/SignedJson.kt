package com.xingxuan.tv.data

import android.util.Base64
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Signed JSON files from the repo (catalog/catalog.json, update/latest.json), as written by tools/sign_json.py.
 *
 * They are read through CDNs and mirrors we don't control (jsDelivr, ghfast.top). The catalog names every APK's
 * download URL and SHA-256, so a mirror that could rewrite it could hand out any APK; hence a signature over the
 * exact bytes. Format, so the file stays one plain JSON object and file + signature can never be out of step:
 *
 *     {"sig":"<base64 ECDSA P-256 / SHA-256 signature, DER>",<the original JSON after its opening "{">
 *
 * The signed message is the original: "{" followed by everything after `",`. ECDSA rather than Ed25519, because
 * Android only has Ed25519 from 13 on.
 */
object SignedJson {
    /**
     * Keys whose signatures are accepted (X.509 SubjectPublicKeyInfo, base64). The private key is
     * ~/.xingxuan/catalog-signing.pem (and the CATALOG_SIGNING_KEY secret of the repo's Actions). To rotate: add the
     * new key here, ship an APK, and only later sign with the new key; tools/sign_json.py checks it signs for one of these.
     */
    private val KEYS = listOf(
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEeIx80uBgLjb9tdcLg+Dp+/e+wg4Xj2z3Taiby+oWfmgEHh8x7lxfwmYxZp+by0J4QTFAFlblXKaSJPLw0zIHXA==",
    )
    private val keys: List<PublicKey> by lazy {
        KEYS.map { KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(it, Base64.DEFAULT))) }
    }
    private val PREFIX = "{\"sig\":\"".toByteArray()

    /** The original JSON text of a signed file, or an exception saying why it can't be trusted. */
    fun open(file: ByteArray): String {
        require(file.size > PREFIX.size && PREFIX.indices.all { file[it] == PREFIX[it] }) { "unsigned" }
        val end = (PREFIX.size until file.size).firstOrNull { file[it] == '"'.code.toByte() }
        require(end != null && end + 1 < file.size && file[end + 1] == ','.code.toByte()) { "malformed signature" }
        val sig = Base64.decode(file.copyOfRange(PREFIX.size, end), Base64.DEFAULT)
        val message = byteArrayOf('{'.code.toByte()) + file.copyOfRange(end + 2, file.size)
        val ok = keys.any { key ->
            runCatching { Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(message); verify(sig) } }.getOrDefault(false)
        }
        require(ok) { "bad signature" }
        return message.decodeToString()
    }
}
