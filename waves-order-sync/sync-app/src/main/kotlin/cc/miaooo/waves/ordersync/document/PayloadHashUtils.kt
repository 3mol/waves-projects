package cc.miaooo.waves.ordersync.document

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object PayloadHashUtils {
    fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(StandardCharsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format("%02x", b))
            }
        }
    }
}
