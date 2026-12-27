package com.stonx.wasl.net

import java.util.Base64

/**
 * What a friend needs to reach me: my key, and a secret that lets them in without asking.
 * [relay] says where to look first; without it, or when it is old, iroh looks the key up.
 */
data class Invite(val id: String, val token: String, val name: String, val relay: String? = null) {
    private fun payload(): String {
        val b64 = Base64.getUrlEncoder().withoutPadding()
        return b64.encodeToString(id.hexBytes() + token.hexBytes()) + "." + b64.encodeToString(name.toByteArray()) +
            relay?.let { "." + b64.encodeToString(it.toByteArray()) }.orEmpty()
    }

    /** The part after # never leaves the phone that opens the page. */
    fun link() = "$PAGE#${payload()}"

    companion object {
        const val PAGE = "https://mustafa-stonx.github.io/wasl/"
        private const val ID_BYTES = 32
        private const val TOKEN_BYTES = 8

        /** Accepts the web link, the wasl:// link, or a whole message that contains one of them. */
        fun parse(text: String): Invite? = runCatching {
            val payload = Regex("""(?:wasl/?#|wasl://add/)([A-Za-z0-9_-]+)\.([A-Za-z0-9_-]*)(?:\.([A-Za-z0-9_-]+))?""").find(text) ?: return null
            val key = Base64.getUrlDecoder().decode(payload.groupValues[1])
            if (key.size != ID_BYTES + TOKEN_BYTES) return null
            Invite(
                key.copyOfRange(0, ID_BYTES).hex(), key.copyOfRange(ID_BYTES, key.size).hex(),
                cleanName(String(Base64.getUrlDecoder().decode(payload.groupValues[2]))),
                String(Base64.getUrlDecoder().decode(payload.groupValues[3])).takeIf { it.startsWith("https://") },
            )
        }.getOrNull()
    }
}

/** Names come from other phones: one short line, nothing invisible. */
fun cleanName(raw: String) = raw.filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }.trim().take(30).ifEmpty { "صاحبك" }

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
fun String.hexBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
