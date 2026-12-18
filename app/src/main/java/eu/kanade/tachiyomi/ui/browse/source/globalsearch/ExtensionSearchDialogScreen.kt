package eu.kanade.tachiyomi.ui.browse.source.globalsearch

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.manga.MangaScreen

/**
 * Compact global extension picker for the AniList manga Read action.
 * It reuses the app's existing GlobalSearchViewModel and source search pipeline.
 */
class ExtensionSearchDialogScreen(
    private val searchQuery: String,
) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel =
            assistedMetroViewModel<GlobalSearchViewModel, GlobalSearchViewModel.Factory> {
                create(initialQuery = searchQuery, initialExtensionFilter = null)
            }
        val state by viewModel.state.collectAsState()
        var selectedSource by remember { mutableStateOf<eu.kanade.tachiyomi.source.Source?>(null) }

        LaunchedEffect(viewModel) {
            // Search all enabled installed sources, not only pinned sources.
            viewModel.setSourceFilter(SourceFilter.All)
        }

        val matchingSources = state.items.filter { (_, result) ->
            result is SearchItemResult.Success && result.result.isNotEmpty()
        }.toList()
        val colors = MaterialTheme.colorScheme

        Dialog(onDismissRequest = { navigator.pop() }) {
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(max = 720.dp),
                shape = RoundedCornerShape(26.dp),
                color = colors.surfaceContainerHigh,
                tonalElevation = 8.dp,
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (selectedSource != null) {
                            Text(
                                "‹",
                                modifier = Modifier.clickable { selectedSource = null }.padding(end = 2.dp),
                                color = colors.primary,
                                fontSize = 30.sp,
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                selectedSource?.name ?: "Choose an extension",
                                color = colors.onSurface,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (selectedSource == null) {
                                    "Searching installed extensions for this manga"
                                } else {
                                    "Choose a result to open it in the reader"
                                },
                                color = colors.onSurfaceVariant,
                                fontSize = 13.sp,
                            )
                        }
                        Text(
                            "✕",
                            modifier = Modifier.clickable { navigator.pop() }.padding(4.dp),
                            color = colors.onSurfaceVariant,
                            fontSize = 20.sp,
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(
                        searchQuery,
                        color = colors.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(12.dp))

                    if (selectedSource == null) {
                        val pending = state.items.values.count { it is SearchItemResult.Loading }
                        if (matchingSources.isEmpty() && (state.total == 0 || pending > 0)) {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 28.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = colors.primary)
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        "Searching extensions…",
                                        color = colors.onSurfaceVariant,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        } else if (matchingSources.isEmpty()) {
                            Text(
                                "No matching entries found in the available extensions.",
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 18.dp),
                            )
                        } else {
                            Text(
                                "${matchingSources.size} extension(s) found",
                                color = colors.primary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 530.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(matchingSources, key = { it.first.id }) { (source, result) ->
                                    val count = (result as? SearchItemResult.Success)?.result?.size ?: 0
                                    Surface(
                                        modifier = Modifier.fillMaxWidth().clickable { selectedSource = source },
                                        color = colors.surfaceContainer,
                                        shape = RoundedCornerShape(18.dp),
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    source.name,
                                                    color = colors.onSurface,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 15.sp,
                                                )
                                                Text(
                                                    source.lang,
                                                    color = colors.onSurfaceVariant,
                                                    fontSize = 12.sp,
                                                )
                                            }
                                            Text(
                                                "$count result(s)  ›",
                                                color = colors.primary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        val result = state.items[selectedSource]
                        when (result) {
                            SearchItemResult.Loading, null -> Box(
                                Modifier.fillMaxWidth().padding(vertical = 28.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = colors.primary)
                            }
                            is SearchItemResult.Error -> Text(
                                result.throwable.message ?: "This extension search failed.",
                                color = colors.error,
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                            is SearchItemResult.Success -> {
                                if (result.result.isEmpty()) {
                                    Text("No entries found.", color = colors.onSurfaceVariant)
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxWidth().heightIn(max = 530.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        items(result.result, key = { it.id }) { manga ->
                                            Surface(
                                                modifier = Modifier.fillMaxWidth().clickable {
                                                    navigator.push(MangaScreen(manga.id, true))
                                                },
                                                color = colors.surfaceContainer,
                                                shape = RoundedCornerShape(16.dp),
                                            ) {
                                                Row(
                                                    Modifier.padding(12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                ) {
                                                    Box(
                                                        Modifier.size(48.dp, 66.dp)
                                                            .background(
                                                                colors.surfaceVariant,
                                                                RoundedCornerShape(8.dp),
                                                            ),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text("▤", color = colors.onSurfaceVariant, fontSize = 22.sp)
                                                    }
                                                    Text(
                                                        manga.title,
                                                        modifier = Modifier.weight(1f),
                                                        color = colors.onSurface,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text("›", color = colors.primary, fontSize = 24.sp)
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
