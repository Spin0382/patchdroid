@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.spin.patchdroid

import android.os.Bundle as AndroidBundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: AndroidBundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PatchDroidTheme { App() } }
    }
}

private val FORMATS = listOf("ReVanced", "Morphe", "Reseam")

private enum class Tab(val label: String, val icon: ImageVector) {
    Apps("Apps", Icons.Filled.Home),
    Bundles("Bundles", Icons.AutoMirrored.Filled.List),
    AllPatches("All Patches", Icons.Filled.Build),
}

// Space kept clear above the floating toolbar so the last row stays reachable.
private val ToolbarClearance = 104.dp
private val SegmentGap = 2.dp

@Composable
private fun App() {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(Tab.Apps) }
    var bundles by remember { mutableStateOf<List<Bundle>>(emptyList()) }
    var apps by remember { mutableStateOf<List<CatalogApp>>(emptyList()) }
    var allPatches by remember { mutableStateOf<List<Patch>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<Bundle?>(null) }
    var patches by remember { mutableStateOf<List<Patch>>(emptyList()) }
    var formats by remember { mutableStateOf(setOf<String>()) }

    fun search(current: Tab = tab) {
        scope.launch {
            loading = true
            error = null
            val q = query
            when (current) {
                Tab.Bundles -> runCatching { Catalog.search(q) }
                    .onSuccess { bundles = it }
                    .onFailure { error = it.message ?: "catalog unavailable" }
                Tab.Apps -> runCatching { Catalog.apps(q) }
                    .onSuccess { apps = it }
                    .onFailure { error = it.message ?: "catalog unavailable" }
                Tab.AllPatches -> runCatching { Catalog.allPatches(q) }
                    .onSuccess { allPatches = it }
                    .onFailure { error = it.message ?: "catalog unavailable" }
            }
            loading = false
        }
    }

    fun openBundle(b: Bundle) {
        open = b
        patches = emptyList()
        scope.launch {
            loading = true
            error = null
            runCatching { Catalog.patches(b.id) }
                .onSuccess { patches = it }
                .onFailure { error = it.message ?: "catalog unavailable" }
            loading = false
        }
    }

    BackHandler(enabled = open != null && tab == Tab.Bundles) { open = null }

    val visible = bundles.filter { b ->
        formats.isEmpty() || formats.any { f -> b.format.startsWith(f) }
    }

    val count = when (tab) {
        Tab.Apps -> apps.size
        Tab.Bundles -> bundles.size
        Tab.AllPatches -> allPatches.size
    }
    val subtitle = when (tab) {
        Tab.Apps -> "$count apps"
        Tab.Bundles -> "$count bundles"
        Tab.AllPatches -> "$count patches"
    }

    Scaffold(
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("Patches") },
                subtitle = { Text(subtitle) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            SearchBar(
                query = query,
                onQueryChange = { query = it },
                onSearch = { search() },
                active = false,
                onActiveChange = {},
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("App, package or bundle") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            ) {}

            if (tab == Tab.Bundles) {
                FormatFilter(
                    selected = formats,
                    onToggle = { f -> formats = if (f in formats) formats - f else formats + f },
                )
            }

            if (loading) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    LoadingIndicator(Modifier.size(48.dp))
                }
            }

            error?.let {
                Text(
                    text = "Could not load the catalog. Search again to retry.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth >= 720.dp
                when (tab) {
                    Tab.Apps -> AppList(apps, "No apps match this search.", Modifier.fillMaxSize())
                    Tab.AllPatches -> PatchFeed(
                        if (error == null) allPatches else emptyList(),
                        "No patches match this search.",
                        Modifier.fillMaxSize(),
                    )
                    Tab.Bundles -> if (wide) {
                        Row(Modifier.fillMaxSize()) {
                            BundleList(
                                visible,
                                "No bundles match these filters.",
                                open?.id,
                                Modifier.weight(0.42f),
                            ) { openBundle(it) }
                            PatchList(open, patches, wide = true, Modifier.weight(0.58f))
                        }
                    } else if (open == null) {
                        BundleList(visible, "No bundles match these filters.", null, Modifier.fillMaxSize()) { openBundle(it) }
                    } else {
                        PatchList(open, patches, wide = false, Modifier.fillMaxSize()) { open = null }
                    }
                }

                HorizontalFloatingToolbar(
                    expanded = true,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp),
                ) {
                    Tab.entries.forEach { t ->
                        ToggleButton(
                            checked = tab == t,
                            onCheckedChange = {
                                if (tab != t) {
                                    tab = t
                                    open = null
                                    search(t)
                                }
                            },
                            icon = { Icon(t.icon, contentDescription = null) },
                        ) {
                            Text(t.label)
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) { search() }
}

@Composable
private fun FormatFilter(selected: Set<String>, onToggle: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        FORMATS.forEachIndexed { index, f ->
            ToggleButton(
                checked = f in selected,
                onCheckedChange = { onToggle(f) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    FORMATS.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.weight(1f),
            ) { Text(f) }
        }
    }
}

@Composable
private fun AppList(apps: List<CatalogApp>, emptyText: String, modifier: Modifier) {
    if (apps.isEmpty()) {
        EmptyState(emptyText, modifier)
        return
    }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = ToolbarClearance),
    ) {
        itemsIndexed(apps, key = { _, a -> a.pkg }) { index, a ->
            SegmentedListItem(
                onClick = {},
                shapes = ListItemDefaults.segmentedShapes(index, apps.size),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                supportingContent = {
                    Text(
                        a.pkg,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingContent = {
                    Text(
                        "${a.patchCount} patches",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                Text(a.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(SegmentGap))
        }
    }
}

@Composable
private fun PatchFeed(patches: List<Patch>, emptyText: String, modifier: Modifier) {
    if (patches.isEmpty()) {
        EmptyState(emptyText, modifier)
        return
    }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = ToolbarClearance),
    ) {
        itemsIndexed(patches) { index, p ->
            SegmentedListItem(
                onClick = {},
                shapes = ListItemDefaults.segmentedShapes(index, patches.size),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                supportingContent = { PatchSupporting(p) },
                trailingContent = {
                    Text(
                        p.versions,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(SegmentGap))
        }
    }
}

@Composable
private fun PatchSupporting(p: Patch) {
    Column {
        if (p.app.isNotEmpty()) {
            Text(
                "${p.app}  ·  ${p.pkg}",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (p.description.isNotEmpty()) {
            Text(
                p.description,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmptyState(text: String, modifier: Modifier) {
    Box(modifier.padding(bottom = ToolbarClearance), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BundleList(
    bundles: List<Bundle>,
    emptyText: String,
    selectedId: String?,
    modifier: Modifier,
    onClick: (Bundle) -> Unit,
) {
    if (bundles.isEmpty()) {
        EmptyState(emptyText, modifier)
        return
    }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = ToolbarClearance),
    ) {
        itemsIndexed(bundles, key = { _, b -> b.id }) { index, b ->
            SegmentedListItem(
                onClick = { onClick(b) },
                shapes = ListItemDefaults.segmentedShapes(index, bundles.size),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = if (b.id == selectedId) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ),
                supportingContent = {
                    Text(
                        text = "${b.format}  ·  ${b.patches} patches  ·  ${b.created}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingContent = {
                    Text(b.version, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                },
            ) {
                Text(b.source, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(SegmentGap))
        }
    }
}

@Composable
private fun PatchList(
    bundle: Bundle?,
    patches: List<Patch>,
    wide: Boolean,
    modifier: Modifier,
    onBack: () -> Unit = {},
) {
    if (bundle == null) {
        EmptyState("Select a bundle to see its patches.", modifier)
        return
    }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!wide) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
            Column(Modifier.padding(start = if (wide) 16.dp else 0.dp)) {
                Text(bundle.source, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${bundle.version}  ·  ${bundle.format}  ·  ${patches.size} patches",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = ToolbarClearance),
        ) {
            itemsIndexed(patches) { index, p ->
                SegmentedListItem(
                    onClick = {},
                    shapes = ListItemDefaults.segmentedShapes(index, patches.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    supportingContent = { PatchSupporting(p) },
                    trailingContent = {
                        Text(
                            p.versions,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                ) {
                    Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(SegmentGap))
            }
        }
    }
}
