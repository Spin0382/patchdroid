@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.spin.patchdroid

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle as AndroidBundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

/**
 * How many patch rows an opened bundle shows inline. The accordion is a peek,
 * not a browser: a bundle with 2337 patches would otherwise lay out a wall of
 * rows and stall the open animation.
 */
private const val PATCH_PREVIEW = 60
private const val UPDATE_FAILED = "Couldn’t update. Showing saved data."
private const val SEARCH_DEBOUNCE_MS = 350L

/** Stop appending bundle pages here: 3,000 rows is more than anyone scrolls. */
private const val MAX_BUNDLE_ITEMS = 3_000

/**
 * Appends [next] to [current], dropping rows already present (matched by
 * [key], never by the whole object: the registry rewrites timestamps between
 * pages, and a duplicate key crashes the lazy list). Returns null when the page
 * brought nothing new, so the caller keeps the list it has.
 */
internal fun <T> mergePage(
    current: CatalogPage<T>,
    next: CatalogPage<T>,
    key: (T) -> Any,
): CatalogPage<T>? {
    val seen = current.items.mapTo(HashSet()) { key(it) }
    val fresh = next.items.filter { seen.add(key(it)) }
    if (fresh.isEmpty()) return null
    return CatalogPage(current.items + fresh, next.total)
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Apps("Apps", Icons.Filled.Home),
    Bundles("Bundles", Icons.AutoMirrored.Filled.List),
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

private data class PatchView(val patch: Patch, val bundle: Bundle?)

/** The list a search replaced, plus the row that was at the top. */
private data class Restore<T>(val page: CatalogPage<T>, val index: Int, val offset: Int)

/** What fills the content area; carries its own data so an exit animation
 *  never reads a screen that was already cleared. */
private sealed interface Screen {
    data class Feed(val tab: Tab) : Screen
    data class AppDetail(val app: CatalogApp) : Screen
    data class PatchDetail(val patch: Patch, val bundle: Bundle?) : Screen
}

private fun Screen.depth(): Int = when (this) {
    is Screen.Feed -> 0
    is Screen.AppDetail -> 1
    is Screen.PatchDetail -> 2
}

@Composable
private fun App() {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val cache = remember(context) { CatalogCache(context.applicationContext) }
    val focusManager = LocalFocusManager.current
    val snackbar = remember { SnackbarHostState() }

    var query by rememberSaveable { mutableStateOf("") }
    var appliedQuery by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(Tab.Apps) }
    var packageFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var packageLabel by rememberSaveable { mutableStateOf<String?>(null) }
    var formats by remember { mutableStateOf(setOf<String>()) }

    var open by remember { mutableStateOf<Bundle?>(null) }
    var detailPackage by remember { mutableStateOf<String?>(null) }
    var detailState by remember { mutableStateOf<Loadable<Patch>>(Loadable.Loading) }

    var appsState by remember { mutableStateOf<Loadable<CatalogApp>>(Loadable.Loading) }
    var bundlesState by remember { mutableStateOf<Loadable<Bundle>>(Loadable.Loading) }
    // A search replaces the list with its results, so the plain list has to be
    // kept aside to come back to. Without it, clearing the query would land on
    // whatever the search returned. The offset is the row the user had at the
    // top, restored exactly on the way back.
    var appsRestore by remember { mutableStateOf<Restore<CatalogApp>?>(null) }
    var bundlesRestore by remember { mutableStateOf<Restore<Bundle>?>(null) }
    val appsListState = rememberLazyListState()
    val bundlesListState = rememberLazyListState()
    var appsLoadedFor by remember { mutableStateOf<String?>(null) }
    var bundlesLoadedFor by remember { mutableStateOf<String?>(null) }
    // One page at a time, appended when the list nears its end. The first
    // page alone paints the screen; thousands of rows never arrive at once.
    var appsLoadingMore by remember { mutableStateOf(false) }
    var bundlesLoadingMore by remember { mutableStateOf(false) }

    var appDetail by remember { mutableStateOf<CatalogApp?>(null) }
    var appDetailState by remember { mutableStateOf<Loadable<Bundle>>(Loadable.Loading) }
    var appBundle by remember { mutableStateOf<Bundle?>(null) }
    var appBundleState by remember { mutableStateOf<Loadable<Patch>>(Loadable.Loading) }
    var patchView by remember { mutableStateOf<PatchView?>(null) }

    var refreshingTab by remember { mutableStateOf(false) }
    var refreshingDetail by remember { mutableStateOf(false) }
    var refreshingApp by remember { mutableStateOf(false) }
    var refreshingAppBundle by remember { mutableStateOf(false) }

    var searchGeneration by remember { mutableStateOf(0) }
    var detailGeneration by remember { mutableStateOf(0) }
    var appGeneration by remember { mutableStateOf(0) }
    var appBundleGeneration by remember { mutableStateOf(0) }
    val searchJob = remember { mutableStateOf<Job?>(null) }
    val detailJob = remember { mutableStateOf<Job?>(null) }
    val appJob = remember { mutableStateOf<Job?>(null) }
    val appBundleJob = remember { mutableStateOf<Job?>(null) }

    fun <T> loadTab(
        force: Boolean,
        refreshStale: Boolean,
        notify: Boolean,
        cached: CachedPage<T>?,
        previousReady: Boolean,
        setState: (Loadable<T>) -> Unit,
        fetch: suspend () -> CatalogPage<T>,
        save: (CatalogPage<T>) -> Unit,
        markLoaded: () -> Unit,
    ) {
        if (!force) {
            if (cached != null) {
                setState(Loadable.Ready(cached.page))
                markLoaded()
                // Fresh cache: paint it and stop. Stale: paint it, then refetch
                // page 1 below so a long list can grow past the cached page.
                if (cache.isFresh(cached.savedAt)) return
            } else {
                setState(Loadable.Loading)
            }
        } else if (!previousReady) {
            if (cached != null) {
                setState(Loadable.Ready(cached.page))
                markLoaded()
            } else {
                setState(Loadable.Loading)
            }
        }

        searchJob.value?.cancel()
        searchGeneration += 1
        val generation = searchGeneration
        refreshingTab = true
        searchJob.value = scope.launch {
            try {
                val page = fetch()
                if (isActive && generation == searchGeneration) {
                    // First page on screen; the rest arrives only if the user
                    // scrolls to it. This is what keeps the open instant.
                    setState(Loadable.Ready(page))
                    markLoaded()
                    save(page)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive && generation == searchGeneration) {
                    if (force && previousReady) {
                        if (notify) snackbar.showSnackbar(UPDATE_FAILED)
                    } else if (cached != null) {
                        setState(Loadable.Ready(cached.page))
                        markLoaded()
                        if (notify) snackbar.showSnackbar(UPDATE_FAILED)
                    } else {
                        setState(Loadable.Failed(e.message ?: "unknown error"))
                    }
                }
            } finally {
                // Only the loader that owns the flag clears it: a cancelled or
                // superseded job must not turn off a newer load's indicator.
                if (generation == searchGeneration) refreshingTab = false
            }
        }
    }

    fun loadApps(force: Boolean = false, refreshStale: Boolean = false, notify: Boolean = false) {
        val q = appliedQuery
        if (!force && appsLoadedFor == q && appsState is Loadable.Ready) return
        appsLoadingMore = false
        // Tuck the plain list away before a search replaces it. Clearing the
        // query then restores it whole, without a request.
        if (q.isNotBlank()) {
            val ready = appsState as? Loadable.Ready
            if (ready != null && appsLoadedFor == "") {
                appsRestore = Restore(
                    page = ready.page,
                    index = appsListState.firstVisibleItemIndex,
                    offset = appsListState.firstVisibleItemScrollOffset,
                )
            }
        }
        loadTab(
            force = force,
            refreshStale = refreshStale,
            notify = notify,
            cached = cache.apps(q),
            previousReady = appsState is Loadable.Ready,
            setState = { appsState = it },
            fetch = { Catalog.apps(q, limit = PAGE_SIZE) },
            save = { cache.saveApps(q, it) },
            markLoaded = { appsLoadedFor = q },
        )
    }

    /**
     * Appends the next page when the list nears its end. The generation is
     * re-checked after the await so a tab switch or a new query cannot graft
     * old results onto the new list.
     */
    fun loadMoreApps() {
        val page = (appsState as? Loadable.Ready)?.page ?: return
        if (appsLoadingMore || page.items.size >= page.total) return
        val generation = searchGeneration
        val loadedFor = appsLoadedFor
        appsLoadingMore = true
        scope.launch {
            try {
                val next = Catalog.apps(appliedQuery, page.items.size, PAGE_SIZE)
                if (!isActive || generation != searchGeneration || loadedFor != appsLoadedFor) return@launch
                val current = (appsState as? Loadable.Ready)?.page ?: return@launch
                val merged = mergePage(current, next) { it.pkg } ?: return@launch
                appsState = Loadable.Ready(merged)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Scrolling again retries; the rows already on screen stay.
            } finally {
                if (isActive) appsLoadingMore = false
            }
        }
    }

    fun loadBundles(force: Boolean = false, refreshStale: Boolean = false, notify: Boolean = false) {
        val q = appliedQuery
        val pkg = packageFilter
        val key = q + "|" + (pkg ?: "")
        if (!force && bundlesLoadedFor == key && bundlesState is Loadable.Ready) return
        bundlesLoadingMore = false
        // Same as apps: keep the unfiltered bundle list for the way back.
        if (q.isNotBlank()) {
            val ready = bundlesState as? Loadable.Ready
            if (ready != null && bundlesLoadedFor == "|") {
                bundlesRestore = Restore(
                    page = ready.page,
                    index = bundlesListState.firstVisibleItemIndex,
                    offset = bundlesListState.firstVisibleItemScrollOffset,
                )
            }
        }
        loadTab(
            force = force,
            refreshStale = refreshStale,
            notify = notify,
            cached = cache.bundles(q, pkg),
            previousReady = bundlesState is Loadable.Ready,
            setState = { bundlesState = it },
            fetch = { Catalog.search(q, pkg, limit = PAGE_SIZE) },
            save = { cache.saveBundles(q, pkg, it) },
            markLoaded = { bundlesLoadedFor = key },
        )
    }

    fun loadMoreBundles() {
        val page = (bundlesState as? Loadable.Ready)?.page ?: return
        // The bundle feed is the long one (22k rows). Stop at the cap instead
        // of holding every page in memory and re-sorting them each frame.
        if (bundlesLoadingMore || page.items.size >= page.total || page.items.size >= MAX_BUNDLE_ITEMS) return
        val generation = searchGeneration
        val loadedFor = bundlesLoadedFor
        bundlesLoadingMore = true
        scope.launch {
            try {
                val next = Catalog.search(appliedQuery, packageFilter, page.items.size, PAGE_SIZE)
                if (!isActive || generation != searchGeneration || loadedFor != bundlesLoadedFor) return@launch
                val current = (bundlesState as? Loadable.Ready)?.page ?: return@launch
                val merged = mergePage(current, next) { it.id } ?: return@launch
                bundlesState = Loadable.Ready(merged)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Same as apps: keep the rows and retry on the next scroll.
            } finally {
                if (isActive) bundlesLoadingMore = false
            }
        }
    }

    fun loadCurrentTab(
        next: Tab,
        force: Boolean = false,
        refreshStale: Boolean = false,
        notify: Boolean = false,
    ) {
        when (next) {
            Tab.Apps -> loadApps(force, refreshStale, notify)
            Tab.Bundles -> loadBundles(force, refreshStale, notify)
        }
    }

    fun loadAppBundles(app: CatalogApp, force: Boolean = false, notify: Boolean = false) {
        val cached = cache.bundles("", app.pkg)
        val previous = appDetailState is Loadable.Ready
        if (!force) {
            if (cached != null) {
                appDetailState = Loadable.Ready(cached.page)
                // Already open and still fresh: only the refresh button refetches.
                if (previous || cache.isFresh(cached.savedAt)) return
            } else {
                appDetailState = Loadable.Loading
            }
        } else if (!previous) {
            if (cached != null) {
                appDetailState = Loadable.Ready(cached.page)
            } else {
                appDetailState = Loadable.Loading
            }
        }

        appJob.value?.cancel()
        appGeneration += 1
        val generation = appGeneration
        refreshingApp = true
        appJob.value = scope.launch {
            try {
                val page = Catalog.search("", app.pkg)
                if (isActive && generation == appGeneration) {
                    appDetailState = Loadable.Ready(page)
                    cache.saveBundles("", app.pkg, page)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive && generation == appGeneration) {
                    if (force && previous) {
                        if (notify) snackbar.showSnackbar(UPDATE_FAILED)
                    } else if (cached != null) {
                        appDetailState = Loadable.Ready(cached.page)
                        if (notify) snackbar.showSnackbar(UPDATE_FAILED)
                    } else {
                        appDetailState = Loadable.Failed(e.message ?: "unknown error")
                    }
                }
            } finally {
                if (isActive) refreshingApp = false
            }
        }
    }

    fun loadBundlePatches(
        bundle: Bundle,
        pkg: String?,
        appMode: Boolean,
        force: Boolean = false,
        notify: Boolean = false,
        reuseLoaded: Boolean = false,
    ) {
        val cached = cache.detail(bundle.id, pkg)
        val previous = if (appMode) appBundleState is Loadable.Ready else detailState is Loadable.Ready
        // Same bundle coming back on screen: what is in memory is good enough
        // unless the cache behind it has reached its 6 hours.
        if (!force && reuseLoaded && previous) {
            if (cached == null || cache.isFresh(cached.savedAt)) return
        }
        if (!force) {
            if (cached != null) {
                if (appMode) appBundleState = Loadable.Ready(cached.page) else detailState = Loadable.Ready(cached.page)
                if (previous || cache.isFresh(cached.savedAt)) return
            } else {
                if (appMode) appBundleState = Loadable.Loading else detailState = Loadable.Loading
            }
        } else if (!previous) {
            if (cached != null) {
                if (appMode) appBundleState = Loadable.Ready(cached.page) else detailState = Loadable.Ready(cached.page)
            } else {
                if (appMode) appBundleState = Loadable.Loading else detailState = Loadable.Loading
            }
        }

        val job = if (appMode) appBundleJob else detailJob
        job.value?.cancel()
        val generation = if (appMode) {
            appBundleGeneration += 1
            appBundleGeneration
        } else {
            detailGeneration += 1
            detailGeneration
        }
        if (appMode) refreshingAppBundle = true else refreshingDetail = true
        job.value = scope.launch {
            try {
                val list = Catalog.patches(bundle.id, pkg)
                val page = CatalogPage(list, list.size)
                val current = if (appMode) appBundleGeneration else detailGeneration
                if (isActive && generation == current) {
                    if (appMode) appBundleState = Loadable.Ready(page) else detailState = Loadable.Ready(page)
                    cache.saveDetail(bundle.id, pkg, page)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val current = if (appMode) appBundleGeneration else detailGeneration
                if (isActive && generation == current) {
                    if (force && previous) {
                        if (notify) snackbar.showSnackbar(UPDATE_FAILED)
                    } else if (cached != null) {
                        if (appMode) appBundleState = Loadable.Ready(cached.page) else detailState = Loadable.Ready(cached.page)
                        if (notify) snackbar.showSnackbar(UPDATE_FAILED)
                    } else {
                        val failed = Loadable.Failed(e.message ?: "unknown error")
                        if (appMode) appBundleState = failed else detailState = failed
                    }
                }
            } finally {
                if (isActive) {
                    if (appMode) refreshingAppBundle = false else refreshingDetail = false
                }
            }
        }
    }

    fun openBundle(bundle: Bundle, pkg: String?) {
        if (open?.id == bundle.id) {
            open = null
            detailJob.value?.cancel()
            refreshingDetail = false
            return
        }
        open = bundle
        detailPackage = pkg
        patchView = null
        detailState = cache.detail(bundle.id, pkg)?.let { Loadable.Ready(it.page) } ?: Loadable.Loading
        loadBundlePatches(bundle, pkg, appMode = false)
    }

    fun openApp(app: CatalogApp) {
        appDetail = app
        appBundle = null
        patchView = null
        packageFilter = null
        packageLabel = null
        formats = emptySet()
        appBundleJob.value?.cancel()
        refreshingAppBundle = false
        appDetailState = cache.bundles("", app.pkg)?.let { Loadable.Ready(it.page) } ?: Loadable.Loading
        loadAppBundles(app)
    }

    fun openAppBundle(bundle: Bundle) {
        if (appBundle?.id == bundle.id) {
            appBundle = null
            appBundleJob.value?.cancel()
            refreshingAppBundle = false
            return
        }
        appBundle = bundle
        val pkg = appDetail?.pkg
        appBundleState = cache.detail(bundle.id, pkg)?.let { Loadable.Ready(it.page) } ?: Loadable.Loading
        // Coming back from the patch screen reopens the same bundle: the list is
        // already in memory, so only a stale cache needs the network again.
        loadBundlePatches(bundle, pkg, appMode = true, reuseLoaded = true)
    }

    fun closeTopDetail() {
        when {
            patchView != null -> patchView = null
            appBundle != null -> {
                appBundle = null
                appBundleJob.value?.cancel()
                refreshingAppBundle = false
            }
            appDetail != null -> {
                appDetail = null
                appJob.value?.cancel()
                refreshingApp = false
            }
            tab == Tab.Bundles && open != null -> {
                open = null
                detailJob.value?.cancel()
                refreshingDetail = false
            }
        }
    }

    fun clearPackageFilter() {
        if (packageFilter == null && packageLabel == null) return
        packageFilter = null
        packageLabel = null
        appliedQuery = query
        open = null
        loadCurrentTab(Tab.Bundles, refreshStale = true)
    }

    fun clearBundleFilters() {
        val hadPackage = packageFilter != null
        packageFilter = null
        packageLabel = null
        formats = emptySet()
        if (hadPackage) {
            appliedQuery = query
            open = null
            loadCurrentTab(Tab.Bundles, refreshStale = true)
        }
    }

    fun clearQuery() {
        // Only a search has something to come back to; a bare clear just
        // reloads the tab as before.
        val fromSearch = appliedQuery.isNotBlank()
        query = ""
        appliedQuery = ""
        if (tab == Tab.Bundles) open = null
        focusManager.clearFocus()
        // Coming back from a search is a restore, not a load: the rows the
        // user left are put back untouched so the screen never flickers and
        // the next scroll does not start from the top.
        if (!fromSearch) {
            loadCurrentTab(tab, refreshStale = false)
            return
        }
        if (tab == Tab.Apps) {
            val saved = appsRestore
            if (saved != null) {
                appsRestore = null
                // A search still in flight would land on top of the restored
                // rows; drop it before putting them back.
                searchJob.value?.cancel()
                searchGeneration += 1
                refreshingTab = false
                appsState = Loadable.Ready(saved.page)
                appsLoadedFor = ""
                appsLoadingMore = false
                scope.launch {
                    // Jumping right away lands on the search list, which is
                    // still the one being measured; the target row does not
                    // exist yet and the scroll clamps to its end. One frame
                    // later the restored rows are there.
                    withFrameNanos { }
                    appsListState.scrollToItem(saved.index, saved.offset)
                }
                return
            }
        } else {
            val saved = bundlesRestore
            if (saved != null) {
                bundlesRestore = null
                searchJob.value?.cancel()
                searchGeneration += 1
                refreshingTab = false
                bundlesState = Loadable.Ready(saved.page)
                bundlesLoadedFor = ""
                bundlesLoadingMore = false
                scope.launch {
                    // Same as apps: let the restored rows be measured first.
                    withFrameNanos { }
                    bundlesListState.scrollToItem(saved.index, saved.offset)
                }
                return
            }
        }
        loadCurrentTab(tab, refreshStale = false)
    }

    fun search() {
        // The debounce effect owns appliedQuery and the load. Doing it here too
        // would fire a second request for the same query.
        focusManager.clearFocus()
    }

    fun selectTab(next: Tab) {
        if (next == tab) {
            patchView = null
            appBundle = null
            appDetail = null
            if (next == Tab.Bundles) open = null
            appBundleJob.value?.cancel()
            appJob.value?.cancel()
            detailJob.value?.cancel()
            refreshingAppBundle = false
            refreshingApp = false
            refreshingDetail = false
            return
        }
        tab = next
        query = ""
        appliedQuery = ""
        packageFilter = null
        packageLabel = null
        formats = emptySet()
        open = null
        // A snapshot from the other tab must not come back as this one's list.
        appsRestore = null
        bundlesRestore = null
        appDetail = null
        appBundle = null
        patchView = null
        detailPackage = null
        searchJob.value?.cancel()
        detailJob.value?.cancel()
        appJob.value?.cancel()
        appBundleJob.value?.cancel()
        refreshingDetail = false
        refreshingApp = false
        refreshingAppBundle = false
        focusManager.clearFocus()
        // Clear the field too: appliedQuery is reset above, so the old text
        // must not come back on the next filter change.
        query = ""
        loadCurrentTab(next, refreshStale = false)
    }

    fun refresh() {
        // A brand new bundle can still be missing from the cached lists.
        if (tab == Tab.Apps) cache.forget("apps")
        if (tab == Tab.Bundles) cache.forget("bundles")
        when {
            patchView != null -> Unit
            appBundle != null -> {
                val bundle = appBundle!!
                loadBundlePatches(bundle, appDetail?.pkg, appMode = true, force = true, notify = true)
            }
            appDetail != null -> loadAppBundles(appDetail!!, force = true, notify = true)
            tab == Tab.Bundles && open != null ->
                loadBundlePatches(open!!, detailPackage, appMode = false, force = true, notify = true)
            else -> loadCurrentTab(tab, force = true, notify = true)
        }
    }

    val hasDetail = patchView != null || appBundle != null || appDetail != null ||
        (tab == Tab.Bundles && open != null)
    BackHandler(enabled = hasDetail || query.isNotEmpty()) {
        if (hasDetail) closeTopDetail() else clearQuery()
    }

    LaunchedEffect(Unit) { loadCurrentTab(tab, refreshStale = true) }

    // Typing filters as it settles: no request per keystroke, no spinner per
    // letter, and the previous list stays on screen while the query changes.
    LaunchedEffect(query, tab) {
        if (query == appliedQuery) return@LaunchedEffect
        delay(SEARCH_DEBOUNCE_MS)
        if (query == appliedQuery) return@LaunchedEffect
        appliedQuery = query
        if (tab == Tab.Bundles) open = null
        loadCurrentTab(tab, refreshStale = true)
    }

    val bundlePage = (bundlesState as? Loadable.Ready)?.page
    // Only recompute the newest-per-source map and the format filter when the
    // page changes; this used to run on every frame while scrolling.
    val visibleBundles = remember(bundlePage, formats) {
        latestBundles(bundlePage?.items.orEmpty())
            .filter { bundle -> formats.isEmpty() || formats.any { bundle.format.startsWith(it) } }
    }

    val screen: Screen = when {
        patchView != null -> Screen.PatchDetail(patchView!!.patch, patchView!!.bundle)
        appDetail != null -> Screen.AppDetail(appDetail!!)
        else -> Screen.Feed(tab)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= DetailBreakpoint
        val showingPatch = patchView != null
        val showingApp = appDetail != null
        // One identity: the app being browsed, else the brand.
        val headerApp = if (showingApp) appDetail!! else null
        val pageTitle = when {
            showingPatch -> "Patch"
            showingApp -> appDetail!!.name
            else -> "Patch Explorer"
        }
        val pageSubtitle = when {
            showingPatch || showingApp -> ""
            else -> when (tab) {
                Tab.Apps -> appsStatus(appsState, appliedQuery)
                Tab.Bundles -> bundlesStatus(bundlesState, appliedQuery, packageLabel, formats, visibleBundles)
            }
        }
        val pageRefreshing = when {
            showingPatch -> false
            appBundle != null -> refreshingAppBundle
            appDetail != null -> refreshingApp
            tab == Tab.Bundles && open != null -> refreshingDetail
            else -> refreshingTab
        }
        val backAction: (() -> Unit)? = if (showingPatch || showingApp) {
            ({ closeTopDetail() })
        } else {
            null
        }
        val showSearch = !showingPatch && !showingApp
        // Specs are read here, not in transitionSpec: that lambda is not a
        // composable scope and cannot touch MaterialTheme.
        val motion = MaterialTheme.motionScheme
        val screenFade = motion.defaultEffectsSpec<Float>()
        val screenSlide = motion.defaultSpatialSpec<IntOffset>()

        Scaffold(
            topBar = {
                PageHeader(
                    title = pageTitle,
                    subtitle = pageSubtitle,
                    app = headerApp,
                    refreshing = pageRefreshing,
                    onRefresh = { refresh() },
                    onBack = backAction,
                    showRefresh = !showingPatch,
                    brand = backAction == null,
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
            snackbarHost = { SnackbarHost(snackbar) },
        ) { inner ->
            Column(Modifier.fillMaxSize().padding(inner)) {
                AnimatedVisibility(
                    visible = showSearch,
                    enter = expandVertically(
                        animationSpec = motion.defaultSpatialSpec(),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(motion.defaultEffectsSpec()),
                    exit = shrinkVertically(
                        animationSpec = motion.fastSpatialSpec(),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(motion.fastEffectsSpec()),
                    label = "search",
                ) {
                    // AnimatedVisibility stacks its children on top of each
                    // other; the field and the chips need a Column to sit in
                    // separate rows.
                    Column(Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            placeholder = { Text(searchHint(tab)) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = {
                                AnimatedVisibility(
                                    visible = query.isNotEmpty(),
                                    enter = scaleIn(
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    ) + fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                                    exit = scaleOut(
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    ) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                                ) {
                                    IconButton(onClick = { clearQuery() }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { search() },
                            ),
                        )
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
                }

                AnimatedContent(
                    targetState = screen,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    transitionSpec = {
                        val fromTab = (initialState as? Screen.Feed)?.tab
                        val toTab = (targetState as? Screen.Feed)?.tab
                        if (fromTab != null && toTab != null) {
                            // Tabs sit side by side, so the content slides the
                            // way the eye expects and drifts back when you
                            // return. Springs carry it in and out; a plain
                            // fade reads as a snap.
                            val right = toTab.ordinal > fromTab.ordinal
                            (slideInHorizontally(screenSlide) { width ->
                                if (right) width / 10 else -width / 10
                            } + fadeIn(screenFade)) togetherWith
                                (slideOutHorizontally(screenSlide) { width ->
                                    if (right) -width / 10 else width / 10
                                } + fadeOut(screenFade))
                        } else {
                            val forward = targetState.depth() > initialState.depth()
                            (slideInHorizontally(screenSlide) { width ->
                                if (forward) width / 6 else -width / 6
                            } + fadeIn(screenFade)) togetherWith
                                (slideOutHorizontally(screenSlide) { width ->
                                    if (forward) -width / 6 else width / 6
                                } + fadeOut(screenFade))
                        }
                    },
                    label = "screen",
                ) { current ->
                    Box(Modifier.fillMaxSize()) {
                        when (current) {
                            is Screen.PatchDetail -> PatchDetailPane(
                                patch = current.patch,
                                bundle = current.bundle,
                                modifier = Modifier.fillMaxSize(),
                            )
                            is Screen.AppDetail -> AppDetailPane(
                                app = current.app,
                            state = appDetailState,
                            expanded = appBundle,
                            patches = appBundleState,
                            refreshingPatches = refreshingAppBundle,
                            onRetry = { loadAppBundles(current.app, force = true) },
                            onToggleBundle = { openAppBundle(it) },
                            onRetryPatches = {
                                appBundle?.let {
                                    loadBundlePatches(
                                        it,
                                        current.app.pkg,
                                        appMode = true,
                                        force = true,
                                        notify = true,
                                    )
                                }
                            },
                            onOpenPatch = { patch ->
                                patchView = PatchView(patch, appBundle)
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        is Screen.Feed -> when (current.tab) {
                            Tab.Apps -> AppsPane(
                                state = appsState,
                                query = appliedQuery,
                                onRetry = { loadApps(force = true) },
                                onClearQuery = { clearQuery() },
                                onOpenApp = { openApp(it) },
                                onLoadMore = { loadMoreApps() },
                                listState = appsListState,
                                loadingMore = appsLoadingMore,
                            )
                            Tab.Bundles -> {
                                if (wide) {
                                    Row(Modifier.fillMaxSize()) {
                                        BundlePane(
                                            state = bundlesState,
                                            visible = visibleBundles,
                                            appliedQuery = appliedQuery,
                                            packageLabel = packageLabel,
                                            formats = formats,
                                            selectedId = open?.id,
                                            onRetry = { loadBundles(force = true) },
                                            onClearFilters = { clearBundleFilters() },
                                            onClearQuery = { clearQuery() },
                                            onOpen = { openBundle(it, packageFilter) },
                                            modifier = Modifier.weight(0.42f),
                                        )
                                        VerticalDivider()
                                        PatchPane(
                                            bundle = open,
                                            state = detailState,
                                            wide = true,
                                            onBack = { open = null },
                                            onRetry = {
                                                open?.let {
                                                    loadBundlePatches(it, detailPackage, appMode = false, force = true)
                                                }
                                            },
                                            onOpenPatch = { patchView = PatchView(it, open) },
                                            modifier = Modifier.weight(0.58f),
                                        )
                                    }
                                } else {
                                    BundlePane(
                                        state = bundlesState,
                                        visible = visibleBundles,
                                        appliedQuery = appliedQuery,
                                        packageLabel = packageLabel,
                                        formats = formats,
                                        selectedId = null,
                                        onRetry = { loadBundles(force = true) },
                                        onClearFilters = { clearBundleFilters() },
                                        onClearQuery = { clearQuery() },
                                        onOpen = { openBundle(it, packageFilter) },
                                        modifier = Modifier.fillMaxSize(),
                                        accordion = true,
                                        expandedId = open?.id,
                                        patches = detailState,
                                        refreshingPatches = refreshingDetail,
                                        pkg = detailPackage.orEmpty(),
                                        onLoadMore = { loadMoreBundles() },
                                        loadingMore = bundlesLoadingMore,
                                        onRetryPatches = {
                                            open?.let {
                                                loadBundlePatches(
                                                    it,
                                                    detailPackage,
                                                    appMode = false,
                                                    force = true,
                                                    notify = true,
                                                )
                                            }
                                        },
                                        onOpenPatch = { patch ->
                                            patchView = PatchView(patch, open)
                                        },
                                        listState = bundlesListState,
                                    )
                                }
                            }
                        }
                    }
                }
                }
            }
        }

    }
}

private fun latestBundles(bundles: List<Bundle>): List<Bundle> {
    val best = LinkedHashMap<String, Bundle>()
    for (bundle in bundles) {
        val key = bundle.sourceUrl.ifBlank { bundle.source }.lowercase()
        val current = best[key]
        if (current == null || betterBundle(bundle, current)) best[key] = bundle
    }
    return best.values.toList()
}

private fun betterBundle(candidate: Bundle, current: Bundle): Boolean {
    if (candidate.isLatest != current.isLatest) return candidate.isLatest
    return candidate.created > current.created
}

private fun githubRepo(url: String): String? {
    val marker = "github.com/"
    val at = url.indexOf(marker, ignoreCase = true)
    if (at < 0) return null
    val parts = url.substring(at + marker.length).trim('/').split('/')
    if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) return null
    val repo = parts[1].substringBefore('?').substringBefore('#').removeSuffix(".git")
    if (repo.isBlank()) return null
    return parts[0] + "/" + repo
}

private fun morpheAddUrl(bundle: Bundle, pkg: String): String? {
    val repo = githubRepo(bundle.sourceUrl) ?: return null
    val app = if (pkg.isNotBlank()) "&app=" + Uri.encode(pkg) else ""
    return "https://morphe.software/add-source?github=" + Uri.encode(repo, "/") + app
}

private fun openUrl(context: Context, url: String) {
    if (url.isBlank()) return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

private fun searchHint(tab: Tab): String = when (tab) {
    Tab.Apps -> "Search apps or packages"
    Tab.Bundles -> "Search bundles"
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
    is Loadable.Ready -> when {
        packageLabel != null -> if (visible.isEmpty()) {
            "No bundles for $packageLabel"
        } else {
            "$packageLabel · ${countText(visible.size, "bundle", "bundles")}"
        }
        formats.isNotEmpty() -> if (visible.isEmpty()) {
            "No bundles with those formats"
        } else {
            countText(visible.size, "bundle", "bundles")
        }
        query.isNotBlank() -> if (visible.isEmpty()) {
            "No bundles for “$query”"
        } else {
            "${countText(visible.size, "bundle", "bundles")} for “$query”"
        }
        else -> countText(visible.size, "bundle", "bundles")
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
        // The app filter chip slides in from the end of the row as the chip
        // grows, instead of snapping the rest of the row sideways.
        AnimatedVisibility(
            visible = !packageLabel.isNullOrBlank(),
            enter = expandHorizontally(
                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                expandFrom = Alignment.End,
            ) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = shrinkHorizontally(
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                shrinkTowards = Alignment.End,
            ) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            label = "package-filter",
        ) {
            FilterChip(
                selected = true,
                onClick = onClearPackage,
                label = {
                    Text(packageLabel.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    onLoadMore: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    loadingMore: Boolean = false,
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
                        onLoadMore = onLoadMore,
                        modifier = Modifier.widthIn(max = PageMaxWidth).fillMaxSize(),
                        listState = listState,
                        loadingMore = loadingMore,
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
    accordion: Boolean = false,
    expandedId: String? = null,
    patches: Loadable<Patch> = Loadable.Loading,
    refreshingPatches: Boolean = false,
    pkg: String = "",
    onRetryPatches: () -> Unit = onRetry,
    onOpenPatch: (Patch) -> Unit = {},
    onLoadMore: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    loadingMore: Boolean = false,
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
            } else if (accordion) {
                BundleAccordionList(
                    bundles = visible,
                    expandedId = expandedId,
                    state = patches,
                    refreshing = refreshingPatches,
                    pkg = pkg,
                    onToggle = onOpen,
                    onRetry = onRetryPatches,
                    onOpenPatch = onOpenPatch,
                    onLoadMore = onLoadMore,
                    loadingMore = loadingMore,
                    modifier = modifier,
                    listState = listState,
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
    onOpenPatch: (Patch) -> Unit,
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
                            icon = Icons.Filled.Info,
                            title = "No patches in this bundle",
                            message = "This release doesn’t list any patches.",
                        )
                    } else {
                        PatchFeed(
                            patches = patches,
                            onOpen = onOpenPatch,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppDetailPane(
    app: CatalogApp,
    state: Loadable<Bundle>,
    expanded: Bundle?,
    patches: Loadable<Patch>,
    refreshingPatches: Boolean,
    onRetry: () -> Unit,
    onToggleBundle: (Bundle) -> Unit,
    onRetryPatches: () -> Unit,
    onOpenPatch: (Patch) -> Unit,
    modifier: Modifier,
) {
    val bundles = (state as? Loadable.Ready)?.page?.items.orEmpty()
    val latest = latestBundles(bundles)
    Column(modifier.fillMaxSize()) {
        when (state) {
            Loadable.Loading -> LoadingList(withIcon = false, modifier = Modifier.weight(1f))
            is Loadable.Failed -> ErrorPanel(
                "Couldn’t load bundles",
                state.reason,
                onRetry,
                Modifier.weight(1f),
            )
            is Loadable.Ready -> if (latest.isEmpty()) {
                StatePanel(
                    icon = Icons.AutoMirrored.Filled.List,
                    title = "No bundles for this app",
                    message = "The catalog doesn’t list any releases for this app.",
                    modifier = Modifier.weight(1f),
                )
            } else {
                BundleAccordionList(
                    bundles = latest,
                    expandedId = expanded?.id,
                    state = patches,
                    refreshing = refreshingPatches,
                    pkg = app.pkg,
                    onToggle = onToggleBundle,
                    onRetry = onRetryPatches,
                    onOpenPatch = onOpenPatch,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PatchDetailPane(
    patch: Patch,
    bundle: Bundle?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val linked = bundle
    val repo = linked?.sourceUrl.orEmpty()
    val repoLabel = if (githubRepo(repo) != null) "GitHub" else "Source"
    val morphe = linked?.let { morpheAddUrl(it, patch.pkg) }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Text(
                    patch.name,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (patch.app.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        patch.app,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (patch.pkg.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        patch.pkg,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (repo.isNotBlank() || morphe != null) {
                    Spacer(Modifier.height(18.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (repo.isNotBlank()) {
                            FilledTonalButton(
                                onClick = { openUrl(context, repo) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(repoLabel)
                            }
                        }
                        if (morphe != null) {
                            Button(
                                onClick = { openUrl(context, morphe) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Add to Morphe")
                            }
                        }
                    }
                }
            }
        }
        if (patch.versions.isNotBlank()) {
            Spacer(Modifier.height(24.dp))
            Text(
                "Versions",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                patch.versions,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (patch.description.isNotBlank()) {
            Spacer(Modifier.height(24.dp))
            Text(
                "Description",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                patch.description,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (linked != null) {
            Spacer(Modifier.height(28.dp))
            HorizontalDivider()
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(linked.source, linked.iconUrl)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        linked.source,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        linked.version + " · " + countText(linked.patches, "patch", "patches"),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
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
        AppIcon(bundle.source, bundle.iconUrl, size = 48.dp, corner = 14.dp)
        Spacer(Modifier.width(12.dp))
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
                bundle.version + " · " + countText(patchCount, "patch", "patches"),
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
    onLoadMore: () -> Unit,
    modifier: Modifier,
    listState: LazyListState = rememberLazyListState(),
    loadingMore: Boolean = false,
) {
    // The next page is requested two screens early, so the rows are already
    // there when the finger reaches them.
    LazyEffect(listState) { onLoadMore() }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        itemsIndexed(apps, key = { _, app -> app.pkg }) { index, app ->
            // Streamed pages land one page at a time; the row slides and fades
            // in with a spring instead of popping, and reflows when a page
            // above it arrives.
            Column(
                itemSpring(),
            ) {
                SegmentedListItem(
                    onClick = { onOpen(app) },
                    shapes = ListItemDefaults.segmentedShapes(index, apps.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    leadingContent = { AppIcon(app.name, app.iconUrl) },
                    supportingContent = {
                        Text(
                            app.pkg,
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
        // Only while a page is in flight: a spinner that never stops reads as
        // broken, not as progress.
        if (loadingMore) {
            item(key = "apps:more") {
                LoadingMoreRow(label = false)
            }
        }
    }
}

@Composable
private fun BundleAccordionList(
    bundles: List<Bundle>,
    expandedId: String?,
    state: Loadable<Patch>,
    refreshing: Boolean,
    pkg: String,
    onToggle: (Bundle) -> Unit,
    onRetry: () -> Unit,
    onOpenPatch: (Patch) -> Unit,
    onLoadMore: () -> Unit = {},
    loadingMore: Boolean = false,
    modifier: Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val topShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    val bottomShape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
    val topShapes = ListItemShapes(
        shape = topShape,
        selectedShape = topShape,
        pressedShape = topShape,
        focusedShape = topShape,
        hoveredShape = topShape,
        draggedShape = topShape,
    )
    LazyEffect(listState) { onLoadMore() }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        bundles.forEachIndexed { index, bundle ->
            val expanded = expandedId == bundle.id
            // Header and content are separate items so the patch rows stay
            // virtualized; a bundle with 2337 patches must not compose them all
            // when it opens.
            item(key = "bundle:${bundle.id}") {
                Column(itemSpring()) {
                    val chevron by animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        label = "chevron",
                    )
                    SegmentedListItem(
                        onClick = { onToggle(bundle) },
                        // Expanded, only the top corners stay round so the
                        // content below reads as one card, not a second one.
                        shapes = if (expanded) topShapes else ListItemDefaults.segmentedShapes(index, bundles.size),
                        colors = ListItemDefaults.segmentedColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                        leadingContent = { AppIcon(bundle.source, bundle.iconUrl) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    bundle.version,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Icon(
                                    Icons.Filled.KeyboardArrowDown,
                                    contentDescription = if (expanded) "Collapse" else "Expand",
                                    modifier = Modifier.rotate(chevron),
                                )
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
                }
            }
            // The block is keyed by the bundle and stays in the list while it
            // collapses, so shrinkVertically can play. Sheet content is capped
            // to one screen so opening a 2337-patch bundle does not lay out a
            // 200,000 dp row.
            item(key = "bundle:${bundle.id}:sheet") {
                ExpandSheet(
                    expanded = expanded,
                    bundle = bundle,
                    state = state,
                    refreshing = refreshing,
                    pkg = pkg,
                    onRetry = onRetry,
                    onOpenPatch = onOpenPatch,
                    bottomShape = bottomShape,
                    modifier = itemSpring(),
                )
            }
            item(key = "bundle:${bundle.id}:gap") {
                Spacer(Modifier.height(SegmentGap))
            }
        }
        if (loadingMore) {
            item(key = "bundles:more") {
                LoadingMoreRow()
            }
        }
    }
}

/** One bundle's open content: summary, patch rows, and the close animation. */
@Composable
private fun ExpandSheet(
    expanded: Boolean,
    bundle: Bundle,
    state: Loadable<Patch>,
    refreshing: Boolean,
    pkg: String,
    onRetry: () -> Unit,
    onOpenPatch: (Patch) -> Unit,
    bottomShape: Shape,
    modifier: Modifier = Modifier,
) {
    val rows = if (state is Loadable.Ready) state.page.items else emptyList()
    // Opening a bundle is a quick peek, so only the first screen is drawn at
    // once. The extra rows stay one tap away instead of being silently cut.
    var showAll by remember(bundle.id) { mutableStateOf(false) }
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(
            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            expandFrom = Alignment.Top,
        ) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
        exit = shrinkVertically(
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            shrinkTowards = Alignment.Top,
        ) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
        label = "bundle-sheet",
    ) {
        Column(modifier.fillMaxWidth()) {
            BundleExpansion(
                bundle = bundle,
                state = state,
                refreshing = refreshing,
                pkg = pkg,
                onRetry = onRetry,
                bottomShape = if (rows.isEmpty()) bottomShape else RectangleShape,
            )
            val capped = rows.take(PATCH_PREVIEW)
            // A bundle can list thousands of patches; drawing only the first
            // screen keeps the open instant and stops the layout from blowing
            // up. The rest is never lost: one tap reveals every row.
            if (showAll && rows.size > PATCH_PREVIEW) {
                // Full mode swaps the plain column for a nested lazy list. The
                // rows keep their own scroll, so thousands of patches stay
                // virtualized and the sheet never grows past one screen.
                LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                    itemsIndexed(rows) { index, patch ->
                        Column(Modifier.animateItem(
                            fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                            fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        )) {
                            PatchRow(
                                patch = patch,
                                showApp = pkg.isBlank(),
                                shape = if (index == rows.lastIndex) bottomShape else RectangleShape,
                                onClick = { onOpenPatch(patch) },
                            )
                        }
                    }
                }
            } else {
                capped.forEachIndexed { i, patch ->
                    PatchRow(
                        patch = patch,
                        showApp = pkg.isBlank(),
                        shape = if (i == capped.lastIndex && rows.size <= PATCH_PREVIEW) {
                            bottomShape
                        } else {
                            RectangleShape
                        },
                        onClick = { onOpenPatch(patch) },
                    )
                }
                val hidden = rows.size - capped.size
                if (hidden > 0) {
                    // The registry says how many a bundle holds. The fetched
                    // rows can be fewer (the patch call pages), so never claim
                    // fewer than the real count.
                    val total = maxOf(bundle.patches, rows.size)
                    TextButton(
                        onClick = { showAll = true },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Text(
                            "Show all " + formatCount(total) + " patches",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

/**
 * A quiet row that says more is coming. Bundles show the bar plus a label;
 * apps only the spinner, which is enough and stays out of the way.
 */
@Composable
private fun LoadingMoreRow(label: Boolean = true) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label) {
            LinearProgressIndicator(Modifier.width(72.dp).height(2.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                "Loading more…",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }
}

/**
 * Calls [onEnd] when the last visible row reaches within [threshold] of the
 * list end. It reads [LazyListState.layoutInfo.totalItemsCount] so it stays
 * correct for lists that interleave extra items (the accordion adds a sheet
 * and a gap per bundle). The predicate only flips when the user actually
 * nears the bottom, so a long scroll costs nothing until then.
 */
@Composable
private fun LazyEffect(
    state: LazyListState,
    threshold: Int = 20,
    onEnd: () -> Unit,
) {
    val reached by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) return@derivedStateOf false
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= 0 && total - last <= threshold
        }
    }
    // Keyed on the item count too: if a page fails, `reached` never flips back
    // to false, so without this the bottom would never retry.
    LaunchedEffect(reached, state.layoutInfo.totalItemsCount) {
        if (reached) onEnd()
    }
}

/** Rows follow the Material springs: they slide and fade, never pop. */
@Composable
private fun LazyItemScope.itemSpring(): Modifier = Modifier.animateItem(
    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
)

@Composable
private fun BundleExpansion(
    bundle: Bundle,
    state: Loadable<Patch>,
    refreshing: Boolean,
    pkg: String,
    onRetry: () -> Unit,
    bottomShape: Shape,
) {
    Surface(
        shape = bottomShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(
                Modifier.padding(horizontal = 20.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                BundleActions(bundle = bundle, pkg = pkg)
                if (refreshing) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                when (state) {
                    Loadable.Loading -> {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Loading patches…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is Loadable.Failed -> {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            friendlyError(state.reason),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = onRetry) { Text("Try again") }
                    }
                    is Loadable.Ready -> {
                        val patches = state.page.items
                        Spacer(Modifier.height(12.dp))
                        Text(
                            countText(patches.size, "patch", "patches"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (patches.isEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            Text(
                                "This bundle has no patches for this app.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BundleActions(bundle: Bundle, pkg: String) {
    val context = LocalContext.current
    val repo = bundle.sourceUrl
    val morphe = morpheAddUrl(bundle, pkg)
    if (repo.isBlank() && morphe == null) return
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (repo.isNotBlank()) {
            FilledTonalButton(
                onClick = { openUrl(context, repo) },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Text(if (githubRepo(repo) != null) "GitHub" else "Source", maxLines = 1)
            }
        }
        if (morphe != null) {
            Button(
                onClick = { openUrl(context, morphe) },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Text("Add to Morphe", maxLines = 1)
            }
        }
    }
}

@Composable
private fun PatchRow(
    patch: Patch,
    showApp: Boolean,
    shape: Shape,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(
                Modifier.padding(horizontal = 20.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(
                    patch.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (patch.description.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        patch.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showApp && patch.app.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        patch.app,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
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
        itemsIndexed(bundles, key = { _, bundle -> bundle.id }) { index, bundle ->
            val selected = bundle.id == selectedId
            Column(
                itemSpring(),
            ) {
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
                    leadingContent = { AppIcon(bundle.source, bundle.iconUrl) },
                    supportingContent = {
                        Text(
                            countText(bundle.patches, "patch", "patches"),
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
}

@Composable
private fun PatchFeed(
    patches: List<Patch>,
    onOpen: (Patch) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        // Index in the key: a bundle lists one patch name once per app.
        itemsIndexed(patches, key = { index, patch -> index.toString() }) { index, patch ->
            Column(
                itemSpring(),
            ) {
                SegmentedListItem(
                    onClick = { onOpen(patch) },
                    shapes = ListItemDefaults.segmentedShapes(index, patches.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    supportingContent = { PatchSupporting(patch) },
                ) {
                    Text(
                        patch.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(SegmentGap))
            }
        }
    }
}

@Composable
private fun PatchSupporting(patch: Patch) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (patch.app.isNotEmpty() || patch.pkg.isNotEmpty()) {
            Text(
                if (patch.app.isNotEmpty()) patch.app + " · " + patch.pkg else patch.pkg,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    app: CatalogApp?,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onBack: (() -> Unit)? = null,
    showRefresh: Boolean = true,
    brand: Boolean = false,
) {
    val subtitleFade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 64.dp)
                .padding(
                    start = if (onBack != null) 4.dp else 16.dp,
                    end = if (app != null) 16.dp else 4.dp,
                    top = 6.dp,
                    bottom = 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
            if (app != null) {
                HeaderAppIdentity(
                    app = app,
                    refreshing = refreshing,
                    onRefresh = onRefresh,
                    showRefresh = showRefresh,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = if (onBack != null) 4.dp else 0.dp),
                ) {
                    if (brand) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.ic_logo),
                                contentDescription = null,
                                modifier = Modifier.size(34.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        // Opening an app replaces the title; fade instead of
                        // swapping the glyphs in one frame.
                        Crossfade(
                            targetState = title,
                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            label = "title",
                        ) { text ->
                            Text(
                                text,
                                style = if (onBack == null) {
                                    MaterialTheme.typography.headlineMedium
                                } else {
                                    MaterialTheme.typography.titleLarge
                                },
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    // The subtitle counts a list and empties on detail screens.
                    // Fade it like the title so it never pops between screens.
                    Crossfade(
                        targetState = subtitle,
                        animationSpec = subtitleFade,
                        label = "subtitle",
                    ) { text ->
                        if (text.isNotBlank()) {
                            Text(
                                text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Spacer(Modifier.height(0.dp))
                        }
                    }
                }
                if (showRefresh) {
                    RefreshAction(refreshing = refreshing, onRefresh = onRefresh)
                }
            }
        }
    }
}

/** The app card, compressed into the top bar: logo and name, no counts. */
@Composable
private fun HeaderAppIdentity(
    app: CatalogApp,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    showRefresh: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app.name, app.iconUrl, size = 40.dp, corner = 10.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                app.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showRefresh) {
                RefreshAction(refreshing = refreshing, onRefresh = onRefresh)
            }
        }
    }
}

@Composable
private fun RefreshAction(refreshing: Boolean, onRefresh: () -> Unit) {
    // The refresh glyph keeps turning while a refresh is in flight instead of
    // being swapped for a spinner, so the control reads as one object working.
    // The transition only exists while busy: an idle app must not keep a clock
    // running for an invisible animation.
    // Stays enabled: a disabled IconButton draws the glyph dimmed, which reads
    // as broken exactly when it is supposed to look busy. Taps are ignored.
    IconButton(onClick = { if (!refreshing) onRefresh() }) {
        if (refreshing) {
            val spin = rememberInfiniteTransition(label = "refresh-spin")
            val angle by spin.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = keyframes {
                        durationMillis = 900
                        0f at 0
                        360f at 900
                    },
                    repeatMode = RepeatMode.Restart,
                ),
                label = "refresh-angle",
            )
            Icon(
                Icons.Filled.Refresh,
                contentDescription = "Refresh catalog",
                modifier = Modifier.rotate(angle),
            )
        } else {
            Icon(Icons.Filled.Refresh, contentDescription = "Refresh catalog")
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
private fun AppIcon(
    name: String,
    url: String,
    size: Dp = 44.dp,
    corner: Dp = 12.dp,
) {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf(IconStore.cached(url)) }
    LaunchedEffect(url) {
        if (bitmap == null) {
            // IconStore keeps the download in flight across a fast scroll, so
            // coming back to the row never restarts it.
            bitmap = IconStore.get(context, url)
        }
    }
    Surface(
        modifier = Modifier.size(size),
        shape = RoundedCornerShape(corner),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        // The downloaded icon fades in over the placeholder letter, so the row
        // does not flash as the image arrives.
        Crossfade(
            targetState = bitmap,
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            label = "icon",
        ) { image ->
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        initialOf(name),
                        style = if (size >= 48.dp) {
                            MaterialTheme.typography.headlineSmall
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

