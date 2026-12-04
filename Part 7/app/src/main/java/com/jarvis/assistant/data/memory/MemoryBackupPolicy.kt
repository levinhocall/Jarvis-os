package com.jarvis.assistant.data.memory

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.Writer
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** User-directed backups must stay in on-device document providers. */
object MemoryBackupPolicy {
    const val MAX_BYTES = 5_000_000
    const val MAX_RECORDS = 10_000
    private val privateDerivedFields = setOf(
        "id", "syncId", "lastSyncedAt", "embeddingJson", "embeddingModel", "embeddingDimension",
    )

    internal fun exportField(name: String): Boolean = name !in privateDerivedFields
    internal fun notExpired(expiryMs: Long?, now: Long): Boolean = expiryMs == null || expiryMs > now

    fun isOnDeviceDocument(scheme: String?, authority: String?): Boolean =
        scheme == "content" && authority in setOf(
            "com.android.externalstorage.documents", "com.android.providers.downloads.documents"
        )

    /** Stop export at the same byte limit used by import, without constructing oversized JSON. */
    internal fun writeBoundedJson(limitBytes: Int = MAX_BYTES, write: (Writer) -> Unit): String {
        require(limitBytes in 1..MAX_BYTES)
        val bytes = ByteArrayOutputStream()
        val bounded = object : OutputStream() {
            override fun write(value: Int) {
                require(bytes.size() < limitBytes) { "Memory backup exceeds the import size limit." }
                bytes.write(value)
            }

            override fun write(data: ByteArray, offset: Int, count: Int) {
                require(count <= limitBytes - bytes.size()) { "Memory backup exceeds the import size limit." }
                bytes.write(data, offset, count)
            }
        }
        bounded.writer(Charsets.UTF_8).use(write)
        return bytes.toString(Charsets.UTF_8.name())
    }

    fun readBoundedJson(input: InputStream, limitBytes: Int = MAX_BYTES): String {
        require(limitBytes > 0)
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size().toLong() + count <= limitBytes) { "Memory backup is too large." }
            output.write(buffer, 0, count)
        }
        return Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(output.toByteArray()))
            .toString()
            .removePrefix("\uFEFF")
    }
}
