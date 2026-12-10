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

/**
 * Page size for every paginated call: fetch and fetchMore must agree. Larger
 * pages mean fewer round trips for the same rows; the list only composes what
 * is visible, so a big page costs a little JSON, not a little speed.
 */
const val PAGE_SIZE = 100

/** Hard stop for a single bundle: 40 pages, 4,000 patches. */
private const val MAX_PATCH_PAGES = 40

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
            // Short: a stalled retry is what made the list feel slow. Two
            // quick tries still ride out a transient 503.
            delay(250L * (attempt + 1))
        }
        throw last ?: IOException("HTTP 503")
    }

    private suspend fun generation(): String = withContext(Dispatchers.IO) {
        generation ?: get("/health").getString("generation").also { generation = it }
    }

    suspend fun search(
        query: String,
        packageName: String? = null,
        offset: Int = 0,
        limit: Int = PAGE_SIZE,
    ): CatalogPage<Bundle> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val pkg = packageName?.takeIf { it.isNotBlank() }
            ?.let { "&package=" + URLEncoder.encode(it, "UTF-8") }
            .orEmpty()
        val root = get("/bundles?q=$q$pkg&limit=$limit&offset=$offset&sort=created_at&order=desc")
        val arr = root.optJSONArray("data") ?: return@withContext CatalogPage(emptyList(), 0)
        val items = (0 until arr.length()).map { i -> parseBundle(arr.getJSONObject(i)) }
        CatalogPage(items, root.optInt("total", items.size))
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

    suspend fun apps(query: String, offset: Int = 0, limit: Int = PAGE_SIZE): CatalogPage<CatalogApp> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val root = get("/apps?q=$q&channel=latest&limit=$limit&sort=patch_count&order=desc&offset=$offset")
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
        val pkg = packageName?.takeIf { it.isNotBlank() }
            ?.let { "&package=" + URLEncoder.encode(it, "UTF-8") }
            .orEmpty()
        val out = mutableListOf<Patch>()
        var cursor: String? = null
        // Page until the registry stops handing out a cursor. The old fixed
        // eight pages silently cut a 2,337-patch bundle at 800 rows.
        var pages = 0
        while (pages < MAX_PATCH_PAGES) {
            pages += 1
            val page = cursor?.let { "&page_cursor=" + URLEncoder.encode(it, "UTF-8") } ?: ""
            val root = patchesPage(bundleId, pkg, page)
            val rows = root.optJSONArray("rows") ?: break
            if (rows.length() == 0) break
            out += parsePatches(rows)
            cursor = if (root.isNull("next_cursor")) null else root.optString("next_cursor")
            if (cursor == null) break
        }
        out
    }

    /**
     * One patch page. A 503 almost always means the generation token rotated,
     * so drop it once, ask /health for the new one and try exactly once more.
     * Without this a rotation left every bundle failing until the app restarted.
     */
    private suspend fun patchesPage(bundleId: String, pkg: String, cursor: String): JSONObject {
        val path = { gen: String ->
            "/catalog/patches?bundle_id=$bundleId&generation=$gen&limit=100&compact=true$pkg$cursor"
        }
        return try {
            get(path(generation()))
        } catch (e: IOException) {
            if (!e.message.orEmpty().startsWith("HTTP 5")) throw e
            generation = null
            get(path(generation()))
        }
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