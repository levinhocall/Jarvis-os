package com.jarvis.assistant.util

import java.io.InputStream
import java.security.MessageDigest

/** Stream-only integrity measurement; never unpacks, loads, installs, or uploads the artifact. */
internal object ArtifactChecksum {
    const val MAX_BYTES = 512L * 1024L * 1024L
    private const val HEX = "0123456789abcdef"

    data class Result(val sha256: String, val bytes: Long)

    fun measure(input: InputStream, limit: Long = MAX_BYTES, checkpoint: () -> Unit = {}): Result {
        require(limit in 1..MAX_BYTES)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            checkpoint()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) {
                val next = input.read()
                if (next < 0) break
                require(++total <= limit) { "Artifact exceeds size limit" }
                digest.update(next.toByte())
            } else {
                total += count
                require(total <= limit) { "Artifact exceeds size limit" }
                digest.update(buffer, 0, count)
            }
        }
        val hex = buildString(64) {
            digest.digest().forEach { byte ->
                val normalized = byte.toInt() and 255
                append(HEX[normalized ushr 4])
                append(HEX[normalized and 15])
            }
        }
        return Result(hex, total)
    }
}
