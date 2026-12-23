package eu.kanade.tachiyomi.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.more.stats.data.TopTitle
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.toDurationString
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import tachiyomi.presentation.core.components.material.Scaffold

private data class InsightBucket(
    val label: String,
    val count: Int,
    val durationMs: Long,
    val color: Color,
    val titles: List<TopTitle>,
)

class StatsInsightsScreen(
    private val titles: List<TopTitle>,
) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        var view by remember { mutableStateOf("Status") }
        var selectedBucket by remember { mutableStateOf<String?>(null) }
        var comparisonMetric by remember { mutableStateOf("Time") }
        val statusBuckets = remember(titles) {
            val labels = listOf(
                "Ongoing", "Completed", "Licensed", "Publishing finished",
                "Cancelled", "On hiatus", "Unknown",
            )
            val colors = listOf(
                Color(0xFF54C9B5), Color(0xFF5D9CEC), Color(0xFF9B83E8),
                Color(0xFFE6B45C), Color(0xFFE47F87), Color(0xFF58B8D8), Color(0xFF89919D),
            )
            val codes = listOf(1L, 2L, 3L, 4L, 5L, 6L, 0L)
            labels.mapIndexed { index, label ->
                val matching = titles.filter { (it.manga?.status ?: 0L) == codes[index] }
                InsightBucket(label, matching.size, matching.sumOf { it.durationMs }, colors[index], matching)
            }.filter { it.count > 0 }
        }
        val sourceBuckets = remember(titles) {
            val palette = listOf(
                Color(0xFF54C9B5), Color(0xFF5D9CEC), Color(0xFF9B83E8),
                Color(0xFFE6B45C), Color(0xFFE47F87), Color(0xFF58B8D8),
                Color(0xFFB18ACB),
            )
            titles.groupBy { it.sourceName.ifBlank { "Unknown source" } }
                .entries.sortedByDescending { entry -> entry.value.sumOf { it.durationMs } }
                .mapIndexed { index, entry ->
                    val matching = entry.value.distinctBy { it.mangaId }
                    InsightBucket(
                        entry.key,
                        matching.size,
                        matching.sumOf { it.durationMs },
                        palette[index % palette.size],
                        matching,
                    )
                }
        }
        val genreBuckets = remember(titles) {
            val palette = listOf(
                Color(0xFF54C9B5), Color(0xFF5D9CEC), Color(0xFF9B83E8),
                Color(0xFFE6B45C), Color(0xFFE47F87), Color(0xFF58B8D8), Color(0xFFB18ACB),
            )
            val grouped = titles.flatMap { title ->
                (title.manga?.genre.orEmpty()).distinct().map { it to title }
            }.groupBy({ it.first }, { it.second })
            grouped.entries.sortedByDescending { it.value.size }.take(12).mapIndexed { index, entry ->
                val matching = entry.value.distinctBy { it.mangaId }
                InsightBucket(
                    entry.key,
                    matching.size,
                    matching.sumOf { it.durationMs },
                    palette[index % palette.size],
                    matching,
                )
            }
        }
        val buckets = when (view) {\n            "Status" -> statusBuckets\n            "Genres" -> genreBuckets\n            else -> sourceBuckets\n        }
        val visibleBuckets = buckets.filter { selectedBucket == null || it.label == selectedBucket }
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(title = "Statistics details", navigateUp = navigator::pop, scrollBehavior = scrollBehavior)
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Library breakdown", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Based on titles with saved reading history. Genre and source groups use saved title metadata.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Status", "Genres", "Sources").forEach { option ->
                        FilterChip(
                            selected = view == option,
                            onClick = { view = option; selectedBucket = null },
                            label = { Text(option) },
                        )
                    }
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text("${titles.size} titles with reading history", style = MaterialTheme.typography.titleMedium)
                        if (buckets.isEmpty()) {
                            Text(
                                "Not enough title metadata to build this chart.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            InsightDonut(buckets)
                            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                buckets.forEach { bucket ->
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                selectedBucket = if (selectedBucket == bucket.label) null else bucket.label
                                            }
                                            .padding(vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                                    ) {
                                        Box(Modifier.size(10.dp).clip(CircleShape).background(bucket.color))
                                        Text(
                                            bucket.label,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Text(bucket.count.toString(), style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            if (titles.isEmpty()) "0%" else "${(bucket.count * 100 / titles.size)}%",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (selectedBucket == null) "Titles in this library" else selectedBucket!!,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (selectedBucket == null) {
                            "${visibleBuckets.sumOf { it.titles.size }} grouped entries"
                        } else {
                            "${visibleBuckets.sumOf { it.titles.size }} titles"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val listedTitles = if (selectedBucket == null) {
                    titles.sortedByDescending { it.durationMs }
                } else {
                    visibleBuckets.flatMap { it.titles }.distinctBy { it.mangaId }.sortedByDescending { it.durationMs }
                }
                if (listedTitles.isEmpty()) {
                    Text("No titles match this breakdown.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val maxDuration = listedTitles.maxOfOrNull { it.durationMs }?.coerceAtLeast(1L) ?: 1L
                    listedTitles.forEachIndexed { index, title ->
                        InsightTitleRow(index + 1, title, maxDuration)
                    }
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Engagement comparison", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Compare the leading titles in this selection.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Time", "Chapters").forEach { option ->
                                FilterChip(
                                    selected = comparisonMetric == option,
                                    onClick = { comparisonMetric = option },
                                    label = { Text(option) },
                                )
                            }
                        }
                        val comparisonTitles = listedTitles
                            .sortedByDescending {
                                if (comparisonMetric == "Time") it.durationMs else it.historyChapters.toLong()
                            }.take(5)
                        val maxValue = comparisonTitles.maxOfOrNull {
                            if (comparisonMetric == "Time") it.durationMs else it.historyChapters.toLong()
                        }?.coerceAtLeast(1L) ?: 1L
                        if (comparisonTitles.isEmpty()) {
                            Text(
                                "No title data available for comparison.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            comparisonTitles.forEachIndexed { index, title ->
                                val value = if (comparisonMetric == "Time") {
                                    title.durationMs
                                } else {
                                    title.historyChapters.toLong()
                                }
                                val fraction = (value.toFloat() / maxValue.toFloat()).coerceIn(0f, 1f)
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "${index + 1}. ${title.title}",
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        Text(
                                            if (comparisonMetric == "Time") {
                                                value.toDuration(DurationUnit.MILLISECONDS).toDurationString(
                                                    androidx.compose.ui.platform.LocalContext.current,
                                                    fallback = "0m",
                                                )
                                            } else {
                                                "$value chapters"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Box(
                                        Modifier.fillMaxWidth()
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    ) {
                                        Box(
                                            Modifier.fillMaxWidth(fraction)
                                                .height(7.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun InsightDonut(buckets: List<InsightBucket>) {
    val total = buckets.sumOf { it.count }.coerceAtLeast(1)
    Canvas(Modifier.size(190.dp).padding(8.dp)) {
        var start = -90f
        val stroke = size.minDimension * 0.19f
        buckets.forEach { bucket ->
            val sweep = bucket.count.toFloat() / total * 360f
            drawArc(
                color = bucket.color,
                startAngle = start,
                sweepAngle = (sweep - 1.5f).coerceAtLeast(0.5f),
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Butt),
            )
            start += sweep
        }
    }
}

@Composable
private fun InsightTitleRow(rank: Int, title: TopTitle, maxDuration: Long) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val duration = title.durationMs
        .toDuration(DurationUnit.MILLISECONDS)
        .toDurationString(context, fallback = "0m")
    val engagement = (title.durationMs.toFloat() / maxDuration.toFloat()).coerceIn(0f, 1f)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Text(
                "#$rank",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
            MangaCover.Book(
                title.manga,
                modifier = Modifier.width(54.dp),
                contentDescription = title.title,
                shape = RoundedCornerShape(8.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${title.historyChapters} chapters",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(duration, style = MaterialTheme.typography.labelMedium)
                }
                Box(
                    Modifier.fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        Modifier.fillMaxWidth(engagement)
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}
