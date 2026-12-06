package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class MikeNodeIndexManagerTest {
    @Test
    fun parsesSchemaV3AndKeepsOnlyValidUniqueVlessUris() {
        val json = """
            {
              "schema_version": 3,
              "generated_at": "2026-12-05T00:00:00Z",
              "nodes": [
                {
                  "name": "Primary node",
                  "uri": "vless://11111111-1111-1111-1111-111111111111@example.com:443?type=tcp&security=tls&sni=example.com#old-name"
                },
                {
                  "name": "Duplicate with a different label",
                  "uri": "vless://11111111-1111-1111-1111-111111111111@example.com:443?type=tcp&security=tls&sni=example.com#duplicate"
                },
                {
                  "name": "Do not trust invalid TLS",
                  "uri": "vless://22222222-2222-2222-2222-222222222222@bad.example:443?type=tcp&security=tls&insecure=1#unsafe"
                },
                {
                  "name": "Not VLESS",
                  "uri": "https://example.com/nodes"
                },
                {
                  "name": "Malformed VLESS",
                  "uri": "vless://not-a-uuid-without-a-port"
                }
              ]
            }
        """.trimIndent()

        val parsed = MikeNodeIndexManager.parseManifest(json)

        assertEquals(1, parsed.uris.size)
        assertTrue(parsed.uris.single().endsWith("#Primary%20node"))
        assertEquals(4, parsed.rejectedCount)
        assertEquals(5, parsed.publishedCount)
        assertEquals("2026-12-05T00:00:00Z", parsed.generatedAt)
    }

    @Test
    fun rejectsUnsupportedSchemaInsteadOfReplacingStoredProfiles() {
        val error = assertThrows(IOException::class.java) {
            MikeNodeIndexManager.parseManifest(
                """{"schema_version":2,"nodes":[]}"""
            )
        }
        assertTrue(error.message.orEmpty().contains("Unsupported"))
    }

    @Test
    fun rejectsOversizedNodeArrays() {
        val nodes = (0..1_000).joinToString(",") { "{}" }
        val error = assertThrows(IOException::class.java) {
            MikeNodeIndexManager.parseManifest(
                """{"schema_version":3,"nodes":[$nodes]}"""
            )
        }
        assertTrue(error.message.orEmpty().contains("safety limit"))
    }

    @Test
    fun backupCandidateSelectionExcludesCurrentAndHonorsLimit() {
        val selected = MikeNodeIndexManager.selectBackupCandidates(
            groupGuids = listOf("current", "a", "b", "a", "c", "d"),
            currentGuid = "current",
            limit = 2,
        )

        assertEquals(listOf("a", "b"), selected)
        assertTrue(MikeNodeIndexManager.selectBackupCandidates(listOf("current"), "current").isEmpty())
    }
}
