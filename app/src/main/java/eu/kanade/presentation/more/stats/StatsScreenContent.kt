package eu.kanade.presentation.more.stats

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.MangaCover
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import eu.kanade.presentation.more.stats.data.TopTitle
import eu.kanade.presentation.util.toDurationString
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import kotlinx.coroutines.flow.first

@Composable
fun StatsScreenContent(
    state: StatsScreenState.Success,
    paddingValues: PaddingValues,
    onTitleClick: (Long) -> Unit,
    onCalendarClick: () -> Unit,
    onSessionsClick: () -> Unit,
    onDetailsClick: () -> Unit,
) {
    val data = state.reading
    val context = LocalContext.current
    val totalDuration = remember(data.totalReadDuration) {
        data.totalReadDuration.toDuration(DurationUnit.MILLISECONDS).toDurationString(context, fallback = "0m")
    }
    var selectedRange by remember { mutableStateOf("30D") }
    var titleSort by remember { mutableStateOf("Time") }
    var selectedCalendarDay by remember { mutableStateOf<Long?>(null) }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val rangeDays = when (selectedRange) {
        "7D" -> 7L
        "30D" -> 30L
        "90D" -> 90L
        "1Y" -> 365L
        else -> Long.MAX_VALUE
    }
    val rangeStart = if (rangeDays == Long.MAX_VALUE) LocalDate.MIN else today.minusDays(rangeDays - 1)
    val filteredSessions = remember(data.sessionActivity, selectedRange) {
        data.sessionActivity.filter { session ->
            val date = Instant.ofEpochMilli(session.startedAtMillis).atZone(zone).toLocalDate()
            !date.isAfter(today) && (rangeDays == Long.MAX_VALUE || !date.isBefore(rangeStart))
        }
    }
    val filteredDays = remember(data.activityDays, selectedRange) {
        data.activityDays.filter { rangeDays == Long.MAX_VALUE || it.epochDay >= rangeStart.toEpochDay() }
    }
    val filteredWeekdays = remember(filteredDays) {
        val totals = filteredDays.groupBy {
            LocalDate.ofEpochDay(it.epochDay).dayOfWeek.value
        }.mapValues { (_, days) -> days.sumOf { it.durationMs } }
        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").mapIndexed { index, label ->
            label to (totals[index + 1] ?: 0L)
        }
    }
    val filteredHours = remember(filteredSessions) {
        val counts = filteredSessions.groupBy { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).hour }
            .mapValues { (_, items) -> items.size }
        (0..23).map { it to (counts[it] ?: 0) }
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
                Text(
                    "LIFETIME READING TIME",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(totalDuration, style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Accumulated from finalized reading sessions",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricPill("Sessions", data.sessionCount.toString())
                    MetricPill("Active days", data.activeDays.toString())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricCard("Tracked chapters", data.chaptersRead.toString(), Modifier.weight(1f))
                    MetricCard("Tracked session time", trackedDuration, Modifier.weight(1f))
                }
            }
        }
        SectionCard("Reading activity", "Tracked reading time • choose a period") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("7D", "30D", "90D", "1Y", "All").forEach { option ->
                    FilterChip(
                        selected = selectedRange == option,
                        onClick = { selectedRange = option },
                        label = { Text(option) },
                    )
                }
            }
            ActivityChart(filteredDays)
        }
        SectionCard("Activity calendar", "Last year • tap a day for its recorded time") {
            ActivityCalendar(data.activityDays, selectedCalendarDay, onDaySelected = { selectedCalendarDay = it })
            Text(
                "View full calendar  →",
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onCalendarClick).padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        SectionCard("Reading sessions", "Your recorded reading sessions") {
            Text(
                "${data.detailedSessions.size} recorded sessions",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "View session history  →",
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onSessionsClick).padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        SectionCard("Weekly pattern", "Tracked reading time by weekday • selected period") {
            DurationBarChart(filteredWeekdays)
        }
        SectionCard(
            "When you read",
            "Session starts by local hour • selected period",
        ) { HourlyChart(filteredHours) }
        SectionCard("Library insights", "Explore the status and genre mix of titles with reading history") {
            Text(
                "View statistics details  →",
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDetailsClick).padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        SectionCard("Title engagement", "Explore and rank titles from saved reading history") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("Time", "Chapters", "Recent").forEach { option ->
                    FilterChip(
                        selected = titleSort == option,
                        onClick = { titleSort = option },
                        label = { Text(option) },
                    )
                }
            }
            val rankedTitles = when (titleSort) {
                "Chapters" -> data.allTitles.sortedByDescending { it.historyChapters }
                "Recent" -> data.allTitles.sortedByDescending { it.lastReadAtMillis ?: 0L }
                else -> data.allTitles.sortedByDescending { it.durationMs }
            }
            if (rankedTitles.isEmpty()) {
                Text(
                    "Titles will appear here after reading history is recorded.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                rankedTitles.forEachIndexed { index, title ->
                    TitleRow(index + 1, title, onClick = { onTitleClick(title.mangaId) })
                }
            }
        }
        SectionCard("Data coverage", "How these statistics are calculated") {
            Text(
                "Lifetime time and title rankings use saved chapter history. Daily, weekday and hourly charts use " +
                    "tracked sessions collected after session tracking was added. Older history cannot be assigned " +
                    "to exact days.",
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
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun ActivityChart(activity: List<eu.kanade.presentation.more.stats.data.ActivityDay>) {
    val context = LocalContext.current
    val bucketSize = if (activity.size > 45) 7 else 1
    val buckets = remember(activity, bucketSize) {
        activity.chunked(bucketSize).map { days ->
            Triple(days.first().dayLabel, days.last().dayLabel, days.sumOf { it.durationMs })
        }
    }
    var selectedBucket by remember(activity) { mutableStateOf<Int?>(null) }
    val maxDuration = buckets.maxOfOrNull { it.third }?.coerceAtLeast(1L) ?: 1L
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().height(132.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            buckets.forEachIndexed { index, bucket ->
                Column(
                    Modifier.weight(1f).height(132.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .clickable { selectedBucket = if (selectedBucket == index) null else index },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    val targetHeight = if (bucket.third == 0L) {
                        4.dp
                    } else {
                        (12f + bucket.third.toFloat() / maxDuration.toFloat() * 82f).dp
                    }
                    val barHeight by animateDpAsState(targetHeight, label = "reading-activity-bar")
                    Box(
                        Modifier.fillMaxWidth(if (selectedBucket == index) 0.82f else 0.62f)
                            .height(barHeight)
                            .clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp))
                            .background(
                                if (selectedBucket == index) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.primary,
                            ),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        bucket.first.take(1),
                        fontSize = 11.sp,
                        color = if (selectedBucket == index) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        selectedBucket?.let { index ->
            val bucket = buckets[index]
            val period = if (bucket.first == bucket.second) bucket.first else "${bucket.first} – ${bucket.second}"
            Text(
                "$period · " + bucket.third.toDuration(DurationUnit.MILLISECONDS)
                    .toDurationString(context, fallback = "0m"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        } ?: Text(
            "Tap a bar to inspect its tracked reading time.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DurationBarChart(values: List<Pair<String, Long>>) {
    val max = values.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        values.forEach { (label, duration) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surface),
                ) {
                    Box(Modifier.fillMaxWidth((duration.toFloat() / max.toFloat()).coerceIn(0f, 1f))
                        .height(9.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary))
                }
                Text(
                    duration.toDuration(DurationUnit.MILLISECONDS)
                        .toDurationString(LocalContext.current, fallback = "0m"),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun HourlyChart(activity: List<Pair<Int, Int>>) {
    val max = activity.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    Row(
        Modifier.fillMaxWidth().height(112.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        activity.forEach { item ->
            Column(
                Modifier.weight(1f).height(112.dp),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth(0.75f)
                    .height(if (item.second == 0) 3.dp else (5f + 70f * item.second / max).dp)
                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                    .background(
                        MaterialTheme.colorScheme.primary.copy(
                            alpha = if (item.second == 0) 0.25f else 1f,
                        ),
                    ),
                )
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        listOf("00", "06", "12", "18", "23").forEach { hour ->
            Text(
                text = hour,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


@Composable
fun ActivityCalendar(
    days: List<eu.kanade.presentation.more.stats.data.ActivityDay>,
    selectedDay: Long?,
    onDaySelected: (Long) -> Unit,
) {
    val today = remember { LocalDate.now() }
    val firstYear = remember(days, today) {
        days.minOfOrNull { LocalDate.ofEpochDay(it.epochDay).year } ?: today.year
    }
    var selectedYear by remember { mutableStateOf(today.year) }
    val yearDays = remember(days) { days.associateBy { it.epochDay } }
    val yearStart = LocalDate.of(selectedYear, 1, 1)
    val yearEnd = if (selectedYear == today.year) today else LocalDate.of(selectedYear, 12, 31)
    val calendarStart = yearStart.minusDays((yearStart.dayOfWeek.value - 1).toLong())
    val calendarEnd = yearEnd.plusDays((7 - yearEnd.dayOfWeek.value).toLong())
    val weeks = remember(calendarStart, calendarEnd) {
        val count = java.time.temporal.ChronoUnit.WEEKS.between(calendarStart, calendarEnd).toInt()
        (0..count).map { week -> (0..6).map { day -> calendarStart.plusDays((week * 7L) + day) } }
    }
    val maxDuration = remember(yearDays, selectedYear, weeks) {
        weeks.flatten().filter { it.year == selectedYear }
            .maxOfOrNull { yearDays[it.toEpochDay()]?.durationMs ?: 0L }
            ?.coerceAtLeast(1L) ?: 1L
    }
    val formatter = remember { DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault()) }
    val calendarScrollState = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(selectedYear, weeks, today) {
        if (selectedYear == today.year) {
            val currentWeek = weeks.indexOfFirst { week ->
                week.any { it.year == today.year && it.month == today.month }
            }
            if (currentWeek > 0) {
                val target = with(density) { (currentWeek * 15).dp.roundToPx() }
                snapshotFlow { calendarScrollState.maxValue }.first { it > 0 }
                calendarScrollState.animateScrollTo(target.coerceAtMost(calendarScrollState.maxValue))
            }
        } else {
            calendarScrollState.scrollTo(0)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                "‹",
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = selectedYear > firstYear) { selectedYear-- }
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.titleLarge,
                color = if (selectedYear > firstYear) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
            )
            Text(selectedYear.toString(), style = MaterialTheme.typography.titleMedium)
            Text(
                "›",
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = selectedYear < today.year) { selectedYear++ }
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.titleLarge,
                color = if (selectedYear < today.year) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(calendarScrollState),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Column(
                Modifier.padding(top = 18.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                listOf("M", "", "W", "", "F", "", "").forEach { label ->
                    Box(Modifier.size(width = 12.dp, height = 12.dp), contentAlignment = Alignment.Center) {
                        Text(label, fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            weeks.forEach { week ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val monthLabel = week.firstOrNull { it.dayOfMonth == 1 && it.year == selectedYear }
                        ?.month?.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)?.take(3)
                    Box(Modifier.height(15.dp).width(12.dp), contentAlignment = Alignment.CenterStart) {
                        if (monthLabel != null) {
                            Text(monthLabel, fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    week.forEach { date ->
                        val inYear = date.year == selectedYear && !date.isAfter(today)
                        val activity = yearDays[date.toEpochDay()]
                        val duration = if (inYear) activity?.durationMs ?: 0L else 0L
                        val intensity = (duration.toFloat() / maxDuration).coerceIn(0f, 1f)
                        val alpha = if (!inYear) 0f else if (duration == 0L) 0.10f else 0.22f + intensity * 0.78f
                        Box(
                            Modifier.size(12.dp).clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha))
                                .then(if (inYear) Modifier.clickable { onDaySelected(date.toEpochDay()) } else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selectedDay == date.toEpochDay()) {
                                Box(
                                    Modifier.size(8.dp).clip(RoundedCornerShape(1.dp))
                                        .background(MaterialTheme.colorScheme.onPrimary),
                                )
                            }
                        }
                    }
                }
            }
        }
        selectedDay?.let { epochDay ->
            val date = LocalDate.ofEpochDay(epochDay)
            if (date.year == selectedYear) {
                val activity = yearDays[epochDay]
                val duration = activity?.durationMs ?: 0L
                Text(
                    "${date.format(formatter)} · " +
                        duration.toDuration(DurationUnit.MILLISECONDS)
                            .toDurationString(LocalContext.current, fallback = "0m") +
                        if (duration > 0L) " · reading activity" else " · no tracked reading",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Less", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf(0.10f, 0.35f, 0.60f, 0.85f, 1f).forEach { alpha ->
                Box(
                    Modifier.size(11.dp).clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha)),
                )
            }
            Text("More", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TitleRow(rank: Int, title: TopTitle, onClick: () -> Unit) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            rank.toString().padStart(2, '0'),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleMedium,
        )
        MangaCover.Book(
            title.manga,
            modifier = Modifier.width(48.dp),
            contentDescription = title.title,
            shape = RoundedCornerShape(7.dp),
            onClick = onClick,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            Text(
                "${title.historyChapters} history chapters",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(title.durationMs.toDuration(DurationUnit.MILLISECONDS).toDurationString(context, fallback = "0m"),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
