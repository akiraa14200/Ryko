package eu.kanade.tachiyomi.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.more.stats.ActivityCalendar
import eu.kanade.presentation.more.stats.data.ActivityDay
import eu.kanade.presentation.more.stats.data.DetailedSession
import eu.kanade.presentation.more.stats.data.TopTitle
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.toDurationString
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import tachiyomi.presentation.core.components.material.Scaffold

class StatsTitleAnalyticsScreen(
    private val title: TopTitle,
    private val sessions: List<DetailedSession>,
) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = androidx.compose.ui.platform.LocalContext.current
        val total = title.durationMs.toDuration(DurationUnit.MILLISECONDS)
            .toDurationString(context, fallback = "0m")
        val sessionTime = sessions.sumOf { it.durationMs }.toDuration(DurationUnit.MILLISECONDS)
            .toDurationString(context, fallback = "0m")
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(title = "Title analytics", navigateUp = navigator::pop, scrollBehavior = scrollBehavior)
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        title.manga?.let {
                            MangaCover.Book(it, modifier = Modifier.width(76.dp), contentDescription = title.title)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(title.title, style = MaterialTheme.typography.titleLarge)
                            Text("$total saved reading time", style = MaterialTheme.typography.bodyMedium)
                            Text("${title.historyChapters} chapters in history", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "Open title  →",
                                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                    .clickable { navigator.push(MangaScreen(title.mangaId)) }.padding(vertical = 5.dp),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AnalyticsMetric("Sessions", sessions.size.toString(), Modifier.weight(1f))
                    AnalyticsMetric("Tracked time", sessionTime, Modifier.weight(1f))
                }
                AnalyticsSection("Recent reading sessions") {
                    if (sessions.isEmpty()) {
                        Text(
                            "No tracked sessions are available for this title yet. Saved chapter history is still included above.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        sessions.sortedByDescending { it.startedAtMillis }.forEach { session ->
                            SessionRow(session)
                        }
                    }
                }
            }
        }
    }
}

class StatsCalendarScreen(
    private val days: List<ActivityDay>,
) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        var selectedDay by remember { mutableStateOf<Long?>(null) }
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(title = "Activity calendar", navigateUp = navigator::pop, scrollBehavior = scrollBehavior)
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Your recorded reading activity by day. The calendar opens at the current month.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ActivityCalendar(days, selectedDay, onDaySelected = { selectedDay = it })
            }
        }
    }
}

class StatsSessionHistoryScreen(
    private val sessions: List<DetailedSession>,
) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(title = "Reading sessions", navigateUp = navigator::pop, scrollBehavior = scrollBehavior)
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "${sessions.size} recorded sessions · newest first",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (sessions.isEmpty()) {
                    Text(
                        "No reading sessions have been recorded yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    sessions.sortedByDescending { it.startedAtMillis }.forEach { session ->
                        SessionRow(session)
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun AnalyticsSection(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SessionRow(session: DetailedSession) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, d MMM yyyy · h:mm a", Locale.getDefault()) }
    val date = remember(session.startedAtMillis, zone) {
        Instant.ofEpochMilli(session.startedAtMillis).atZone(zone).format(dateFormatter)
    }
    val duration = session.durationMs.toDuration(DurationUnit.MILLISECONDS).toDurationString(context, fallback = "0m")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(session.mangaTitle, style = MaterialTheme.typography.bodyMedium)
        Text("Chapter ID ${session.chapterId} · $date", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            buildString {
                append(duration)
                if (session.pageCount > 0) append(" · ${session.pageCount} pages")
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    Spacer(Modifier.height(1.dp))
}
