package com.jarvis.assistant.data.memory

import org.junit.Assert.*
import org.junit.Test

class MemoryBackupPolicyTest {
    @Test fun `backups accept only local storage providers`() {
        assertTrue(MemoryBackupPolicy.isOnDeviceDocument("content", "com.android.externalstorage.documents"))
        assertTrue(MemoryBackupPolicy.isOnDeviceDocument("content", "com.android.providers.downloads.documents"))
        assertFalse(MemoryBackupPolicy.isOnDeviceDocument("content", "com.google.android.apps.docs.storage"))
        assertFalse(MemoryBackupPolicy.isOnDeviceDocument("https", "com.android.providers.downloads.documents"))
        assertFalse(MemoryBackupPolicy.isOnDeviceDocument(null, null))
    }
    @Test fun `bounded reader preserves valid UTF8`() {
        val json = "[{\"value\":\"नमस्ते\"}]"
        assertEquals(json, MemoryBackupPolicy.readBoundedJson(json.byteInputStream()))
    }
    @Test(expected = IllegalArgumentException::class)
    fun `oversized backup is rejected before parsing`() {
        MemoryBackupPolicy.readBoundedJson(ByteArray(17).inputStream(), limitBytes = 16)
    }

    @Test fun `valid UTF8 with a byte order mark imports cleanly`() {
        assertEquals("[]", MemoryBackupPolicy.readBoundedJson("\uFEFF[]".byteInputStream()))
    }

    @Test(expected = java.nio.charset.CharacterCodingException::class)
    fun `invalid encoding fails without substituting characters`() {
        MemoryBackupPolicy.readBoundedJson(byteArrayOf(0xC3.toByte(), 0x28).inputStream())
    }

    @Test fun `expired and derived records stay outside the backup`() {
        assertFalse(MemoryBackupPolicy.notExpired(5L, 5L))
        assertTrue(MemoryBackupPolicy.notExpired(6L, 5L))
        assertTrue(MemoryBackupPolicy.notExpired(null, 5L))
        assertFalse(MemoryBackupPolicy.exportField("syncId"))
        assertFalse(MemoryBackupPolicy.exportField("embeddingJson"))
        assertTrue(MemoryBackupPolicy.exportField("value"))
    }

    @Test fun `export applies byte count not character count`() {
        assertEquals("é", MemoryBackupPolicy.writeBoundedJson(2) { it.write("é") })
        assertThrows(IllegalArgumentException::class.java) {
            MemoryBackupPolicy.writeBoundedJson(1) { it.write("é") }
        }
    }
}
