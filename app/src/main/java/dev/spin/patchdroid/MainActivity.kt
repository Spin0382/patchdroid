@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.spin.patchdroid

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
private const val UPDATE_FAILED = "Couldn’t update. Showing saved data."
private val AppIconCache = object : LruCache<String, ImageBitmap>(256) {}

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

private data class PatchView(val patch: Patch, val bundle: Bundle?)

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
    var patchesState by remember { mutableStateOf<Loadable<Patch>>(Loadable.Loading) }
    var appsLoadedFor by remember { mutableStateOf<String?>(null) }
    var bundlesLoadedFor by remember { mutableStateOf<String?>(null) }
    var patchesLoadedFor by remember { mutableStateOf<String?>(null) }

    var appsOffset by remember { mutableStateOf(0) }
    var appsHasMore by remember { mutableStateOf(false) }
    var appsLoadingMore by remember { mutableStateOf(false) }
    var appsMoreFailed by remember { mutableStateOf(false) }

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
                if (!refreshStale || cache.isFresh(cached.savedAt)) return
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
                if (isActive) refreshingTab = false
            }
        }
    }

    fun loadApps(force: Boolean = false, refreshStale: Boolean = false, notify: Boolean = false) {
        val q = appliedQuery
        if (!force && appsLoadedFor == q && appsState is Loadable.Ready) return
        appsLoadingMore = false
        appsMoreFailed = false
        val cached = cache.apps(q)
        if (cached != null) {
            appsOffset = cached.page.items.size
            appsHasMore = appsOffset < cached.page.total
        }
        loadTab(
            force = force,
            refreshStale = refreshStale,
            notify = notify,
            cached = cached,
            previousReady = appsState is Loadable.Ready,
            setState = { appsState = it },
            fetch = {
                Catalog.apps(q).also { page ->
                    appsOffset = page.items.size
                    appsHasMore = appsOffset < page.total
                }
            },
            save = { cache.saveApps(q, it) },
            markLoaded = { appsLoadedFor = q },
        )
    }

    fun loadMoreApps() {
        if (appsLoadingMore || appsMoreFailed || !appsHasMore) return
        val state = appsState as? Loadable.Ready ?: return
        if (appsOffset >= state.page.total) {
            appsHasMore = false
            return
        }
        val q = appliedQuery
        val offset = appsOffset
        appsLoadingMore = true
        scope.launch {
            try {
                val page = Catalog.apps(q, offset)
                if (isActive && q == appliedQuery) {
                    val current = (appsState as? Loadable.Ready)?.page?.items.orEmpty()
                    val seen = current.mapTo(HashSet()) { it.pkg }
                    val merged = current + page.items.filter { seen.add(it.pkg) }
                    appsState = Loadable.Ready(CatalogPage(merged, page.total))
                    appsOffset = offset + page.items.size
                    appsHasMore = page.items.isNotEmpty() && appsOffset < page.total
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isActive && q == appliedQuery) appsMoreFailed = true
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
        loadTab(
            force = force,
            refreshStale = refreshStale,
            notify = notify,
            cached = cache.bundles(q, pkg),
            previousReady = bundlesState is Loadable.Ready,
            setState = { bundlesState = it },
            fetch = { Catalog.search(q, pkg) },
            save = { cache.saveBundles(q, pkg, it) },
            markLoaded = { bundlesLoadedFor = key },
        )
    }

    fun loadAllPatches(force: Boolean = false, refreshStale: Boolean = false, notify: Boolean = false) {
        val q = appliedQuery
        if (!force && patchesLoadedFor == q && patchesState is Loadable.Ready) return
        loadTab(
            force = force,
            refreshStale = refreshStale,
            notify = notify,
            cached = cache.patches(q),
            previousReady = patchesState is Loadable.Ready,
            setState = { patchesState = it },
            fetch = { Catalog.allPatches(q) },
            save = { cache.savePatches(q, it) },
            markLoaded = { patchesLoadedFor = q },
        )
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
            Tab.AllPatches -> loadAllPatches(force, refreshStale, notify)
        }
    }

    fun loadAppBundles(app: CatalogApp, force: Boolean = false, notify: Boolean = false) {
        val cached = cache.bundles("", app.pkg)
        val previous = appDetailState is Loadable.Ready
        if (!force) {
            if (cached != null) {
                appDetailState = Loadable.Ready(cached.page)
                if (cache.isFresh(cached.savedAt)) return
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
    ) {
        val cached = cache.detail(bundle.id, pkg)
        val previous = if (appMode) appBundleState is Loadable.Ready else detailState is Loadable.Ready
        if (!force) {
            if (cached != null) {
                if (appMode) appBundleState = Loadable.Ready(cached.page) else detailState = Loadable.Ready(cached.page)
                if (cache.isFresh(cached.savedAt)) return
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
        loadBundlePatches(bundle, pkg, appMode = true)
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
        query = ""
        appliedQuery = ""
        if (tab == Tab.Bundles) open = null
        focusManager.clearFocus()
        loadCurrentTab(tab, refreshStale = false)
    }

    fun search(current: Tab) {
        appliedQuery = query
        if (current == Tab.Bundles) open = null
        focusManager.clearFocus()
        loadCurrentTab(current, refreshStale = true)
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
        appDetail = null
        appBundle = null
        patchView = null
        detailPackage = null
        searchJob.value?.cancel()
        detailJob.value?.cancel()
        appJob.value?.cancel()
        appBundleJob.value?.cancel()
        refreshingTab = false
        refreshingDetail = false
        refreshingApp = false
        refreshingAppBundle = false
        focusManager.clearFocus()
        loadCurrentTab(next, refreshStale = false)
    }

    fun refresh() {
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

    val bundlePage = (bundlesState as? Loadable.Ready)?.page
    val latestBundleItems = latestBundles(bundlePage?.items.orEmpty())
    val visibleBundles = latestBundleItems
        .filter { bundle -> formats.isEmpty() || formats.any { bundle.format.startsWith(it) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= DetailBreakpoint
        val showingPatch = patchView != null
        val showingApp = appDetail != null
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
                Tab.AllPatches -> patchesStatus(patchesState, appliedQuery)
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

        Scaffold(
            topBar = {
                PageHeader(
                    title = pageTitle,
                    subtitle = pageSubtitle,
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
                if (showSearch) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        placeholder = { Text(searchHint(tab)) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { clearQuery() }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(28.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                search(tab)
                                focusManager.clearFocus()
                            },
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

                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when {
                        showingPatch -> PatchDetailPane(
                            patch = patchView!!.patch,
                            bundle = patchView!!.bundle,
                            modifier = Modifier.fillMaxSize(),
                        )
                        showingApp -> AppDetailPane(
                            app = appDetail!!,
                            state = appDetailState,
                            expanded = appBundle,
                            patches = appBundleState,
                            refreshingPatches = refreshingAppBundle,
                            onRetry = { loadAppBundles(appDetail!!, force = true) },
                            onToggleBundle = { openAppBundle(it) },
                            onRetryPatches = {
                                appBundle?.let {
                                    loadBundlePatches(
                                        it,
                                        appDetail?.pkg,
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
                        else -> when (tab) {
                            Tab.Apps -> AppsPane(
                                state = appsState,
                                query = appliedQuery,
                                hasMore = appsHasMore,
                                loadingMore = appsLoadingMore,
                                moreFailed = appsMoreFailed,
                                onLoadMore = {
                                    appsMoreFailed = false
                                    loadMoreApps()
                                },
                                onRetry = { loadApps(force = true) },
                                onClearQuery = { clearQuery() },
                                onOpenApp = { openApp(it) },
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
                                    )
                                }
                            }
                            Tab.AllPatches -> PatchesPane(
                                state = patchesState,
                                query = appliedQuery,
                                onRetry = { loadAllPatches(force = true) },
                                onClearQuery = { clearQuery() },
                                onOpenPatch = { patchView = PatchView(it, null) },
                            )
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
    hasMore: Boolean,
    loadingMore: Boolean,
    moreFailed: Boolean,
    onLoadMore: () -> Unit,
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
                        hasMore = hasMore,
                        loadingMore = loadingMore,
                        moreFailed = moreFailed,
                        onLoadMore = onLoadMore,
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
    onOpenPatch: (Patch) -> Unit,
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
                        showContext = true,
                        onOpen = onOpenPatch,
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
    accordion: Boolean = false,
    expandedId: String? = null,
    patches: Loadable<Patch> = Loadable.Loading,
    refreshingPatches: Boolean = false,
    pkg: String = "",
    onRetryPatches: () -> Unit = onRetry,
    onOpenPatch: (Patch) -> Unit = {},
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
                    appName = null,
                    onToggle = onOpen,
                    onRetry = onRetryPatches,
                    onOpenPatch = onOpenPatch,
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
                            icon = Icons.Filled.Build,
                            title = "No patches in this bundle",
                            message = "This release doesn’t list any patches.",
                        )
                    } else {
                        PatchFeed(
                            patches = patches,
                            showContext = false,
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
        Surface(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(app.name, app.iconUrl, size = 56.dp, corner = 18.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        countText(app.patchCount, "patch", "patches"),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        app.pkg,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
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
                    appName = app.name,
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
    var linkedState by remember(patch.bundleId) { mutableStateOf(bundle) }
    LaunchedEffect(patch.bundleId) {
        if (linkedState == null && patch.bundleId.isNotBlank()) {
            linkedState = Catalog.bundle(patch.bundleId)
        }
    }
    val linked = linkedState ?: bundle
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
    hasMore: Boolean,
    loadingMore: Boolean,
    moreFailed: Boolean,
    onLoadMore: () -> Unit,
    onOpen: (CatalogApp) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        itemsIndexed(apps, key = { _, app -> app.pkg }) { index, app ->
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
        if (hasMore) {
            item(key = "apps-more") {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (moreFailed) {
                        FilledTonalButton(onClick = onLoadMore) { Text("Retry") }
                    } else {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        LaunchedEffect(apps.size) {
                            if (!loadingMore) onLoadMore()
                        }
                    }
                }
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
    appName: String?,
    onToggle: (Bundle) -> Unit,
    onRetry: () -> Unit,
    onOpenPatch: (Patch) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        bundles.forEachIndexed { index, bundle ->
            val expanded = expandedId == bundle.id
            item(key = "bundle:${bundle.id}") {
                Column {
                    SegmentedListItem(
                        onClick = { onToggle(bundle) },
                        shapes = ListItemDefaults.segmentedShapes(index, bundles.size),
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
                                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                    contentDescription = if (expanded) "Collapse" else "Expand",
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
                    if (!expanded) Spacer(Modifier.height(SegmentGap))
                }
            }
            if (expanded) {
                item(key = "expansion:${bundle.id}") {
                    Box(Modifier.padding(top = 6.dp)) {
                        BundleExpansion(
                            bundle = bundle,
                            state = state,
                            refreshing = refreshing,
                            pkg = pkg,
                            appName = appName,
                            onRetry = onRetry,
                        )
                    }
                }
                if (state is Loadable.Ready && state.page.items.isNotEmpty()) {
                    itemsIndexed(
                        state.page.items,
                        key = { patchIndex, patch -> "${bundle.id}:${patch.name}:$patchIndex" },
                    ) { _, patch ->
                        PatchRow(
                            patch = patch,
                            showApp = appName == null,
                            onClick = { onOpenPatch(patch) },
                            modifier = Modifier.padding(vertical = 1.dp),
                        )
                    }
                }
                item(key = "gap:${bundle.id}") { Spacer(Modifier.height(SegmentGap)) }
            }
        }
    }
}

@Composable
private fun BundleExpansion(
    bundle: Bundle,
    state: Loadable<Patch>,
    refreshing: Boolean,
    pkg: String,
    appName: String?,
    onRetry: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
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
                        countText(patches.size, "patch", "patches") +
                            if (appName != null) " for $appName" else "",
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
            ) {
                Text(if (githubRepo(repo) != null) "GitHub" else "Source", maxLines = 1)
            }
        }
        if (morphe != null) {
            Button(
                onClick = { openUrl(context, morphe) },
                modifier = Modifier.weight(1f),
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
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

@Composable
private fun PatchFeed(
    patches: List<Patch>,
    showContext: Boolean,
    onOpen: (Patch) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        itemsIndexed(patches, key = { index, patch -> patch.pkg + ":" + patch.name + ":" + index }) { index, patch ->
            SegmentedListItem(
                onClick = { onOpen(patch) },
                shapes = ListItemDefaults.segmentedShapes(index, patches.size),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                supportingContent = { PatchSupporting(patch, showContext) },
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

@Composable
private fun PatchSupporting(patch: Patch, showContext: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (showContext && (patch.app.isNotEmpty() || patch.pkg.isNotEmpty())) {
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
                maxLines = if (showContext) 1 else 2,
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
    onBack: (() -> Unit)? = null,
    showRefresh: Boolean = true,
    brand: Boolean = false,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 64.dp)
                .padding(start = if (onBack != null) 4.dp else 16.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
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
                    Text(
                        title,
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
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (showRefresh) {
                if (refreshing) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                } else {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh catalog")
                    }
                }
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
private fun AppIcon(
    name: String,
    url: String,
    size: Dp = 44.dp,
    corner: Dp = 12.dp,
) {
    var bitmap by remember(url) { mutableStateOf(AppIconCache.get(url)) }
    LaunchedEffect(url) {
        if (bitmap == null && url.isNotBlank()) {
            val loaded = withContext(Dispatchers.IO) { downloadIcon(url) }
            if (loaded != null) AppIconCache.put(url, loaded)
            bitmap = loaded
        }
    }
    Surface(
        modifier = Modifier.size(size),
        shape = RoundedCornerShape(corner),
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