package online.shpyn.easy.core.activation

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.internal.LazilyParsedNumber
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import online.shpyn.easy.core.slots.SlotId
import org.bouncycastle.math.ec.rfc8032.Ed25519
import org.bouncycastle.util.encoders.Base64

/**
 * Verifies the envelope `{v, alg, kid, payload, sig}` and parses the payload.
 *
 * @param trustedKeys `kid` -> raw 32-byte Ed25519 public key. Several keys allow rotation.
 * @param allowLegacy v1 compatibility for debug builds only (activation-payload.md): payloads without
 *   `expires_at` and `null` slots. Release builds reject both.
 */
class ActivationVerifier(private val trustedKeys: Map<String, ByteArray>, private val allowLegacy: Boolean = false) {

    fun verify(envelopeBytes: ByteArray, nowEpochSec: Long): ActivationResult {
        val env = parseObject(envelopeBytes) ?: return invalid(ActivationResult.Reason.MALFORMED, "envelope json")
        if (env.int("v") != 1) return invalid(ActivationResult.Reason.UNSUPPORTED_VERSION, "v")
        if (env.str("alg") != "Ed25519") return invalid(ActivationResult.Reason.UNSUPPORTED_VERSION, "alg")
        val kid = env.str("kid") ?: return invalid(ActivationResult.Reason.MALFORMED, "kid")
        val key = trustedKeys[kid] ?: return invalid(ActivationResult.Reason.UNKNOWN_KEY, kid)
        if (key.size != Ed25519.PUBLIC_KEY_SIZE) return invalid(ActivationResult.Reason.UNKNOWN_KEY, "key size")

        val payloadBytes = env.str("payload")?.let(::b64url) ?: return invalid(ActivationResult.Reason.MALFORMED, "payload")
        val sig = env.str("sig")?.let(::b64url) ?: return invalid(ActivationResult.Reason.MALFORMED, "sig")
        if (sig.size != Ed25519.SIGNATURE_SIZE) return invalid(ActivationResult.Reason.BAD_SIGNATURE, "sig size")

        val ok = runCatching {
            Ed25519.verify(sig, 0, key, 0, payloadBytes, 0, payloadBytes.size)
        }.getOrDefault(false)
        if (!ok) return invalid(ActivationResult.Reason.BAD_SIGNATURE)

        val payload = parsePayload(payloadBytes) ?: return invalid(ActivationResult.Reason.MALFORMED, "payload json")
        if (payload.expiresAt != null && payload.expiresAt <= nowEpochSec) {
            return invalid(ActivationResult.Reason.EXPIRED)
        }
        return ActivationResult.Valid(payload)
    }

    private fun parsePayload(bytes: ByteArray): ActivationPayload? {
        val o = parseObject(bytes) ?: return null
        if (o.str("schema") != ActivationPayload.SCHEMA_V1) return null
        val payloadId = o.str("payload_id") ?: return null
        val bundleId = o.str("bundle_id") ?: return null
        val generation = o.long("generation") ?: return null
        val issuedAt = o.long("issued_at") ?: return null
        if (generation < 0) return null
        if (!allowLegacy && !o.has("expires_at")) return null

        val activation = o.obj("activation")?.let { a ->
            val endpoint = a.str("endpoint")
            val token = a.str("token")
            if (endpoint != null && token != null && isHttps(endpoint)) ActivationPayload.Activation(endpoint, token) else null
        }

        val slots = LinkedHashMap<SlotId, ActivationPayload.SlotGrant?>()
        val slotsObj = o.obj("slots")
        if (slotsObj != null) {
            for (slot in SlotId.entries) {
                if (!slotsObj.has(slot.key)) continue
                val el = slotsObj.get(slot.key)
                if (el == null || el.isJsonNull) {
                    if (!allowLegacy) return null
                    slots[slot] = null
                    continue
                }
                val s = el.takeIf { it.isJsonObject }?.asJsonObject ?: return null
                val url = s.str("sub_url") ?: return null
                if (!isHttps(url)) return null
                // #25: optional backup; when present it must be HTTPS, a string and not the primary itself.
                val fallback = if (s.has("fallback_url")) (s.str("fallback_url") ?: return null) else null
                if (fallback != null && (!isHttps(fallback) || fallback == url)) return null
                slots[slot] = ActivationPayload.SlotGrant(url, s.str("title"), s.long("expire_at"), fallback)
            }
        }

        return ActivationPayload(
            payloadId = payloadId,
            bundleId = bundleId,
            generation = generation,
            issuedAt = issuedAt,
            expiresAt = o.long("expires_at"),
            activation = activation,
            slots = slots,
            supportTelegram = o.obj("support")?.str("telegram"),
            offlineFirstConnect = o.obj("flags")?.get("offline_first_connect")?.let { runCatching { it.asBoolean }.getOrNull() } ?: false,
        )
    }

    private fun invalid(reason: ActivationResult.Reason, detail: String? = null) = ActivationResult.Invalid(reason, detail)

    companion object {
        internal fun b64url(s: String): ByteArray? = runCatching {
            var t = s.replace('-', '+').replace('_', '/')
            while (t.length % 4 != 0) t += "="
            Base64.decode(t)
        }.getOrNull()

        private fun isHttps(url: String) = url.startsWith("https://")

        /** Strict JSON: no BOM, no lenient syntax, no duplicate keys, nothing after the value (#9). */
        internal fun parseObject(bytes: ByteArray): JsonObject? = runCatching {
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) return null
            val reader = JsonReader(StringReader(String(bytes, Charsets.UTF_8))).apply { strictness = Strictness.STRICT }
            val value = readStrict(reader)
            if (reader.peek() != JsonToken.END_DOCUMENT) return null
            value.takeIf { it.isJsonObject }?.asJsonObject
        }.getOrNull()

        private fun readStrict(r: JsonReader): JsonElement = when (r.peek()) {
            JsonToken.BEGIN_OBJECT -> JsonObject().also { o ->
                r.beginObject()
                while (r.hasNext()) {
                    val name = r.nextName()
                    require(!o.has(name)) { "duplicate key" }
                    o.add(name, readStrict(r))
                }
                r.endObject()
            }
            JsonToken.BEGIN_ARRAY -> JsonArray().also { a ->
                r.beginArray()
                while (r.hasNext()) a.add(readStrict(r))
                r.endArray()
            }
            JsonToken.STRING -> JsonPrimitive(r.nextString())
            JsonToken.NUMBER -> JsonPrimitive(LazilyParsedNumber(r.nextString()))
            JsonToken.BOOLEAN -> JsonPrimitive(r.nextBoolean())
            JsonToken.NULL -> JsonNull.INSTANCE.also { r.nextNull() }
            else -> throw IllegalArgumentException("unexpected token")
        }

        private fun JsonObject.prim(name: String): JsonElement? = get(name)?.takeIf { it.isJsonPrimitive }
        private fun JsonObject.str(name: String): String? = prim(name)?.takeIf { it.asJsonPrimitive.isString }?.asString
        private fun JsonObject.long(name: String): Long? =
            prim(name)?.takeIf { it.asJsonPrimitive.isNumber }?.let { runCatching { it.asLong }.getOrNull() }
        private fun JsonObject.int(name: String): Int? = long(name)?.toInt()
        private fun JsonObject.obj(name: String): JsonObject? = get(name)?.takeIf { it.isJsonObject }?.asJsonObject
    }
}
