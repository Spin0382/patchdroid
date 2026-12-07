package dev.spin.patchdroid

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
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
)

data class Patch(
    val name: String,
    val app: String,
    val pkg: String,
    val versions: String,
    val description: String,
)

data class CatalogApp(
    val pkg: String,
    val name: String,
    val patchCount: Int,
    val bundleCount: Int,
)

object Catalog {
    private const val BASE = "https://patch-bundles.api.jmancentral.com"

    private var generation: String? = null

    private fun get(path: String): JSONObject {
        val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "patchdroid/0.1")
        }
        try {
            val code = conn.responseCode
            val text = (if (code < 400) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code >= 400) error("HTTP $code")
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun generation(): String = withContext(Dispatchers.IO) {
        generation ?: get("/health").getString("generation").also { generation = it }
    }

    suspend fun search(query: String): List<Bundle> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val root = get("/bundles?q=$q&limit=100&sort=created_at&order=desc")
        val arr = root.optJSONArray("data") ?: return@withContext emptyList()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Bundle(
                id = o.optString("id"),
                source = o.optJSONObject("source")?.optJSONArray("aliases")?.optString(0)
                    ?: o.optString("source_id"),
                version = o.optString("version"),
                format = o.optString("bundle_type"),
                patches = o.optInt("patch_count"),
                created = o.optString("created_at").take(10),
            )
        }
    }

    suspend fun apps(query: String): List<CatalogApp> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val root = get("/apps?q=$q&channel=latest&limit=100&sort=patch_count&order=desc")
        val arr = root.optJSONArray("data") ?: return@withContext emptyList()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            CatalogApp(
                pkg = o.optString("package_name"),
                name = o.optString("app_name").ifEmpty { o.optString("package_name") },
                patchCount = o.optInt("patch_count"),
                bundleCount = o.optInt("bundle_count"),
            )
        }
    }

    suspend fun patches(bundleId: String): List<Patch> = withContext(Dispatchers.IO) {
        val gen = generation()
        val out = mutableListOf<Patch>()
        var cursor: String? = null
        repeat(8) {
            val page = cursor?.let { "&page_cursor=$it" } ?: ""
            val root = get("/catalog/patches?bundle_id=$bundleId&generation=$gen&limit=100&compact=true$page")
            val rows = root.optJSONArray("rows") ?: return@withContext out
            out += parsePatches(rows)
            cursor = if (root.isNull("next_cursor")) null else root.optString("next_cursor")
            if (cursor == null) return@withContext out
        }
        out
    }

    // All patches across bundles, for the "All Patches" tab.
    // Uses the same endpoint without bundle_id filter; the /patches shape is
    // read defensively because it has not been verified against a live response.
    suspend fun allPatches(query: String): List<Patch> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val root = get("/patches?q=$q&limit=100")
        val arr = root.optJSONArray("data") ?: root.optJSONArray("rows") ?: return@withContext emptyList()
        parsePatches(arr)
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
        )
    }
}
