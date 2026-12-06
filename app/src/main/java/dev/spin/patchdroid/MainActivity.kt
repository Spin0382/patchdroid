package dev.spin.patchdroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PatchDroidTheme { App() } }
    }
}

private val FORMATS = listOf("ReVanced", "Morphe", "Legacy")

@Composable
private fun App() {
    val scope = rememberCoroutineScope()
    val query = rememberTextFieldState("")
    var bundles by remember { mutableStateOf<List<Bundle>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<Bundle?>(null) }
    var patches by remember { mutableStateOf<List<Patch>>(emptyList()) }
    var formats by remember { mutableStateOf(setOf<String>()) }

    fun search() {
        scope.launch {
            loading = true
            error = null
            runCatching { Catalog.search(query.text.toString()) }
                .onSuccess { bundles = it }
                .onFailure { error = it.message ?: "catalog unavailable" }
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

    val visible = bundles.filter { b ->
        formats.isEmpty() || FORMATS.any { f -> formats.contains(f) && b.format.startsWith(f) }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Text("Patches", style = MaterialTheme.typography.headlineSmall)
            })
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            SearchBar(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                inputField = {
                    SearchBarDefaults.InputField(
                        query = query,
                        onSearch = { search() },
                        expanded = false,
                        onExpandedChange = {},
                        placeholder = { Text("App, package or bundle") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    )
                },
                expanded = false,
                onExpandedChange = {},
            ) {}

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FORMATS.forEach { f ->
                    FilterChip(
                        selected = formats.contains(f),
                        onClick = {
                            formats = if (formats.contains(f)) formats - f else formats + f
                        },
                        label = { Text(f) },
                    )
                }
            }

            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

            error?.let {
                Text(
                    text = "Catalog unavailable. Pull the search to retry.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
            }

            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth >= 720.dp
                if (wide) {
                    Row(Modifier.fillMaxSize()) {
                        BundleList(visible, open?.id, Modifier.weight(0.45f)) { openBundle(it) }
                        HorizontalDivider(Modifier.fillMaxHeight().width(1.dp))
                        PatchList(open, patches, wide = true, Modifier.weight(0.55f))
                    }
                } else if (open == null) {
                    BundleList(visible, null, Modifier.fillMaxSize()) { openBundle(it) }
                } else {
                    PatchList(open, patches, wide = false, Modifier.fillMaxSize()) { open = null }
                }
            }
        }
    }

    LaunchedEffect(Unit) { search() }
}

@Composable
private fun BundleList(
    bundles: List<Bundle>,
    selectedId: String?,
    modifier: Modifier,
    onClick: (Bundle) -> Unit,
) {
    LazyColumn(modifier, contentPadding = PaddingValues(vertical = 8.dp)) {
        items(bundles, key = { it.id }) { b ->
            ListItem(
                headlineContent = { Text(b.source, fontWeight = FontWeight.SemiBold) },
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
                colors = if (b.id == selectedId)
                    ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                else ListItemDefaults.colors(),
                modifier = Modifier.clickable { onClick(b) },
            )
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
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("Pick a bundle", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            items(patches) { p ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            p.name,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            p.versions,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        listOf(p.app, p.pkg).filter { it.isNotEmpty() }.joinToString("  "),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (p.description.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            p.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
    }
}
