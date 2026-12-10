package com.ryko.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.ryko.app.data.manga.extension.ExtensionPage
import kotlinx.coroutines.flow.distinctUntilChanged

enum class RykoReaderMode {
    WEBTOON,
    HORIZONTAL,
    RTL,
}

/**
 * Native page viewer for verified source pages.
 *
 * This UI deliberately receives already-authorized page URLs. It does not resolve sources,
 * install extensions, or bypass ExtensionSourceEligibility. The caller must obtain pages through
 * the verified extension runtime before opening this screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RykoPageReaderScreen(
    mangaTitle: String,
    chapterTitle: String,
    pages: List<ExtensionPage>,
    initialPage: Int = 0,
    initialMode: RykoReaderMode = RykoReaderMode.WEBTOON,
    onBack: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onPageChanged: (Int) -> Unit,
    onModeChanged: (RykoReaderMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var mode by remember(mangaTitle, chapterTitle) { mutableStateOf(initialMode) }
    val safeInitialPage = initialPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = safeInitialPage,
        pageCount = { pages.size },
    )
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeInitialPage)

    LaunchedEffect(pagerState, mode, pages.size) {
        if (mode != RykoReaderMode.WEBTOON) {
            snapshotFlow { pagerState.currentPage }
                .distinctUntilChanged()
                .collect(onPageChanged)
        }
    }
    LaunchedEffect(listState, mode, pages.size) {
        if (mode == RykoReaderMode.WEBTOON) {
            snapshotFlow { listState.firstVisibleItemIndex }
                .distinctUntilChanged()
                .collect(onPageChanged)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            mangaTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            chapterTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = Color.White.copy(alpha = 0.72f),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Close", color = Color.White) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black),
            )
        },
        bottomBar = {
            ReaderControls(
                mode = mode,
                currentPage = if (mode == RykoReaderMode.WEBTOON) listState.firstVisibleItemIndex else pagerState.currentPage,
                pageCount = pages.size,
                onModeSelected = {
                    mode = it
                    onModeChanged(it)
                },
                onPreviousChapter = onPreviousChapter,
                onNextChapter = onNextChapter,
            )
        },
    ) { insets ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            when {
                pages.isEmpty() -> Text(
                    "No pages are available for this chapter.",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                mode == RykoReaderMode.WEBTOON -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(pages, key = { index, page -> "${page.pageUrl ?: page.imageUrl}#${index}" }) { _, page ->
                            AsyncImage(
                                model = page.imageUrl,
                                contentDescription = "Manga page",
                                modifier = Modifier.fillMaxWidth(),
                                contentScale = ContentScale.FillWidth,
                            )
                        }
                    }
                }
                else -> {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        reverseLayout = mode == RykoReaderMode.RTL,
                        key = { index -> "${pages[index].pageUrl ?: pages[index].imageUrl}#${index}" },
                    ) { index ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            AsyncImage(
                                model = pages[index].imageUrl,
                                contentDescription = "Manga page ${index + 1}",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderControls(
    mode: RykoReaderMode,
    currentPage: Int,
    pageCount: Int,
    onModeSelected: (RykoReaderMode) -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
) {
    Surface(color = Color(0xFF111111), contentColor = Color.White) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (pageCount == 0) "0 / 0" else "${(currentPage + 1).coerceAtMost(pageCount)} / $pageCount",
                    style = MaterialTheme.typography.labelMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onModeSelected(RykoReaderMode.WEBTOON) }) {
                        Text(if (mode == RykoReaderMode.WEBTOON) "● Webtoon" else "Webtoon")
                    }
                    TextButton(onClick = { onModeSelected(RykoReaderMode.HORIZONTAL) }) {
                        Text(if (mode == RykoReaderMode.HORIZONTAL) "● LTR" else "LTR")
                    }
                    TextButton(onClick = { onModeSelected(RykoReaderMode.RTL) }) {
                        Text(if (mode == RykoReaderMode.RTL) "● RTL" else "RTL")
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onPreviousChapter) { Text("Previous chapter") }
                TextButton(onClick = onNextChapter) { Text("Next chapter") }
            }
        }
    }
}
