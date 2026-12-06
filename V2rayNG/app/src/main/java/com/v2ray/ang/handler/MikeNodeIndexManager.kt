package com.v2ray.ang.handler

import com.google.gson.JsonParser
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.fmt.VlessFmt
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Imports the project's public schema-v3 VLESS index into a separate, opt-in group.
 * The feed is untrusted input: this class bounds its size, validates every URI with the app's
 * VLESS parser, rejects invalid TLS verification flags, and never connects to a node.
 */
object MikeNodeIndexManager {
    const val FEED_URL =
        "https://raw.githubusercontent.com/ujujkm337/mike-vpn-vless-index/main/vless_feed/public/nodes.json"
    const val GROUP_ID = "mike-vpn-public-index-v3"
    const val MAX_BACKUP_CANDIDATES = 16

    private const val SUPPORTED_SCHEMA_VERSION = 3
    private const val MAX_RESPONSE_BYTES = 5 * 1024 * 1024
    private const val MAX_NODES = 1_000
    private const val MAX_URI_LENGTH = 4_096
    private const val MAX_DISPLAY_NAME_LENGTH = 100

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            // Keep the feed origin fixed; do not follow a server-provided redirect elsewhere.
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    data class RefreshResult(
        val importedCount: Int,
        val rejectedCount: Int,
        val publishedCount: Int,
        val generatedAt: String,
    )

    internal data class ParsedIndex(
        val uris: List<String>,
        val rejectedCount: Int,
        val publishedCount: Int,
        val generatedAt: String,
    )

    /** Download, validate, and replace the contents of the dedicated index group. */
    fun refreshIndex(groupName: String): RefreshResult {
        val parsed = parseManifest(downloadManifest())
        if (parsed.uris.isEmpty()) {
            throw IOException("The public index contains no usable VLESS nodes")
        }

        // This is a local profile group, not a normal subscription URL. Disabled + empty URL
        // prevents the upstream subscription updater from treating JSON as a Base64 VLESS list.
        MmkvManager.encodeSubscription(
            GROUP_ID,
            SubscriptionItem(
                remarks = groupName,
                url = "",
                enabled = false,
                autoUpdate = false,
            ),
        )

        val importedCount = AngConfigManager.importBatchConfig(
            parsed.uris.joinToString(separator = "\n"),
            GROUP_ID,
            append = false,
        ).first
        if (importedCount <= 0) {
            throw IOException("The index was downloaded, but no VLESS profiles could be stored")
        }

        return RefreshResult(
            importedCount = importedCount,
            rejectedCount = parsed.rejectedCount + (parsed.uris.size - importedCount).coerceAtLeast(0),
            publishedCount = parsed.publishedCount,
            generatedAt = parsed.generatedAt,
        )
    }

    /** Selects a bounded, deterministic set of candidates for on-device full-tunnel probes. */
    internal fun selectBackupCandidates(
        groupGuids: List<String>,
        currentGuid: String?,
        limit: Int = MAX_BACKUP_CANDIDATES,
    ): List<String> {
        if (limit <= 0) return emptyList()
        return groupGuids.asSequence()
            .filter { it.isNotBlank() && it != currentGuid }
            .distinct()
            .take(limit)
            .toList()
    }

    /** Pure parser kept internal so schema validation can be covered by JVM unit tests. */
    internal fun parseManifest(json: String): ParsedIndex {
        val rootElement = runCatching { JsonParser.parseString(json) }
            .getOrElse { throw IOException("The public index is not valid JSON", it) }
        if (!rootElement.isJsonObject) throw IOException("The public index must be a JSON object")

        val root = rootElement.asJsonObject
        val schemaVersion = root.get("schema_version")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.asInt
            ?: throw IOException("The public index has no numeric schema_version")
        if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw IOException("Unsupported public index schema version: $schemaVersion")
        }

        val nodesElement = root.get("nodes")
        if (nodesElement == null || !nodesElement.isJsonArray) {
            throw IOException("The public index has no nodes array")
        }
        val nodes = nodesElement.asJsonArray
        if (nodes.size() > MAX_NODES) {
            throw IOException("The public index exceeds the $MAX_NODES-node safety limit")
        }

        val uris = ArrayList<String>(nodes.size())
        val seen = HashSet<String>(nodes.size())
        var rejected = 0

        nodes.forEach { element ->
            val accepted = runCatching {
                if (!element.isJsonObject) return@runCatching null
                val node = element.asJsonObject
                val rawUri = node.stringValue("uri")?.trim().orEmpty()
                if (rawUri.length !in 1..MAX_URI_LENGTH ||
                    !rawUri.startsWith("vless://", ignoreCase = true)
                ) return@runCatching null

                val displayUri = withManifestName(rawUri, node.stringValue("name"))
                val profile = runCatching { VlessFmt.parse(displayUri) }.getOrNull()
                    ?: return@runCatching null
                val port = profile.serverPort?.toIntOrNull()
                if (profile.configType != EConfigType.VLESS ||
                    profile.server.isNullOrBlank() ||
                    profile.password.isNullOrBlank() ||
                    port == null || port !in 1..65_535 ||
                    profile.insecure == true
                ) return@runCatching null

                val identity = listOf(
                    profile.server.orEmpty().lowercase(Locale.ROOT),
                    port.toString(),
                    profile.password.orEmpty().lowercase(Locale.ROOT),
                ).joinToString("|")
                if (!seen.add(identity)) return@runCatching null
                displayUri
            }.getOrNull()

            if (accepted == null) rejected++ else uris += accepted
        }

        return ParsedIndex(
            uris = uris,
            rejectedCount = rejected,
            publishedCount = nodes.size(),
            generatedAt = root.stringValue("generated_at").orEmpty(),
        )
    }

    private fun downloadManifest(): String {
        val request = Request.Builder()
            .url(FEED_URL)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "MikeVPN-Prototype/2.3.16")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Public index request failed with HTTP ${response.code}")
            }
            val body = response.body
            if (body.contentLength() > MAX_RESPONSE_BYTES) {
                throw IOException("Public index response exceeds the size limit")
            }

            val output = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > MAX_RESPONSE_BYTES) {
                        throw IOException("Public index response exceeds the size limit")
                    }
                    output.write(buffer, 0, count)
                }
            }
            return output.toString(StandardCharsets.UTF_8.name())
        }
    }

    private fun withManifestName(uri: String, rawName: String?): String {
        val safeName = rawName.orEmpty()
            .replace(Regex("[\\p{Cc}\\p{Cf}]+"), " ")
            .trim()
            .take(MAX_DISPLAY_NAME_LENGTH)
        if (safeName.isBlank()) return uri

        val encodedName = URLEncoder.encode(safeName, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        return "${uri.substringBefore('#')}#$encodedName"
    }

    private fun com.google.gson.JsonObject.stringValue(name: String): String? =
        get(name)
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString
}
