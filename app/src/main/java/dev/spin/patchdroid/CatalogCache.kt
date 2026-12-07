package dev.spin.patchdroid

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CachedPage<T>(
    val page: CatalogPage<T>,
    val savedAt: Long,
)

/**
 * Small persistent cache for catalog reads. The API is frequently slow or
 * returning 503, and the UI should not throw away a usable list just because
 * the user changed tabs or the network blinked.
 */
class CatalogCache(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("catalog_cache", Context.MODE_PRIVATE)

    fun apps(query: String): CachedPage<CatalogApp>? = read(key("apps", query)) { root ->
        val arr = root.optJSONArray("items") ?: JSONArray()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            CatalogApp(
                pkg = o.optString("pkg"),
                name = o.optString("name"),
                patchCount = o.optInt("patchCount"),
                bundleCount = o.optInt("bundleCount"),
                iconUrl = o.optString("iconUrl"),
            )
        }
    }

    fun saveApps(query: String, page: CatalogPage<CatalogApp>) = write(key("apps", query), page) { app ->
        JSONObject()
            .put("pkg", app.pkg)
            .put("name", app.name)
            .put("patchCount", app.patchCount)
            .put("bundleCount", app.bundleCount)
            .put("iconUrl", app.iconUrl)
    }

    fun bundles(query: String, packageName: String?): CachedPage<Bundle>? =
        read(key("bundles", query, packageName)) { root ->
            val arr = root.optJSONArray("items") ?: JSONArray()
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Bundle(
                    id = o.optString("id"),
                    source = o.optString("source"),
                    version = o.optString("version"),
                    format = o.optString("format"),
                    patches = o.optInt("patches"),
                    created = o.optString("created"),
                    iconUrl = o.optString("iconUrl"),
                    sourceUrl = o.optString("sourceUrl"),
                    isLatest = o.optBoolean("isLatest"),
                )
            }
        }

    fun saveBundles(query: String, packageName: String?, page: CatalogPage<Bundle>) =
        write(key("bundles", query, packageName), page) { bundle ->
            JSONObject()
                .put("id", bundle.id)
                .put("source", bundle.source)
                .put("version", bundle.version)
                .put("format", bundle.format)
                .put("patches", bundle.patches)
                .put("created", bundle.created)
                .put("iconUrl", bundle.iconUrl)
                .put("sourceUrl", bundle.sourceUrl)
                .put("isLatest", bundle.isLatest)
        }

    fun patches(query: String): CachedPage<Patch>? = read(key("patches", query)) { root ->
        val arr = root.optJSONArray("items") ?: JSONArray()
        (0 until arr.length()).map { i -> decodePatch(arr.getJSONObject(i)) }
    }

    fun savePatches(query: String, page: CatalogPage<Patch>) = write(key("patches", query), page) { patch ->
        JSONObject()
            .put("name", patch.name)
            .put("app", patch.app)
            .put("pkg", patch.pkg)
            .put("versions", patch.versions)
            .put("description", patch.description)
            .put("bundleId", patch.bundleId)
    }

    fun detail(bundleId: String, packageName: String?): CachedPage<Patch>? =
        read(key("detail", bundleId, packageName)) { root ->
            val arr = root.optJSONArray("items") ?: JSONArray()
            (0 until arr.length()).map { i -> decodePatch(arr.getJSONObject(i)) }
        }

    fun saveDetail(bundleId: String, packageName: String?, page: CatalogPage<Patch>) =
        write(key("detail", bundleId, packageName), page) { patch ->
            JSONObject()
                .put("name", patch.name)
                .put("app", patch.app)
                .put("pkg", patch.pkg)
                .put("versions", patch.versions)
                .put("description", patch.description)
                .put("bundleId", patch.bundleId)
        }

    fun isFresh(savedAt: Long): Boolean =
        System.currentTimeMillis() - savedAt < TTL_MS

    private fun decodePatch(o: JSONObject): Patch = Patch(
        name = o.optString("name"),
        app = o.optString("app"),
        pkg = o.optString("pkg"),
        versions = o.optString("versions"),
        description = o.optString("description"),
        bundleId = o.optString("bundleId"),
    )

    private fun <T> read(
        cacheKey: String,
        decode: (JSONObject) -> List<T>,
    ): CachedPage<T>? {
        val raw = prefs.getString(cacheKey, null) ?: return null
        return try {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("items") ?: return null
            CachedPage(
                page = CatalogPage(decode(root), root.optInt("total", arr.length())),
                savedAt = root.optLong("savedAt"),
            )
        } catch (_: Exception) {
            prefs.edit().remove(cacheKey).apply()
            null
        }
    }

    private fun <T> write(
        cacheKey: String,
        page: CatalogPage<T>,
        encode: (T) -> JSONObject,
    ) {
        val items = JSONArray()
        page.items.forEach { items.put(encode(it)) }
        val root = JSONObject()
            .put("savedAt", System.currentTimeMillis())
            .put("total", page.total)
            .put("items", items)
        prefs.edit().putString(cacheKey, root.toString()).apply()
    }

    private fun key(prefix: String, query: String, packageName: String? = null): String =
        "v2:${prefix}:${query.trim().lowercase()}:${packageName?.trim()?.lowercase().orEmpty()}"

    companion object {
        const val TTL_MS = 6L * 60L * 60L * 1000L
    }
}