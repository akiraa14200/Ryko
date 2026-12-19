// ktlint-disable standard:max-line-length
package eu.kanade.tachiyomi.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import android.app.Activity
import android.graphics.Color as AndroidColor
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.ExtensionSearchDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mihon.app.di.appGraph
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class AniListDetailsScreen(
    private val mediaId: Int,
    private val mediaType: String,
) : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        var media by remember(mediaId, mediaType) { mutableStateOf<JsonObject?>(null) }
        var loading by remember(mediaId, mediaType) { mutableStateOf(true) }
        var error by remember(mediaId, mediaType) { mutableStateOf<String?>(null) }
        var selectedTab by remember { mutableStateOf("Overview") }
        var synopsisExpanded by remember(mediaId, mediaType) { mutableStateOf(false) }
        var showExtensionPicker by remember(mediaId, mediaType) { mutableStateOf(false) }
        val detailScrollState = rememberScrollState()

        LaunchedEffect(mediaId, mediaType) {
            loading = true
            error = null
            try {
                media = withContext(Dispatchers.IO) {
                    val query = """
                        query RykoMediaDetails(${'$'}id: Int!, ${'$'}type: MediaType!) {
                          Media(id: ${'$'}id, type: ${'$'}type) {
                            id title { english romaji native } coverImage { extraLarge large } bannerImage
                            description(asHtml: false) format status episodes chapters volumes duration
                            season seasonYear startDate { year month day } endDate { year month day }
                            averageScore meanScore popularity favourites source genres synonyms
                            externalLinks { site url icon type }
                            studios(isMain: true) { nodes { name } }
                            tags { name rank isMediaSpoiler }
                            rankings { rank type context }
                            stats { scoreDistribution { score amount } statusDistribution { status amount } }
                            trailer { id site thumbnail }
                            characters(perPage: 20, sort: ROLE) { edges { role node { id name { full } image { large } } voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } } }
                            relations { edges { relationType node { id title { english romaji } coverImage { large } } } }
                            recommendations(perPage: 8) { nodes { mediaRecommendation { id title { english romaji } coverImage { large } } } }
                          }
                        }
                    """.trimIndent()
                    val variables = buildJsonObject {
                        put("id", JsonPrimitive(mediaId))
                        put("type", JsonPrimitive(mediaType))
                    }
                    val body = buildJsonObject {
                        put("query", JsonPrimitive(query))
                        put("variables", variables)
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val text = response.body?.string().orEmpty()
                        val root = runCatching {
                            Json { ignoreUnknownKeys = true }.parseToJsonElement(text).jsonObject
                        }.getOrElse {
                            throw IllegalStateException("AniList returned an unreadable response (${response.code})")
                        }
                        val apiError = runCatching {
                            root["errors"]?.jsonArray?.firstOrNull()?.jsonObject
                                ?.get("message")?.jsonPrimitive?.contentOrNull
                        }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(
                                apiError?.let { "AniList: $it" } ?: "AniList request failed (${response.code})",
                            )
                        }
                        root["data"]?.jsonObject?.get("Media")?.jsonObject
                            ?: throw IllegalStateException("AniList did not return this title")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load title details"
            } finally {
                loading = false
            }
        }

        val colors = MaterialTheme.colorScheme
        SideEffect {
            (context as? Activity)?.window?.let { window ->
                window.statusBarColor = AndroidColor.TRANSPARENT
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
            }
        }
        Column(
            Modifier.fillMaxSize().background(colors.background).windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                media == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(error ?: "Unable to load details", color = colors.error)
                }
                else -> {
                    val data = media!!
                    Column(Modifier.fillMaxSize().verticalScroll(detailScrollState)) {
                        Box(Modifier.fillMaxWidth().height(410.dp).background(colors.background)) {
                            val banner = data.string("bannerImage")
                            AsyncImage(
                                banner ?: data.coverUrl(),
                                data.titleText(),
                                Modifier.fillMaxWidth().height(252.dp).align(Alignment.TopCenter),
                                contentScale = ContentScale.Crop,
                            )
                            // Blend the lower edge quickly into the native app background.
                            Box(
                                Modifier.fillMaxWidth().height(320.dp).align(Alignment.TopCenter).background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.42f to colors.background.copy(alpha = 0.04f),
                                        0.78f to colors.background.copy(alpha = 0.88f),
                                        1f to colors.background,
                                    ),
                                ),
                            )
                            Surface(
                                modifier = Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 12.dp)
                                    .size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.78f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            AsyncImage(
                                data.coverUrl(),
                                data.titleText(),
                                Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 8.dp).width(138.dp).height(204.dp).clip(RoundedCornerShape(15.dp)),
                                contentScale = ContentScale.Crop,
                            )
                            Column(
                                Modifier.align(Alignment.BottomEnd).fillMaxWidth(0.58f).height(204.dp)
                                    .padding(start = 12.dp, end = 18.dp, bottom = 8.dp),
                                verticalArrangement = Arrangement.Bottom,
                            ) {
                                Text(
                                    data.titleText(),
                                    color = colors.onBackground,
                                    fontSize = 21.sp,
                                    lineHeight = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                data.string("native")?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 1) }
                                Text(
                                    listOfNotNull(data.string("format"), data.string("season")?.let { "$it ${data.string("seasonYear").orEmpty()}" }, data.int("duration")?.let { "$it min" }).joinToString(" · "),
                                    color = colors.onSurfaceVariant,
                                    fontSize = 11.sp,
                                )
                                Text("★ ${data.int("averageScore")?.div(10.0) ?: "—"}  ·  ${data.int("popularity")?.let { "#$it popular" } ?: "AniList"}", color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DetailActionButton("Add to list", "＋", Modifier.weight(1f)) {
                                openAniList(context, mediaType, mediaId)
                            }
                            if (mediaType == "MANGA") {
                                DetailActionButton("Read", "▤", Modifier.weight(1f)) {
                                    showExtensionPicker = true
                                }
                            } else {
                                DetailActionButton("Plan", "▣") {
                                    openAniList(context, mediaType, mediaId)
                                }
                            }
                        }
                        data.platformLinks(mediaType).takeIf { it.isNotEmpty() }?.let { links ->
                            DetailHeading(if (mediaType == "MANGA") "Read on" else "Watch on")
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                links.forEach { link ->
                                    Surface(
                                        color = colors.surfaceContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.clickable {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse(link.second)),
                                                )
                                            }
                                        },
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        ) {
                                            if (link.third != null) {
                                                AsyncImage(
                                                    link.third,
                                                    link.first,
                                                    Modifier.size(20.dp),
                                                    contentScale = ContentScale.Fit,
                                                )
                                            } else {
                                                Text("↗", color = colors.primary, fontSize = 17.sp)
                                            }
                                            Text(link.first, color = colors.onSurface, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf("Overview", "Cast", "Stats", "Social").forEach { tab ->
                                Surface(
                                    color = if (selectedTab == tab) colors.primaryContainer else colors.surfaceContainer,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.clickable { selectedTab = tab },
                                ) {
                                    Text(
                                        tab,
                                        Modifier.padding(horizontal = 17.dp, vertical = 11.dp),
                                        color = if (selectedTab == tab) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        }

                        when (selectedTab) {
                            "Overview" -> {
                                data.string("description")?.let { description ->
                                    DetailCard("SYNOPSIS") {
                                        val synopsis = description.replace(Regex("<[^>]*>"), "").replace("&amp;", "&").replace("&quot;", "\"")
                                    Text(
                                        synopsis,
                                        color = colors.onSurfaceVariant,
                                        fontSize = 14.sp,
                                        lineHeight = 22.sp,
                                        maxLines = if (synopsisExpanded) Int.MAX_VALUE else 5,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        if (synopsisExpanded) "Read less  ⌃" else "Read more  ⌄",
                                        Modifier.clickable { synopsisExpanded = !synopsisExpanded }.padding(top = 2.dp),
                                        color = colors.primary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                    )
                                    }
                                }
                                DetailHeading("Information")
                                DetailGrid(
                                    listOf(
                                        "Status" to data.string("status"),
                                        "Episodes" to data.int("episodes")?.let { "$it Eps" },
                                        "Chapters" to data.int("chapters")?.let { "$it Chapters" },
                                        "Duration" to data.int("duration")?.let { "$it mins" },
                                        "Season" to data.string("season")?.let { "$it ${data.string("seasonYear").orEmpty()}" },
                                        "Aired" to data.dateRange(),
                                        "Source" to data.string("source"),
                                        "Studio" to data.studioNames(),
                                        "Volumes" to data.int("volumes")?.toString(),
                                        "Favourites" to data.int("favourites")?.toString(),
                                    ).mapNotNull { (label, value) -> value?.let { label to it } },
                                )
                                
                                data.stringList("synonyms").takeIf { it.isNotEmpty() }?.let { synonyms ->
                                    DetailCard("Synonyms") {
                                        Text(
                                            synonyms.joinToString(" · "),
                                            color = colors.onSurfaceVariant,
                                            fontSize = 13.sp,
                                        )
                                    }
                                }
                                data.stringList("genres").takeIf { it.isNotEmpty() }?.let {
                                    DetailChips("Genres", it)
                                }
                                data.tagNames().takeIf { it.isNotEmpty() }?.let {
                                    DetailChips("Tags", it)
                                }
                                data.relationTitles().takeIf { it.isNotEmpty() }?.let {
                                    DetailChips("Related titles", it)
                                }
                                data.recommendationTitles().takeIf { it.isNotEmpty() }?.let {
                                    DetailChips("Recommendations", it)
                                }
                            }
                            "Cast" -> {
                                DetailHeading("Characters")
                                data.characterEntries().forEach { (character, actor) ->
                                    Surface(
                                        color = colors.surfaceContainer,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp),
                                    ) {
                                        Row(
                                            Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            AsyncImage(
                                                character.imageUrl(),
                                                character["name"]?.jsonObject?.string("full") ?: "Character",
                                                Modifier.size(62.dp).clip(RoundedCornerShape(10.dp))
                                                    .clickable {
                                                        character.int("id")?.let { navigator.push(AniListPersonDetailsScreen(it, false)) }
                                                    },
                                                contentScale = ContentScale.Crop,
                                            )
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(character["name"]?.jsonObject?.string("full") ?: "Unknown character", color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Text("Character", color = colors.onSurfaceVariant, fontSize = 11.sp)
                                            }
                                            if (actor != null) {
                                                AsyncImage(
                                                    actor.imageUrl(),
                                                    actor["name"]?.jsonObject?.string("full") ?: "Voice actor",
                                                    Modifier.size(48.dp).clip(RoundedCornerShape(50))
                                                        .clickable {
                                                            actor.int("id")?.let { navigator.push(AniListPersonDetailsScreen(it, true)) }
                                                        },
                                                    contentScale = ContentScale.Crop,
                                                )
                                                Column(Modifier.width(105.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(actor["name"]?.jsonObject?.string("full") ?: "Voice actor", color = colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                    Text(actor.string("languageV2") ?: "Japanese VA", color = colors.onSurfaceVariant, fontSize = 10.sp)
                                                }
                                            } else {
                                                Text("Voice actor unavailable", color = colors.onSurfaceVariant, fontSize = 10.sp)
                                            }
                                        }
                                    }
                                }
                            }
                            "Stats" -> MediaStatistics(data)
                            else -> DetailCard("Social") {
                                Text("Community discussions and list activity require an authenticated AniList account. Public metadata remains available without connecting an account.", color = colors.onSurfaceVariant, fontSize = 14.sp)
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
        if (showExtensionPicker && mediaType == "MANGA" && media != null) {
            ExtensionSearchDialog(
                searchQuery = media!!.titleText(),
                onDismiss = { showExtensionPicker = false },
                onOpenManga = { manga ->
                    showExtensionPicker = false
                    navigator.push(eu.kanade.tachiyomi.ui.manga.MangaScreen(manga.id, true))
                },
            )
        }
    }
}

@Composable
private fun MediaStatistics(data: JsonObject) {
    val colors = MaterialTheme.colorScheme
    val stats = runCatching { data["stats"]?.jsonObject }.getOrNull()
    val rankings = runCatching { data["rankings"]?.jsonArray?.map { it.jsonObject } }.getOrNull().orEmpty()
    val scores = runCatching { stats?.get("scoreDistribution")?.jsonArray?.mapNotNull { row -> val obj = row.jsonObject; val score = obj["score"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(); val amount = obj["amount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0; score?.let { it to amount } }?.sortedBy { it.first } }.getOrNull().orEmpty()
    val statuses = runCatching { stats?.get("statusDistribution")?.jsonArray?.mapNotNull { row -> val obj = row.jsonObject; val name = obj["status"]?.jsonPrimitive?.contentOrNull; val amount = obj["amount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0; name?.let { it to amount } } }.getOrNull().orEmpty()
    val total = statuses.sumOf { it.second }
    DetailHeading("Rankings")
    if (rankings.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        rankings.forEach { rank -> Surface(color = colors.surfaceContainer, shape = RoundedCornerShape(15.dp)) {
            Column(Modifier.width(180.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (rank["type"]?.jsonPrimitive?.contentOrNull == "RATED") "★  Highest Rated" else "♥  Most Popular", color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(rank["context"]?.jsonPrimitive?.contentOrNull.orEmpty(), color = colors.onSurfaceVariant, fontSize = 11.sp)
                Text("#" + (rank["rank"]?.jsonPrimitive?.contentOrNull ?: "—"), color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        } }
    } else Text("No ranking data available.", Modifier.padding(horizontal = 20.dp), color = colors.onSurfaceVariant, fontSize = 12.sp)
    DetailHeading("Status Distribution")
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainer).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("TOTAL ENTRIES", color = colors.onSurfaceVariant, fontSize = 10.sp, letterSpacing = 1.5.sp)
        Text("%,d".format(total), color = colors.onSurface, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        if (total > 0) {
            Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(50)), horizontalArrangement = Arrangement.spacedBy(2.dp)) { statuses.filter { it.second > 0 }.forEach { (name, amount) -> Box(Modifier.weight((amount.toFloat() / total).coerceAtLeast(0.015f)).fillMaxSize().background(mediaStatusColor(name))) } }
            statuses.forEach { (name, amount) -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).clip(RoundedCornerShape(50)).background(mediaStatusColor(name))); Text(name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }, Modifier.weight(1f).padding(start = 9.dp), color = colors.onSurface, fontSize = 13.sp); Text("" + (amount * 100 / total) + "%  " + "%,d".format(amount), color = colors.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) } }
        } else Text("Status distribution is unavailable.", color = colors.onSurfaceVariant, fontSize = 12.sp)
    }
    DetailHeading("Score Distribution")
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(RoundedCornerShape(20.dp)).background(colors.primaryContainer).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("MEAN SCORE", color = colors.onPrimaryContainer.copy(alpha = 0.72f), fontSize = 10.sp, letterSpacing = 1.5.sp)
        Text((data.int("meanScore") ?: data.int("averageScore"))?.let { it.toString() + "%" } ?: "—", color = colors.onPrimaryContainer, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        if (scores.isNotEmpty()) {
            val max = (scores.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
            Canvas(Modifier.fillMaxWidth().height(165.dp)) { val gap = 7.dp.toPx(); val bar = (size.width - gap * (scores.size - 1)) / scores.size; scores.forEachIndexed { i, item -> val h = size.height * item.second / max.toFloat(); drawRoundRect(colors.onPrimaryContainer.copy(alpha = 0.8f), Offset(i * (bar + gap), size.height - h), Size(bar, h.coerceAtLeast(2f)), androidx.compose.ui.geometry.CornerRadius(bar / 2, bar / 2)) } }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { scores.forEach { Text(it.first.toString(), color = colors.onPrimaryContainer, fontSize = 10.sp, fontWeight = FontWeight.SemiBold) } }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { scores.forEach { Text("%,d".format(it.second), color = colors.onPrimaryContainer.copy(alpha = 0.75f), fontSize = 9.sp) } }
        } else Text("Score distribution is unavailable.", color = colors.onPrimaryContainer, fontSize = 12.sp)
    }
    DetailHeading("Metadata")
    DetailGrid(listOf("Average score" to data.int("averageScore")?.let { it.toString() + "%" }, "Mean score" to data.int("meanScore")?.let { it.toString() + "%" }, "Popularity" to data.int("popularity")?.let { "%,d".format(it) }, "Favourites" to data.int("favourites")?.let { "%,d".format(it) }).mapNotNull { (label, value) -> value?.let { label to it } })
}
private fun mediaStatusColor(status: String): Color = when (status) { "CURRENT" -> Color(0xFFF5A9B8); "PLANNING" -> Color(0xFFE8B9C1); "COMPLETED" -> Color(0xFFF3C6EA); "DROPPED" -> Color(0xFF85505D); "PAUSED" -> Color(0xFF8B8185); else -> Color(0xFF9A8790) }

@Composable
private fun DetailHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(colors.primary))
        Text(title, Modifier.padding(start = 10.dp), color = colors.onBackground, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DetailCard(title: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        content()
    }
}

@Composable
private fun DetailGrid(items: List<Pair<String, String>>) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(label, color = colors.onSurfaceVariant, fontSize = 11.sp)
                        Text(value, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DetailChips(title: String, values: List<String>) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            values.forEach { value ->
                Surface(color = colors.surfaceContainer, shape = RoundedCornerShape(50)) {
                    Text(value, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = colors.onSurface, fontSize = 12.sp)
                }
            }
        }
    }
}

private fun JsonObject.string(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.int(key: String): Int? = string(key)?.toIntOrNull()
private fun JsonObject.titleText(): String {
    val title = runCatching { this["title"]?.jsonObject }.getOrNull()
    return title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("native")?.jsonPrimitive?.contentOrNull
        ?: "Untitled"
}
private fun JsonObject.coverUrl(): String? = runCatching {
    this["coverImage"]?.jsonObject?.get("extraLarge")?.jsonPrimitive?.contentOrNull
        ?: this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull
}.getOrNull()
private fun JsonObject.stringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.studioNames(): String? = runCatching {
    this["studios"]?.jsonObject?.get("nodes")?.jsonArray?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }?.joinToString()
}.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.dateRange(): String? = runCatching {
    fun date(key: String): String? {
        val obj = this[key]?.jsonObject ?: return null
        val year = obj["year"]?.jsonPrimitive?.contentOrNull ?: return null
        val month = obj["month"]?.jsonPrimitive?.contentOrNull ?: return null
        val day = obj["day"]?.jsonPrimitive?.contentOrNull ?: return null
        return "$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}"
    }
    listOfNotNull(date("startDate"), date("endDate")).joinToString(" – ").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.tagNames(): List<String> = runCatching {
    this["tags"]?.jsonArray?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
}.getOrNull().orEmpty()
@Composable
private fun DetailActionButton(
    title: String,
    icon: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.height(52.dp).clickable(onClick = onClick),
        color = colors.primaryContainer,
        shape = RoundedCornerShape(28.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(icon, color = colors.onPrimaryContainer, fontSize = 20.sp)
            Spacer(Modifier.width(8.dp))
            Text(title, color = colors.onPrimaryContainer, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun openAniList(context: android.content.Context, mediaType: String, mediaId: Int) {
    val path = if (mediaType == "MANGA") "manga" else "anime"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/" + path + "/" + mediaId + "/")))
    }
}

private fun JsonObject.platformLinks(mediaType: String): List<Triple<String, String, String?>> = runCatching {
    this["externalLinks"]?.jsonArray?.mapNotNull { item ->
        val link = item.jsonObject
        val type = link["type"]?.jsonPrimitive?.contentOrNull
        val url = link["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val site = link["site"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val supportedType = type == "STREAMING" || (mediaType == "MANGA" && type == "INFO")
        if (!supportedType) return@mapNotNull null
        Triple(site, url, link["icon"]?.jsonPrimitive?.contentOrNull)
    }
}.getOrNull().orEmpty()

private fun JsonObject.characterEntries(): List<Pair<JsonObject, JsonObject?>> = runCatching {
    this["characters"]?.jsonObject?.get("edges")?.jsonArray?.mapNotNull { edge ->
        val edgeObject = edge.jsonObject
        val node = edgeObject["node"]?.jsonObject ?: return@mapNotNull null
        val actor = edgeObject["voiceActors"]?.jsonArray?.firstOrNull()?.jsonObject
        node to actor
    }
}.getOrNull().orEmpty()

private fun JsonObject.imageUrl(): String? = runCatching {
    this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull
}.getOrNull()

private fun JsonObject.characterNames(): List<String> = runCatching {
    this["characters"]?.jsonObject?.get("edges")?.jsonArray?.mapNotNull { it.jsonObject["node"]?.jsonObject?.get("name")?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.relationTitles(): List<String> = runCatching {
    this["relations"]?.jsonObject?.get("edges")?.jsonArray?.mapNotNull { edge ->
        val node = edge.jsonObject["node"]?.jsonObject ?: return@mapNotNull null
        node["title"]?.jsonObject?.get("english")?.jsonPrimitive?.contentOrNull
            ?: node["title"]?.jsonObject?.get("romaji")?.jsonPrimitive?.contentOrNull
    }
}.getOrNull().orEmpty()
private fun JsonObject.recommendationTitles(): List<String> = runCatching {
    this["recommendations"]?.jsonObject?.get("nodes")?.jsonArray?.mapNotNull { item ->
        val title = item.jsonObject["mediaRecommendation"]?.jsonObject?.get("title")?.jsonObject ?: return@mapNotNull null
        title["english"]?.jsonPrimitive?.contentOrNull ?: title["romaji"]?.jsonPrimitive?.contentOrNull
    }
}.getOrNull().orEmpty()
