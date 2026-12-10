package com.ryko.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ryko.app.data.manga.MangaDatabase
import com.ryko.app.data.manga.MangaSourceEntity
import com.ryko.app.data.manga.extension.InstalledExtensionRegistry
import com.ryko.app.data.manga.extension.InstalledMangaExtension

@Composable
fun ReaderHomeScreen(
    onManageExtensions: () -> Unit,
) {
    val context = LocalContext.current
    val dao = remember(context) { MangaDatabase.get(context).mangaDao() }
    val registry = remember(context, dao) { InstalledExtensionRegistry(context, dao) }
    val library by dao.observeLibrary().collectAsState(initial = emptyList())
    val allSources by dao.observeSources(null).collectAsState(initial = emptyList())
    var installed by remember { mutableStateOf<List<InstalledMangaExtension>>(emptyList()) }
    var scanning by remember { mutableStateOf(true) }
    var selectedSection by remember { mutableStateOf("Library") }
    var libraryQuery by remember { mutableStateOf("") }
    var favouritesOnly by remember { mutableStateOf(false) }

    LaunchedEffect(registry) {
        scanning = true
        installed = runCatching { registry.scanAndSync().filter { it.verifiedSafe } }
            .getOrDefault(emptyList())
        scanning = false
    }

    val verifiedPackages = installed.map { it.packageName }.toSet()
    val availableSources = allSources.filter {
        it.packageName in verifiedPackages && it.isInstalled && it.isEnabled && !it.isNsfw
    }.sortedWith(compareBy({ it.language.lowercase() }, { it.name.lowercase() }))

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        Column(
            modifier = Modifier.fillMaxSize().padding(insets)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Reader", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Discover manga, manage sources and continue reading.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                    ) {
                        androidx.compose.foundation.layout.Box(Modifier.padding(12.dp)) {
                            androidx.compose.material3.Icon(
                                Icons.Filled.MenuBook,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Yōkai-compatible reader", style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(
                            "Ryko's in-app manga reading workspace",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Library", "Sources").forEach { section ->
                    val selected = selectedSection == section
                    Surface(
                        onClick = { selectedSection = section },
                        shape = RoundedCornerShape(22.dp),
                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Text(
                            section,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (selectedSection == "Library") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Your manga", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Text("${library.size}", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(
                    value = libraryQuery,
                    onValueChange = { libraryQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { androidx.compose.material3.Icon(Icons.Filled.Search, contentDescription = null) },
                    placeholder = { Text("Search your library") },
                    shape = RoundedCornerShape(18.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false to "All", true to "Favourites").forEach { (favourite, label) ->
                        val selected = favouritesOnly == favourite
                        Surface(
                            onClick = { favouritesOnly = favourite },
                            shape = RoundedCornerShape(20.dp),
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Text(
                                label,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                                    else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                val visibleLibrary = library.filter { manga ->
                    (!favouritesOnly || manga.isFavourite) &&
                        (libraryQuery.isBlank() ||
                            manga.title.contains(libraryQuery.trim(), ignoreCase = true) ||
                            manga.author.orEmpty().contains(libraryQuery.trim(), ignoreCase = true) ||
                            manga.genres.contains(libraryQuery.trim(), ignoreCase = true))
                }
                if (library.isEmpty()) {
                    EmptyReaderCard(
                        icon = Icons.Filled.Bookmarks,
                        title = "Your library is empty",
                        description = "Manga you add from supported sources will appear here.",
                        action = "Manage sources",
                        onAction = onManageExtensions,
                    )
                } else if (visibleLibrary.isEmpty()) {
                    EmptyReaderCard(
                        icon = Icons.Filled.Search,
                        title = "No matching manga",
                        description = "Try another title, author or genre, or switch back to All.",
                        action = "Show all manga",
                        onAction = {
                            libraryQuery = ""
                            favouritesOnly = false
                        },
                    )
                } else {
                    visibleLibrary.forEach { manga ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(manga.title, modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (manga.isFavourite) {
                                        Text("FAVOURITE", style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                Text(
                                    listOfNotNull(manga.author, manga.status.takeIf { it != "UNKNOWN" }).joinToString(" · ")
                                        .ifBlank { "Saved manga" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (manga.genres.isNotBlank()) {
                                    Text(manga.genres, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Verified SAFE sources", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Text("${availableSources.size}", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (scanning) {
                    CircularProgressIndicator()
                } else if (availableSources.isEmpty()) {
                    EmptyReaderCard(
                        icon = Icons.Filled.Search,
                        title = "No active sources yet",
                        description = "Install an extension from a trusted repository. Ryko only lists extensions that pass its verification and SAFE checks.",
                        action = "Manage extensions",
                        onAction = onManageExtensions,
                    )
                } else {
                    availableSources.forEach { source ->
                        SourceRow(source)
                    }
                }
                OutlinedButton(onClick = onManageExtensions, modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.Icon(Icons.Filled.Extension, contentDescription = null)
                    Text(" Manage extensions")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SourceRow(source: MangaSourceEntity) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(source.language.uppercase(), modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(source.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(source.packageName, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("SAFE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun EmptyReaderCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    action: String,
    onAction: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onAction) { Text(action) }
        }
    }
}
