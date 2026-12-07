package dev.spin.patchdroid

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Bundle(
    val id: String,
    val source: String,
    val version: String,
    val format: String,
    val patches: Int,
    val created: String,
    val iconUrl: String = "",
    val sourceUrl: String = "",
    val isLatest: Boolean = false,
)

data class Patch(
    val name: String,
    val app: String,
    val pkg: String,
    val versions: String,
    val description: String,
    val bundleId: String = "",
)

data class CatalogApp(
    val pkg: String,
    val name: String,
    val patchCount: Int,
    val bundleCount: Int,
    val iconUrl: String,
)

data class CatalogPage<T>(
    val items: List<T>,
    val total: Int = items.size,
)

object Catalog {
    private const val BASE = "https://patch-bundles.api.jmancentral.com"

    private var generation: String? = null

    /**
     * The registry answers 503 while its upstream cache refreshes, which is
     * often enough that one failed request used to leave the whole UI empty.
     * Retry 5xx and connection failures a couple of times before surfacing it.
     */
    private suspend fun get(path: String): JSONObject = withContext(Dispatchers.IO) {
        var last: Exception? = null
        for (attempt in 0 until 3) {
            val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "patchdroid/0.2")
            }
            var retryable = true
            try {
                val code = conn.responseCode
                val text = (if (code < 400) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
                if (code >= 400) {
                    retryable = code >= 500
                    throw IOException("HTTP $code")
                }
                return@withContext JSONObject(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (!retryable || attempt == 2) throw e
            } finally {
                conn.disconnect()
            }
            delay(700L * (attempt + 1))
        }
        throw last ?: IOException("HTTP 503")
    }

    private suspend fun generation(): String = withContext(Dispatchers.IO) {
        generation ?: get("/health").getString("generation").also { generation = it }
    }

    suspend fun search(query: String, packageName: String? = null): CatalogPage<Bundle> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val pkg = packageName?.takeIf { it.isNotBlank() }
            ?.let { "&package=" + URLEncoder.encode(it, "UTF-8") }
            .orEmpty()
        val root = get("/bundles?q=$q$pkg&limit=100&sort=created_at&order=desc")
        val arr = root.optJSONArray("data") ?: return@withContext CatalogPage(emptyList(), 0)
        val items = (0 until arr.length()).map { i -> parseBundle(arr.getJSONObject(i)) }
        CatalogPage(items, root.optInt("total", items.size))
    }

    suspend fun bundle(id: String): Bundle? = withContext(Dispatchers.IO) {
        try {
            parseBundle(get("/bundles/" + URLEncoder.encode(id, "UTF-8")))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun parseBundle(o: JSONObject): Bundle {
        val source = o.optJSONObject("source")
        val meta = source?.optJSONObject("source_metadatum")
        val alias = source?.optJSONArray("aliases")?.optString(0).orEmpty()
        val fallback = listOf(
            source?.optString("namespace").orEmpty(),
            source?.optString("repo").orEmpty(),
        ).filter { it.isNotBlank() }.joinToString("/")
        return Bundle(
            id = o.optString("id"),
            source = alias.ifBlank { fallback }.ifBlank { o.optString("source_id") },
            version = o.optString("version"),
            format = o.optString("bundle_type"),
            patches = o.optInt("patch_count"),
            created = o.optString("created_at").take(10),
            iconUrl = o.optString("icon_url").ifBlank {
                meta?.optString("bundle_icon_url").orEmpty().ifBlank {
                    meta?.optString("owner_avatar_url").orEmpty()
                }
            },
            sourceUrl = source?.optString("url").orEmpty(),
            isLatest = o.optBoolean("is_latest", false),
        )
    }

    suspend fun apps(query: String, offset: Int = 0): CatalogPage<CatalogApp> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val root = get("/apps?q=$q&channel=latest&limit=100&sort=patch_count&order=desc&offset=$offset")
        val arr = root.optJSONArray("data") ?: return@withContext CatalogPage(emptyList(), 0)
        val items = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            CatalogApp(
                pkg = o.optString("package_name"),
                name = o.optString("app_name").ifEmpty { o.optString("package_name") },
                patchCount = o.optInt("patch_count"),
                bundleCount = o.optInt("bundle_count"),
                iconUrl = o.optString("icon_url"),
            )
        }
        CatalogPage(items, root.optInt("total", items.size))
    }

    suspend fun patches(bundleId: String, packageName: String? = null): List<Patch> = withContext(Dispatchers.IO) {
        val gen = generation()
        val pkg = packageName?.takeIf { it.isNotBlank() }
            ?.let { "&package=" + URLEncoder.encode(it, "UTF-8") }
            .orEmpty()
        val out = mutableListOf<Patch>()
        var cursor: String? = null
        repeat(8) {
            val page = cursor?.let { "&page_cursor=$it" } ?: ""
            val root = get("/catalog/patches?bundle_id=$bundleId&generation=$gen&limit=100&compact=true$pkg$page")
            val rows = root.optJSONArray("rows") ?: return@withContext out
            if (rows.length() == 0) return@withContext out
            out += parsePatches(rows)
            cursor = if (root.isNull("next_cursor")) null else root.optString("next_cursor")
            if (cursor == null) return@withContext out
        }
        out
    }

    // All patches across bundles, for the "All patches" tab.
    // The /patches shape is read defensively because it has not been verified
    // against a live response.
    suspend fun allPatches(query: String): CatalogPage<Patch> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val root = get("/patches?q=$q&limit=100")
        val arr = root.optJSONArray("data") ?: root.optJSONArray("rows")
            ?: return@withContext CatalogPage(emptyList(), 0)
        val items = parsePatches(arr)
        CatalogPage(items, root.optInt("total", items.size))
    }

    private fun parsePatches(rows: JSONArray): List<Patch> = (0 until rows.length()).map { i ->
        val o = rows.getJSONObject(i)
        val pkg = o.optJSONArray("compatiblePackages")?.let { p ->
            if (p.length() == 0) null else p.getJSONObject(0)
        }
        val versions = pkg?.optJSONArray("versions")
        val first = versions?.let { v ->
            when {
                v.length() == 0 -> "all"
                v.length() == 1 -> v.optString(0)
                else -> v.optString(0) + ", " + v.optString(1)
            }
        } ?: "all"
        Patch(
            name = o.optString("name").ifEmpty { "(unnamed)" },
            app = pkg?.optString("app_name").orEmpty(),
            pkg = pkg?.optString("name").orEmpty(),
            versions = first,
            description = o.optString("description"),
            bundleId = o.optString("bundle_id"),
        )
    }
}