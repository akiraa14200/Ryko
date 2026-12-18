package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.tachiyomi.source.Source
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.ArrowBack
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.ChevronRight
import mihon.icons.materialsymbols.rounded.Language
import mihon.icons.materialsymbols.rounded.MenuBook
import mihon.icons.materialsymbols.rounded.Search

/**
 * Overlay picker hosted by the AniList details screen. Keeping it in the same
 * screen composition preserves the details page behind the transparent dialog.
 */
@Composable
fun ExtensionSearchDialog(
    searchQuery: String,
    onDismiss: () -> Unit,
    onOpenManga: (tachiyomi.domain.manga.model.Manga) -> Unit,
) {
    val viewModel =
        assistedMetroViewModel<GlobalSearchViewModel, GlobalSearchViewModel.Factory> {
            create(initialQuery = searchQuery, initialExtensionFilter = null)
        }
    val state by viewModel.state.collectAsState()
    var selectedSource by remember { mutableStateOf<Source?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.setSourceFilter(SourceFilter.All)
    }

    val matchingSources = state.items.filter { (_, result) ->
        result is SearchItemResult.Success && result.result.isNotEmpty()
    }.toList()
    val colors = MaterialTheme.colorScheme

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 720.dp),
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainerHigh,
            tonalElevation = 8.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = selectedSource != null,
                        transitionSpec = {
                            (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { -it / 4 })
                                .togetherWith(fadeOut(tween(120)) + slideOutHorizontally(tween(180)) { it / 4 })
                        },
                        label = "extension-picker-back",
                    ) { showBack ->
                        if (showBack) {
                            IconButton(onClick = { selectedSource = null }) {
                                Icon(MaterialSymbols.Rounded.ArrowBack, "Back to extensions")
                            }
                        } else {
                            Icon(
                                MaterialSymbols.Rounded.Search,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.padding(horizontal = 10.dp).size(25.dp),
                            )
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            selectedSource?.name ?: "Choose an extension",
                            color = colors.onSurface,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (selectedSource == null) "Extensions with matching manga" else "Select the matching entry",
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(MaterialSymbols.Rounded.Close, "Close")
                    }
                }

                Spacer(Modifier.height(14.dp))
                Surface(
                    color = colors.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(MaterialSymbols.Rounded.MenuBook, null, tint = colors.primary, modifier = Modifier.size(20.dp))
                        Text(
                            searchQuery,
                            color = colors.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                AnimatedContent(
                    targetState = selectedSource,
                    transitionSpec = {
                        (fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 5 })
                            .togetherWith(
                                fadeOut(tween(140)) +
                                    slideOutHorizontally(tween(200)) { -it / 5 },
                            ).using(SizeTransform(clip = false))
                    },
                    label = "extension-picker-content",
                ) { source ->
                    if (source == null) {
                        val pending = state.items.values.count { it is SearchItemResult.Loading }
                        when {
                            matchingSources.isEmpty() && (state.total == 0 || pending > 0) -> PickerLoading()
                            matchingSources.isEmpty() -> PickerEmpty(
                                title = "No matching extensions",
                                message = "No installed extension returned this manga. Try another title spelling.",
                            )
                            else -> Column {
                                Row(
                                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "MATCHING EXTENSIONS",
                                        color = colors.onSurfaceVariant,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp,
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        "${matchingSources.size} found",
                                        color = colors.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                LazyColumn(
                                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                                    verticalArrangement = Arrangement.spacedBy(9.dp),
                                ) {
                                    items(matchingSources, key = { it.first.id }) { (sourceItem, result) ->
                                        val count = (result as? SearchItemResult.Success)?.result?.size ?: 0
                                        AnimatedVisibility(
                                            visible = true,
                                            enter = fadeIn(tween(220)) +
                                                slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 8 },
                                        ) {
                                            ExtensionResultCard(
                                                title = sourceItem.name,
                                                subtitle = sourceItem.lang,
                                                trailing = "$count matches",
                                                icon = MaterialSymbols.Rounded.Language,
                                                onClick = { selectedSource = sourceItem },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        when (val result = state.items[source]) {
                            SearchItemResult.Loading, null -> PickerLoading()
                            is SearchItemResult.Error -> PickerEmpty(
                                title = "Couldn't search this extension",
                                message = result.throwable.message ?: "Please try again.",
                            )
                            is SearchItemResult.Success -> {
                                if (result.result.isEmpty()) {
                                    PickerEmpty("No entries found", "This extension returned no matching entries.")
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                                        verticalArrangement = Arrangement.spacedBy(9.dp),
                                    ) {
                                        items(result.result, key = { it.id }) { manga ->
                                            AnimatedVisibility(
                                                visible = true,
                                                enter = fadeIn(tween(220)) +
                                                    slideInHorizontally(tween(260)) { it / 10 },
                                            ) {
                                                Surface(
                                                    modifier = Modifier.fillMaxWidth()
                                                        .animateContentSize()
                                                        .clickable { onOpenManga(manga) },
                                                    color = colors.surfaceContainer,
                                                    shape = RoundedCornerShape(18.dp),
                                                ) {
                                                    Row(
                                                        Modifier.padding(14.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                    ) {
                                                        Box(
                                                            Modifier.size(48.dp, 66.dp)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .background(colors.surfaceVariant),
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            Icon(
                                                                MaterialSymbols.Rounded.MenuBook,
                                                                contentDescription = null,
                                                                tint = colors.primary,
                                                                modifier = Modifier.size(25.dp),
                                                            )
                                                        }
                                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                            Text(
                                                                manga.title,
                                                                color = colors.onSurface,
                                                                fontSize = 14.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            Text(
                                                                source.name,
                                                                color = colors.onSurfaceVariant,
                                                                fontSize = 11.sp,
                                                            )
                                                        }
                                                        Icon(
                                                            MaterialSymbols.Rounded.ChevronRight,
                                                            contentDescription = "Open entry",
                                                            tint = colors.primary,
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
            }
        }
    }
}

@Composable
private fun ExtensionResultCard(
    title: String,
    subtitle: String,
    trailing: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().animateContentSize().clickable(onClick = onClick),
        color = colors.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(colors.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = colors.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(subtitle, color = colors.onSurfaceVariant, fontSize = 12.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(trailing, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Icon(MaterialSymbols.Rounded.ChevronRight, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun PickerLoading() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(vertical = 38.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = colors.primary, strokeWidth = 3.dp)
            Spacer(Modifier.height(12.dp))
            Text("Searching installed extensions…", color = colors.onSurfaceVariant, fontSize = 13.sp)
        }
    }
}

@Composable
private fun PickerEmpty(
    title: String,
    message: String,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(MaterialSymbols.Rounded.Search, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(30.dp))
        Text(title, color = colors.onSurface, fontWeight = FontWeight.SemiBold)
        Text(message, color = colors.onSurfaceVariant, fontSize = 12.sp)
    }
}
