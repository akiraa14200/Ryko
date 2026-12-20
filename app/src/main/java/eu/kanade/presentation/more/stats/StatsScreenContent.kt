package eu.kanade.presentation.more.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.MangaCover
import tachiyomi.domain.manga.model.Manga
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.more.stats.data.DailyActivity
import eu.kanade.presentation.more.stats.data.HourlyActivity
import eu.kanade.presentation.more.stats.data.TopTitle
import eu.kanade.presentation.more.stats.data.WeekdayActivity
import eu.kanade.presentation.util.toDurationString
import kotlin.time.DurationUnit
import kotlin.time.toDuration

@Composable
fun StatsScreenContent(
    state: StatsScreenState.Success,
    paddingValues: PaddingValues,
    onTitleClick: (Long) -> Unit,
) {
    val data = state.reading
    val context = LocalContext.current
    val totalDuration = remember(data.totalReadDuration) {
        data.totalReadDuration.toDuration(DurationUnit.MILLISECONDS).toDurationString(context, fallback = "0m")
    }
    val trackedDuration = remember(data.trackedDuration) {
        data.trackedDuration.toDuration(DurationUnit.MILLISECONDS).toDurationString(context, fallback = "0m")
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(paddingValues)
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("LIFETIME READING TIME", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(totalDuration, style = MaterialTheme.typography.headlineLarge)
                Text("Accumulated from saved chapter history", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricPill("Sessions", data.sessionCount.toString())
                    MetricPill("Active days", data.activeDays.toString())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricCard("Chapters in history", data.chaptersRead.toString(), Modifier.weight(1f))
                    MetricCard("Tracked session time", trackedDuration, Modifier.weight(1f))
                }
            }
        }
        SectionCard("Reading activity", "Last 7 days • tracked sessions") { ActivityChart(data.dailyActivity) }
        SectionCard("Weekly pattern", "Total tracked reading time by weekday") {
            DurationBarChart(data.weekdayActivity.map { it.dayLabel to it.durationMs })
        }
        SectionCard("When you read", "Session starts by local hour") { HourlyChart(data.hourlyActivity) }
        SectionCard("Title engagement", "All titles ranked by saved history duration") {
            if (data.allTitles.isEmpty()) {
                Text("Titles will appear here after reading history is recorded.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                data.allTitles.forEachIndexed { index, title -> TitleRow(index + 1, title, onClick = { onTitleClick(title.mangaId) }) }
            }
        }
        SectionCard("Data coverage", "How these statistics are calculated") {
            Text(
                "Lifetime time and title rankings use saved chapter history. Daily, weekday and hourly charts use tracked sessions collected after session tracking was added. Older history cannot be assigned to exact days.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
private fun MetricPill(label: String, value: String) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun ActivityChart(activity: List<DailyActivity>) {
    val maxDuration = activity.maxOfOrNull { it.durationMs }?.coerceAtLeast(1L) ?: 1L
    Row(Modifier.fillMaxWidth().height(132.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Bottom) {
        activity.forEach { day ->
            Column(Modifier.weight(1f).height(132.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                val barHeight = if (day.durationMs == 0L) 4.dp else (12f + day.durationMs.toFloat() / maxDuration.toFloat() * 82f).dp
                Box(Modifier.fillMaxWidth(0.62f).height(barHeight)
                    .clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp))
                    .background(MaterialTheme.colorScheme.primary))
                Spacer(Modifier.height(8.dp))
                Text(day.dayLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DurationBarChart(values: List<Pair<String, Long>>) {
    val max = values.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        values.forEach { (label, duration) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface)) {
                    Box(Modifier.fillMaxWidth((duration.toFloat() / max.toFloat()).coerceIn(0f, 1f))
                        .height(9.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary))
                }
                Text(duration.toDuration(DurationUnit.MILLISECONDS).toDurationString(LocalContext.current, fallback = "0m"), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun HourlyChart(activity: List<HourlyActivity>) {
    val max = activity.maxOfOrNull { it.sessionCount }?.coerceAtLeast(1) ?: 1
    Row(Modifier.fillMaxWidth().height(112.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        activity.forEach { item ->
            Column(Modifier.weight(1f).height(112.dp), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth(0.75f)
                    .height(if (item.sessionCount == 0) 3.dp else (5f + 70f * item.sessionCount / max).dp)
                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = if (item.sessionCount == 0) 0.25f else 1f)))
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("00", "06", "12", "18", "23").forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TitleRow(rank: Int, title: TopTitle, onClick: () -> Unit) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(rank.toString().padStart(2, '0'), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        MangaCover.Book(title.manga, modifier = Modifier.width(48.dp), contentDescription = title.title, shape = RoundedCornerShape(7.dp), onClick = onClick)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            Text("${title.historyChapters} history chapters", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(title.durationMs.toDuration(DurationUnit.MILLISECONDS).toDurationString(context, fallback = "0m"),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
