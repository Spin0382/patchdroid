@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.spin.patchdroid

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle as AndroidBundle
import android.util.LruCache
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: AndroidBundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PatchDroidTheme { App() } }
    }
}

private val FORMATS = listOf("ReVanced", "Morphe", "Reseam")
private val PageMaxWidth = 880.dp
private val DetailBreakpoint = 720.dp
private val SegmentGap = 2.dp
private val AppIconCache = object : LruCache<String, ImageBitmap>(48) {}

private enum class Tab(val label: String, val icon: ImageVector) {
    Apps("Apps", Icons.Filled.Home),
    Bundles("Bundles", Icons.AutoMirrored.Filled.List),
    AllPatches("All patches", Icons.Filled.Build),
}

private enum class StateTone { Neutral, Error }

private sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Failed(val reason: String) : Loadable<Nothing>
    data class Ready<T>(val page: CatalogPage<T>) : Loadable<T>
}

private data class EmptyPanel(
    val icon: ImageVector,
    val title: String,
    val message: String,
    val actionLabel: String,
    val action: () -> Unit,
)

@Composable
private fun App() {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var appliedQuery by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(Tab.Apps) }
    var searchActive by remember { mutableStateOf(false) }
    var packageFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var packageLabel by rememberSaveable { mutableStateOf<String?>(null) }
    var formats by remember { mutableStateOf(setOf<String>()) }
    var open by remember { mutableStateOf<Bundle?>(null) }
    var detailPackage by remember { mutableStateOf<String?>(null) }
    var appsState by remember { mutableStateOf<Loadable<CatalogApp>>(Loadable.Loading) }
    var bundlesState by remember { mutableStateOf<Loadable<Bundle>>(Loadable.Loading) }
    var patchesState by remember { mutableStateOf<Loadable<Patch>>(Loadable.Loading) }
    var detailState by remember { mutableStateOf<Loadable<Patch>>(Loadable.Loading) }
    var searchGeneration by remember { mutableStateOf(0) }
    val searchJob = remember { mutableStateOf<Job?>(null) }
    val detailJob = remember { mutableStateOf<Job?>(null) }

    fun search(current: Tab = tab) {
        searchJob.value?.cancel()
        searchGeneration++
        val generation = searchGeneration
        val q = query
        val packageName = packageFilter
        appliedQuery = q
        if (current == Tab.Bundles) open = null
        when (current) {
            Tab.Apps -> appsState = Loadable.Loading
            Tab.Bundles -> bundlesState = Loadable.Loading
            Tab.AllPatches -> patchesState = Loadable.Loading
        }
        searchJob.value = scope.launch {
            try {
                when (current) {
                    Tab.Apps -> {
                        val page = Catalog.apps(q)
                        if (isActive && generation == searchGeneration) appsState = Loadable.Ready(page)
                    }
                    Tab.Bundles -> {
                        val page = Catalog.search(q, packageName)
                        if (isActive && generation == searchGeneration) bundlesState = Loadable.Ready(page)
                    }
                    Tab.AllPatches -> {
                        val page = Catalog.allPatches(q)
                        if (isActive && generation == searchGeneration) patchesState = Loadable.Ready(page)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive && generation == searchGeneration) {
                    val failed = Loadable.Failed(e.message ?: "unknown error")
                    when (current) {
                        Tab.Apps -> appsState = failed
                        Tab.Bundles -> bundlesState = failed
                        Tab.AllPatches -> patchesState = failed
                    }
                }
            }
        }
    }

    fun openBundle(bundle: Bundle, pkg: String? = packageFilter) {
        detailJob.value?.cancel()
        open = bundle
        detailPackage = pkg
        detailState = Loadable.Loading
        detailJob.value = scope.launch {
            try {
                val list = Catalog.patches(bundle.id, pkg)
                if (isActive && open?.id == bundle.id) {
                    detailState = Loadable.Ready(CatalogPage(list, list.size))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive && open?.id == bundle.id) {
                    detailState = Loadable.Failed(e.message ?: "unknown error")
                }
            }
        }
    }

    fun clearPackageFilter() {
        if (packageFilter == null && packageLabel == null) return
        packageFilter = null
        packageLabel = null
        search(Tab.Bundles)
    }

    fun clearBundleFilters() {
        val hadPackage = packageFilter != null
        packageFilter = null
        packageLabel = null
        formats = emptySet()
        if (hadPackage) search(Tab.Bundles)
    }

    fun clearQuery() {
        query = ""
        searchActive = false
        search()
    }

    fun selectTab(next: Tab) {
        if (next == tab) {
            if (next == Tab.Bundles && open != null) open = null
            return
        }
        tab = next
        open = null
        searchActive = false
        packageFilter = null
        packageLabel = null
        search(next)
    }

    fun openApp(app: CatalogApp) {
        packageFilter = app.pkg
        packageLabel = app.name
        formats = emptySet()
        query = ""
        searchActive = false
        tab = Tab.Bundles
        open = null
        search(Tab.Bundles)
    }

    BackHandler(enabled = tab == Tab.Bundles && open != null) { open = null }

    val bundlePage = when (val state = bundlesState) {
        is Loadable.Ready -> state.page
        else -> null
    }
    val visibleBundles = bundlePage?.items
        ?.filter { bundle -> formats.isEmpty() || formats.any { bundle.format.startsWith(it) } }
        .orEmpty()

    val subtitle = if (tab == Tab.Bundles && open != null) {
        val bundle = open!!
        "${bundle.source} · ${bundle.version}"
    } else {
        when (tab) {
            Tab.Apps -> appsStatus(appsState, appliedQuery)
            Tab.Bundles -> bundlesStatus(bundlesState, appliedQuery, packageLabel, formats, visibleBundles)
            Tab.AllPatches -> patchesStatus(patchesState, appliedQuery)
        }
    }

    val tabLoading = when (tab) {
        Tab.Apps -> appsState is Loadable.Loading
        Tab.Bundles -> bundlesState is Loadable.Loading
        Tab.AllPatches -> patchesState is Loadable.Loading
    }
    val refreshing = if (tab == Tab.Bundles && open != null) {
        detailState is Loadable.Loading
    } else {
        tabLoading
    }

    fun refresh() {
        val current = open
        if (tab == Tab.Bundles && current != null) openBundle(current, detailPackage) else search(tab)
    }

    Scaffold(
        topBar = {
            PageHeader(
                title = tab.label,
                subtitle = subtitle,
                refreshing = refreshing,
                onRefresh = { refresh() },
            )
        },
        bottomBar = {
            ShortNavigationBar {
                Tab.entries.forEach { item ->
                    ShortNavigationBarItem(
                        selected = tab == item,
                        onClick = { selectTab(item) },
                        icon = { Icon(item.icon, contentDescription = null) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { inner ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(inner)) {
            val wide = maxWidth >= DetailBreakpoint
            val compactDetail = tab == Tab.Bundles && open != null && !wide
            Column(Modifier.fillMaxSize()) {
                if (!compactDetail) {
                    SearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        onSearch = {
                            search()
                            searchActive = false
                        },
                        active = searchActive,
                        onActiveChange = { searchActive = it },
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        placeholder = { Text(searchHint(tab)) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { clearQuery() }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                    ) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
                            Text("Search the catalog", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Find apps, bundles or patches by name, package or keyword. Press search to update the list.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (tab == Tab.Bundles) {
                        BundleFilterRow(
                            packageLabel = packageLabel,
                            formats = formats,
                            onClearPackage = { clearPackageFilter() },
                            onToggleFormat = { format ->
                                formats = if (format in formats) formats - format else formats + format
                            },
                        )
                    }
                }

                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when (tab) {
                        Tab.Apps -> AppsPane(
                            state = appsState,
                            query = appliedQuery,
                            onRetry = { search(Tab.Apps) },
                            onClearQuery = { clearQuery() },
                            onOpenApp = { openApp(it) },
                        )
                        Tab.Bundles -> {
                            val selected = open
                            if (wide) {
                                Row(Modifier.fillMaxSize()) {
                                    BundlePane(
                                        state = bundlesState,
                                        visible = visibleBundles,
                                        appliedQuery = appliedQuery,
                                        packageLabel = packageLabel,
                                        formats = formats,
                                        selectedId = selected?.id,
                                        onRetry = { search(Tab.Bundles) },
                                        onClearFilters = { clearBundleFilters() },
                                        onClearQuery = { clearQuery() },
                                        onOpen = { openBundle(it) },
                                        modifier = Modifier.weight(0.42f),
                                    )
                                    VerticalDivider()
                                    PatchPane(
                                        bundle = selected,
                                        state = detailState,
                                        wide = true,
                                        onBack = { open = null },
                                        onRetry = { selected?.let { openBundle(it, detailPackage) } },
                                        modifier = Modifier.weight(0.58f),
                                    )
                                }
                            } else if (selected == null) {
                                BundlePane(
                                    state = bundlesState,
                                    visible = visibleBundles,
                                    appliedQuery = appliedQuery,
                                    packageLabel = packageLabel,
                                    formats = formats,
                                    selectedId = null,
                                    onRetry = { search(Tab.Bundles) },
                                    onClearFilters = { clearBundleFilters() },
                                    onClearQuery = { clearQuery() },
                                    onOpen = { openBundle(it) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                PatchPane(
                                    bundle = selected,
                                    state = detailState,
                                    wide = false,
                                    onBack = { open = null },
                                    onRetry = { openBundle(selected, detailPackage) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Tab.AllPatches -> PatchesPane(
                            state = patchesState,
                            query = appliedQuery,
                            onRetry = { search(Tab.AllPatches) },
                            onClearQuery = { clearQuery() },
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) { search(tab) }
}

private fun searchHint(tab: Tab): String = when (tab) {
    Tab.Apps -> "Search apps or packages"
    Tab.Bundles -> "Search bundles"
    Tab.AllPatches -> "Search patches"
}

private fun appsStatus(state: Loadable<CatalogApp>, query: String): String = when (state) {
    Loadable.Loading -> "Contacting catalog…"
    is Loadable.Failed -> "Catalog unavailable"
    is Loadable.Ready -> {
        val page = state.page
        val suffix = if (query.isBlank()) "" else " for “$query”"
        when {
            page.total == 0 && query.isBlank() -> "No apps in the catalog"
            page.total == 0 -> "No apps for “$query”"
            page.total > page.items.size ->
                "${formatCount(page.items.size)} of ${countText(page.total, "app", "apps")}$suffix"
            else -> countText(page.total, "app", "apps") + suffix
        }
    }
}

private fun bundlesStatus(
    state: Loadable<Bundle>,
    query: String,
    packageLabel: String?,
    formats: Set<String>,
    visible: List<Bundle>,
): String = when (state) {
    Loadable.Loading -> "Contacting catalog…"
    is Loadable.Failed -> "Catalog unavailable"
    is Loadable.Ready -> {
        val page = state.page
        when {
            packageLabel != null -> when {
                visible.isEmpty() -> "No bundles for $packageLabel"
                formats.isEmpty() && page.total > page.items.size ->
                    "$packageLabel · ${formatCount(visible.size)} of ${countText(page.total, "bundle", "bundles")}"
                else -> "$packageLabel · ${countText(visible.size, "bundle", "bundles")}"
            }
            formats.isNotEmpty() -> if (visible.isEmpty()) {
                "No bundles with those formats"
            } else {
                "${formatCount(visible.size)} of ${countText(page.items.size, "bundle", "bundles")}"
            }
            query.isNotBlank() -> if (visible.isEmpty()) {
                "No bundles for “$query”"
            } else {
                val loaded = if (formats.isEmpty() && page.total > page.items.size) {
                    "${formatCount(visible.size)} of ${countText(page.total, "bundle", "bundles")}"
                } else {
                    countText(visible.size, "bundle", "bundles")
                }
                "$loaded for “$query”"
            }
            page.total > page.items.size ->
                "${formatCount(page.items.size)} of ${countText(page.total, "bundle", "bundles")}"
            else -> countText(page.total, "bundle", "bundles")
        }
    }
}

private fun patchesStatus(state: Loadable<Patch>, query: String): String = when (state) {
    Loadable.Loading -> "Contacting catalog…"
    is Loadable.Failed -> "Catalog unavailable"
    is Loadable.Ready -> {
        val page = state.page
        val count = page.items.size
        when {
            count == 0 && query.isBlank() -> "No patches in the index"
            count == 0 -> "No patches for “$query”"
            else -> {
                val loaded = if (page.total > count) {
                    "${formatCount(count)} of ${countText(page.total, "patch", "patches")}"
                } else {
                    countText(count, "patch", "patches")
                }
                if (query.isBlank()) loaded else "$loaded for “$query”"
            }
        }
    }
}

private fun friendlyError(reason: String): String = when {
    reason.startsWith("HTTP 5") -> "The patch registry is temporarily unavailable. Try again in a moment."
    reason.startsWith("HTTP 4") -> "The patch registry rejected this request ($reason)."
    reason.contains("timed out", ignoreCase = true) ->
        "The patch registry took too long to answer. Check your connection and try again."
    else -> "Couldn’t reach the patch registry. Check your connection and try again."
}

private fun formatCount(value: Int): String = NumberFormat.getIntegerInstance().format(value)

private fun countText(value: Int, singular: String, plural: String): String =
    "${formatCount(value)} ${if (value == 1) singular else plural}"

private fun noun(value: Int, singular: String, plural: String): String =
    if (value == 1) singular else plural

private fun initialOf(name: String): String =
    name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"

@Composable
private fun BundleFilterRow(
    packageLabel: String?,
    formats: Set<String>,
    onClearPackage: () -> Unit,
    onToggleFormat: (String) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!packageLabel.isNullOrBlank()) {
            FilterChip(
                selected = true,
                onClick = onClearPackage,
                label = {
                    Text(packageLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                trailingIcon = {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Clear app filter",
                        modifier = Modifier.size(18.dp),
                    )
                },
                modifier = Modifier.widthIn(max = 240.dp),
            )
        }
        FORMATS.forEach { format ->
            val selected = format in formats
            FilterChip(
                selected = selected,
                onClick = { onToggleFormat(format) },
                label = { Text(format) },
                leadingIcon = if (selected) {
                    {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun AppsPane(
    state: Loadable<CatalogApp>,
    query: String,
    onRetry: () -> Unit,
    onClearQuery: () -> Unit,
    onOpenApp: (CatalogApp) -> Unit,
) {
    when (state) {
        Loadable.Loading -> LoadingList(withIcon = true)
        is Loadable.Failed -> ErrorPanel("Couldn’t load apps", state.reason, onRetry)
        is Loadable.Ready -> {
            val apps = state.page.items
            if (apps.isEmpty()) {
                val hasQuery = query.isNotBlank()
                StatePanel(
                    icon = if (hasQuery) Icons.Filled.Search else Icons.Filled.Info,
                    title = if (hasQuery) "No apps found" else "No apps yet",
                    message = if (hasQuery) {
                        "Nothing matches “$query”. Try another app name or package."
                    } else {
                        "The catalog didn’t return any apps."
                    },
                    actionLabel = if (hasQuery) "Clear search" else "Try again",
                    onAction = if (hasQuery) onClearQuery else onRetry,
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    AppList(
                        apps = apps,
                        onOpen = onOpenApp,
                        modifier = Modifier.widthIn(max = PageMaxWidth).fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PatchesPane(
    state: Loadable<Patch>,
    query: String,
    onRetry: () -> Unit,
    onClearQuery: () -> Unit,
) {
    when (state) {
        Loadable.Loading -> LoadingList(withIcon = false)
        is Loadable.Failed -> ErrorPanel("Couldn’t load patches", state.reason, onRetry)
        is Loadable.Ready -> {
            val patches = state.page.items
            if (patches.isEmpty()) {
                val hasQuery = query.isNotBlank()
                StatePanel(
                    icon = if (hasQuery) Icons.Filled.Search else Icons.Filled.Info,
                    title = if (hasQuery) "No patches found" else "No patches yet",
                    message = if (hasQuery) {
                        "Nothing matches “$query”. Try another patch name or app."
                    } else {
                        "The catalog didn’t return any patches."
                    },
                    actionLabel = if (hasQuery) "Clear search" else "Try again",
                    onAction = if (hasQuery) onClearQuery else onRetry,
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    PatchFeed(
                        patches = patches,
                        modifier = Modifier.widthIn(max = PageMaxWidth).fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun BundlePane(
    state: Loadable<Bundle>,
    visible: List<Bundle>,
    appliedQuery: String,
    packageLabel: String?,
    formats: Set<String>,
    selectedId: String?,
    onRetry: () -> Unit,
    onClearFilters: () -> Unit,
    onClearQuery: () -> Unit,
    onOpen: (Bundle) -> Unit,
    modifier: Modifier,
) {
    when (state) {
        Loadable.Loading -> LoadingList(withIcon = false, modifier = modifier)
        is Loadable.Failed -> ErrorPanel("Couldn’t load bundles", state.reason, onRetry, modifier)
        is Loadable.Ready -> {
            if (visible.isEmpty()) {
                val panel = when {
                    packageLabel != null -> EmptyPanel(
                        icon = Icons.AutoMirrored.Filled.List,
                        title = "No bundles for $packageLabel",
                        message = "No release in the catalog matches this app. Clear the filters to see every bundle.",
                        actionLabel = "Clear filters",
                        action = onClearFilters,
                    )
                    formats.isNotEmpty() -> EmptyPanel(
                        icon = Icons.Filled.Search,
                        title = "No bundles with those formats",
                        message = "No release matches the selected formats. Clear the formats to see every bundle.",
                        actionLabel = "Clear formats",
                        action = onClearFilters,
                    )
                    appliedQuery.isNotBlank() -> EmptyPanel(
                        icon = Icons.Filled.Search,
                        title = "No bundles found",
                        message = "Nothing matches “$appliedQuery”. Try another bundle name or version.",
                        actionLabel = "Clear search",
                        action = onClearQuery,
                    )
                    else -> EmptyPanel(
                        icon = Icons.AutoMirrored.Filled.List,
                        title = "No bundles yet",
                        message = "The catalog didn’t return any releases.",
                        actionLabel = "Try again",
                        action = onRetry,
                    )
                }
                StatePanel(
                    icon = panel.icon,
                    title = panel.title,
                    message = panel.message,
                    actionLabel = panel.actionLabel,
                    onAction = panel.action,
                    modifier = modifier,
                )
            } else {
                BundleList(
                    bundles = visible,
                    selectedId = selectedId,
                    onClick = onOpen,
                    modifier = modifier,
                )
            }
        }
    }
}

@Composable
private fun PatchPane(
    bundle: Bundle?,
    state: Loadable<Patch>,
    wide: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
) {
    if (bundle == null) {
        StatePanel(
            icon = Icons.AutoMirrored.Filled.List,
            title = "Select a bundle",
            message = "Choose a release on the left to read its patch list.",
            modifier = modifier,
        )
        return
    }
    Column(modifier.fillMaxSize()) {
        BundleHeader(bundle, state, wide, onBack)
        HorizontalDivider()
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (state) {
                Loadable.Loading -> LoadingList(withIcon = false)
                is Loadable.Failed -> ErrorPanel("Couldn’t load patches", state.reason, onRetry)
                is Loadable.Ready -> {
                    val patches = state.page.items
                    if (patches.isEmpty()) {
                        StatePanel(
                            icon = Icons.Filled.Build,
                            title = "No patches in this bundle",
                            message = "This release doesn’t list any patches.",
                        )
                    } else {
                        PatchFeed(patches, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun BundleHeader(
    bundle: Bundle,
    state: Loadable<Patch>,
    wide: Boolean,
    onBack: () -> Unit,
) {
    val patchCount = when (state) {
        is Loadable.Ready -> state.page.items.size
        else -> bundle.patches
    }
    Row(
        Modifier.fillMaxWidth().padding(
            start = if (wide) 20.dp else 4.dp,
            end = 20.dp,
            top = if (wide) 14.dp else 4.dp,
            bottom = 10.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!wide) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
        }
        Column(Modifier.padding(start = if (wide) 0.dp else 4.dp).weight(1f)) {
            Text(
                bundle.source,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "${bundle.format} · ${bundle.version} · ${countText(patchCount, "patch", "patches")}",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AppList(
    apps: List<CatalogApp>,
    onOpen: (CatalogApp) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        itemsIndexed(apps, key = { index, app -> "${app.pkg}:$index" }) { index, app ->
            SegmentedListItem(
                onClick = { onOpen(app) },
                shapes = ListItemDefaults.segmentedShapes(index, apps.size),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                leadingContent = { AppIcon(app.name, app.iconUrl) },
                supportingContent = {
                    Text(
                        "${countText(app.bundleCount, "bundle", "bundles")} · ${app.pkg}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingContent = {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            formatCount(app.patchCount),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            noun(app.patchCount, "patch", "patches"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            ) {
                Text(
                    app.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(SegmentGap))
        }
    }
}

@Composable
private fun BundleList(
    bundles: List<Bundle>,
    selectedId: String?,
    onClick: (Bundle) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        itemsIndexed(bundles, key = { index, bundle -> "${bundle.id}:$index" }) { index, bundle ->
            val selected = bundle.id == selectedId
            SegmentedListItem(
                onClick = { onClick(bundle) },
                shapes = ListItemDefaults.segmentedShapes(index, bundles.size),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ),
                supportingContent = {
                    Text(
                        "${bundle.format} · ${countText(bundle.patches, "patch", "patches")} · ${bundle.created}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingContent = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            bundle.version,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "Selected",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                },
            ) {
                Text(
                    bundle.source,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(SegmentGap))
        }
    }
}

@Composable
private fun PatchFeed(
    patches: List<Patch>,
    modifier: Modifier,
) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        itemsIndexed(patches, key = { index, patch -> "${patch.pkg}:${patch.name}:$index" }) { index, patch ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index, patches.size),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                supportingContent = { PatchSupporting(patch) },
                trailingContent = {
                    Text(
                        patch.versions,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            ) {
                Text(
                    patch.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(SegmentGap))
        }
    }
}

@Composable
private fun PatchSupporting(patch: Patch) {
    Column {
        if (patch.app.isNotEmpty()) {
            Text(
                "${patch.app} · ${patch.pkg}",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (patch.description.isNotEmpty()) {
            Text(
                patch.description,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PageHeader(
    title: String,
    subtitle: String,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh catalog")
            }
        }
    }
}

@Composable
private fun LoadingList(
    withIcon: Boolean,
    modifier: Modifier = Modifier,
    rows: Int = 8,
) {
    Column(modifier.fillMaxSize()) {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            userScrollEnabled = false,
        ) {
            items(rows) { index ->
                val shapes = ListItemDefaults.segmentedShapes(index, rows)
                Surface(
                    modifier = Modifier.fillMaxWidth().height(76.dp),
                    shape = shapes.shape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (withIcon) {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Box(
                                Modifier
                                    .fillMaxWidth(0.55f)
                                    .height(12.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth(0.35f)
                                    .height(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Box(
                            Modifier
                                .width(40.dp)
                                .height(16.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                    }
                }
                Spacer(Modifier.height(SegmentGap))
            }
        }
    }
}

@Composable
private fun ErrorPanel(
    title: String,
    reason: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StatePanel(
        icon = Icons.Filled.Warning,
        title = title,
        message = friendlyError(reason),
        actionLabel = "Try again",
        onAction = onRetry,
        tone = StateTone.Error,
        modifier = modifier,
    )
}

@Composable
private fun StatePanel(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    tone: StateTone = StateTone.Neutral,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.size(64.dp),
            shape = CircleShape,
            color = if (tone == StateTone.Error) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = if (tone == StateTone.Error) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(24.dp))
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun AppIcon(name: String, url: String) {
    var bitmap by remember(url) { mutableStateOf(AppIconCache.get(url)) }
    LaunchedEffect(url) {
        if (bitmap == null && url.isNotBlank()) {
            val loaded = withContext(Dispatchers.IO) { downloadIcon(url) }
            if (loaded != null) AppIconCache.put(url, loaded)
            bitmap = loaded
        }
    }
    Surface(
        modifier = Modifier.size(44.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    initialOf(name),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun downloadIcon(raw: String): ImageBitmap? {
    val connection = try {
        (URL(raw).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "patchdroid/0.2")
        }
    } catch (_: Exception) {
        return null
    }
    return try {
        val original = connection.inputStream.use { BitmapFactory.decodeStream(it) } ?: return null
        val side = minOf(original.width, original.height)
        val square = if (original.width == original.height) {
            original
        } else {
            val cropped = Bitmap.createBitmap(
                original,
                (original.width - side) / 2,
                (original.height - side) / 2,
                side,
                side,
            )
            original.recycle()
            cropped
        }
        val scaled = if (side > 128) {
            val result = Bitmap.createScaledBitmap(square, 128, 128, true)
            square.recycle()
            result
        } else {
            square
        }
        scaled.asImageBitmap()
    } catch (_: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}