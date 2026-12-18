package eu.kanade.tachiyomi.ui.home

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import cafe.adriel.voyager.navigator.tab.TabOptions
import coil3.compose.AsyncImage
import eu.kanade.presentation.util.Tab
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Explore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private val RykoBlack = Color(0xFF0A0A0A)
private val RykoSurface = Color(0xFF17191C)
private val RykoCyan = Color(0xFF55DDF2)
private val MutedText = Color(0xFF969BA3)

data object HomeTab : Tab {
    override val options: TabOptions
        @Composable
        get() = TabOptions(0u, "Home", androidx.compose.ui.graphics.vector.rememberVectorPainter(MaterialSymbols.Rounded.Explore))

    @Composable
    override fun Content() = AniListHomeScreen()
}

private enum class MediaKind(val api: String) { Anime("ANIME"), Manga("MANGA") }
private data class MediaCard(
    val id: Int,
    val title: String,
    val cover: String,
    val banner: String? = null,
    val score: Int? = null,
    val progress: Int? = null,
)
private data class AiringCard(val media: MediaCard, val episode: Int, val airingAt: Long)
private data class HomeFeed(
    val trending: List<MediaCard> = emptyList(),
    val airing: List<AiringCard> = emptyList(),
    val continuing: List<MediaCard> = emptyList(),
    val season: List<MediaCard> = emptyList(),
    val topRated: List<MediaCard> = emptyList(),
    val upcoming: List<MediaCard> = emptyList(),
    val hiddenGems: List<MediaCard> = emptyList(),
)

private object HomeFeedCache {
    private val feeds = mutableMapOf<MediaKind, Pair<Long, HomeFeed>>()
    @Synchronized fun get(kind: MediaKind): HomeFeed? =
        feeds[kind]?.takeIf { System.currentTimeMillis() - it.first < 5 * 60 * 1000L }?.second
    @Synchronized fun put(kind: MediaKind, feed: HomeFeed) {
        feeds[kind] = System.currentTimeMillis() to feed
    }
}

private class AniListHomeRepository(private val context: android.content.Context) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(kind: MediaKind): HomeFeed = withContext(Dispatchers.IO) {
        HomeFeedCache.get(kind)?.let { return@withContext it }
        val graph = context.appGraph
        val date = LocalDate.now()
        val season = when (date.monthValue) {
            in 1..3 -> "WINTER"
            in 4..6 -> "SPRING"
            in 7..9 -> "SUMMER"
            else -> "FALL"
        }
        val year = if (date.monthValue == 12) date.year + 1 else date.year
        val zone = ZoneId.systemDefault()
        val dayStart = date.atStartOfDay(zone).toEpochSecond().toInt()
        val dayEnd = date.plusDays(1).atStartOfDay(zone).toEpochSecond().toInt()
        val query = """
            query RykoHome(${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(airingAt_greater: ${' { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
            put("dayStart", JsonPrimitive(dayStart - 1))
            put("dayEnd", JsonPrimitive(dayEnd))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedules")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}type: MediaType!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}season: MediaSeason!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}year: Int!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}dayStart: Int!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}dayEnd: Int!) {
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}dayStart, airingAt_lesser: ${' { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}type: MediaType!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}season: MediaSeason!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}year: Int!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}dayStart: Int!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}dayEnd: Int!) {
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}dayEnd, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}type: MediaType!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}season: MediaSeason!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}year: Int!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}dayStart: Int!, ${'
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
}dayEnd: Int!) {
              trending: Page(perPage: 10) { media(type: ${'$'}type, sort: TRENDING_DESC, isAdult: false) { ...RykoMedia } }
              season: Page(perPage: 10) { media(type: ${'$'}type, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              topRated: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, isAdult: false) { ...RykoMedia } }
              upcoming: Page(perPage: 10) { media(type: ${'$'}type, status: NOT_YET_RELEASED, sort: POPULARITY_DESC, isAdult: false) { ...RykoMedia } }
              hiddenGems: Page(perPage: 10) { media(type: ${'$'}type, sort: SCORE_DESC, popularity_lesser: 30000, averageScore_greater: 75, isAdult: false) { ...RykoMedia } }
              airing: Page(perPage: 30) {
                airingSchedules(notYetAired: true, sort: TIME) { airingAt episode media { ...RykoMedia } }
              }
            }
            fragment RykoMedia on Media {
              id title { userPreferred } coverImage { extraLarge large } bannerImage averageScore
            }
        """.trimIndent()
        val variables = buildJsonObject {
            put("type", JsonPrimitive(kind.api))
            put("season", JsonPrimitive(season))
            put("year", JsonPrimitive(year))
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
        var response: okhttp3.Response? = null
        for (attempt in 0..2) {
            val current = graph.networkHelper.client.newCall(request).execute()
            if (current.code != 429) {
                response = current
                break
            }
            val retrySeconds = current.header("Retry-After")?.toLongOrNull()
            current.close()
            if (attempt < 2) delay((retrySeconds ?: (2L shl attempt)).coerceIn(2L, 60L) * 1000L)
        }
        val finalResponse = response
            ?: error("AniList is temporarily rate-limiting requests. Please try again in a minute.")
        val responseText = finalResponse.use { result ->
            val text = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                val detail = runCatching {
                    json.parseToJsonElement(text).jsonObject["errors"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                error(detail?.let { "AniList: $it" } ?: "AniList request failed (" + result.code + ")")
            }
            text
        }
        val data = json.parseToJsonElement(responseText).jsonObject["data"]?.jsonObject
            ?: error("AniList returned no feed data")

        fun list(key: String): List<MediaCard> =
            data[key]?.jsonObject?.get("media")?.arrayOrEmpty()?.mapNotNull { it.mediaCard() }.orEmpty()

        val airing = data["airing"]?.jsonObject?.get("airingSchedule")?.arrayOrEmpty()
            ?.mapNotNull { entry ->
                val obj = entry.jsonObject
                val media = obj["media"]?.mediaCard() ?: return@mapNotNull null
                val episode = obj["episode"]?.intValue() ?: return@mapNotNull null
                val at = obj["airingAt"]?.longValue() ?: return@mapNotNull null
                if (Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate() == date) {
                    AiringCard(media, episode, at)
                } else null
            }?.sortedBy { it.airingAt }.orEmpty()


        HomeFeed(
            trending = list("trending"),
            airing = if (kind == MediaKind.Anime) airing else emptyList(),
            continuing = emptyList(),
            season = list("season"),
            topRated = list("topRated"),
            upcoming = list("upcoming"),
            hiddenGems = list("hiddenGems"),
        ).also { HomeFeedCache.put(kind, it) }
    }

    private fun JsonElement.mediaCard(): MediaCard? {
        val obj = runCatching { jsonObject }.getOrNull() ?: return null
        val title = obj["title"]?.jsonObject?.get("userPreferred")?.stringValue() ?: return null
        val image = obj["coverImage"]?.jsonObject?.let {
            it["extraLarge"]?.stringValue() ?: it["large"]?.stringValue()
        } ?: return null
        return MediaCard(
            id = obj["id"]?.intValue() ?: return null,
            title = title,
            cover = image,
            banner = obj["bannerImage"]?.stringValue(),
            score = obj["averageScore"]?.intValue(),
        )
    }

    private fun JsonElement.arrayOrEmpty(): JsonArray = runCatching { jsonArray }.getOrDefault(JsonArray(emptyList()))
    private fun JsonElement.stringValue(): String? = runCatching { jsonPrimitive.contentOrNull }.getOrNull()
    private fun JsonElement.intValue(): Int? = stringValue()?.toIntOrNull()
    private fun JsonElement.longValue(): Long? = stringValue()?.toLongOrNull()
}

@Composable
private fun AniListHomeScreen() {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(MediaKind.Anime) }
    var feed by remember { mutableStateOf(HomeFeed()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val connected = remember(context) { context.appGraph.trackerManager.aniList.isLoggedIn }

    LaunchedEffect(kind) {
        loading = true
        error = null
        try {
            feed = AniListHomeRepository(context).load(kind)
        } catch (e: Exception) {
            error = e.message ?: "Unable to load AniList"
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(RykoBlack).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("RYKO", color = RykoCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("Discover", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(RykoSurface).padding(4.dp)) {
                KindChip("Anime", kind == MediaKind.Anime) { kind = MediaKind.Anime }
                KindChip("Manga", kind == MediaKind.Manga) { kind = MediaKind.Manga }
            }
        }
        Text(
            if (connected) "ANILIST CONNECTED" else "Connect AniList in Settings → Tracking for your list",
            color = if (connected) RykoCyan else MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 16.dp),
        )

        if (loading && feed.trending.isEmpty()) {
            HomeSkeletonContent(kind)
        } else {
            CurvedCarousel(feed.trending.take(6)) { openMedia(context, it.id, kind) }
            MediaSection("Trending now", feed.trending) { openMedia(context, it.id, kind) }
            if (kind == MediaKind.Anime) AiringTodaySection(feed.airing) { openMedia(context, it.media.id, kind) }
            MediaSection(if (kind == MediaKind.Anime) "Continue Watching" else "Continue Reading", feed.continuing, showProgress = true) {
                openMedia(context, it.id, kind)
            }
            MediaSection("Popular This Season", feed.season) { openMedia(context, it.id, kind) }
            MediaSection("Top Rated", feed.topRated) { openMedia(context, it.id, kind) }
            MediaSection("Upcoming", feed.upcoming) { openMedia(context, it.id, kind) }
            MediaSection("Hidden Gems", feed.hiddenGems) { openMedia(context, it.id, kind) }
        }
        if (error != null) {
            Text(error.orEmpty(), color = MutedText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}


@Composable
private fun HomeSkeletonContent(kind: MediaKind) {
    var pulse by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            pulse = !pulse
            delay(850)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (pulse) 0.62f else 0.28f,
        animationSpec = tween(850),
        label = "skeletonAlpha",
    )
    val skeletonColor = Color.White.copy(alpha = alpha)
    @Composable
    fun block(modifier: Modifier) {
        Box(modifier.clip(RoundedCornerShape(13.dp)).background(skeletonColor))
    }

    block(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(190.dp).clip(RoundedCornerShape(20.dp)))
    val titles = listOf(
        "Trending now",
        if (kind == MediaKind.Anime) "Airing today" else "Continue Reading",
        if (kind == MediaKind.Anime) "Continue Watching" else "Popular This Season",
        "Popular This Season",
        "Top Rated",
        "Upcoming",
        "Hidden Gems",
    ).distinct()
    titles.forEach {
        Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                block(Modifier.width(4.dp).height(23.dp))
                block(Modifier.padding(start = 10.dp).width(150.dp).height(18.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 13.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                repeat(5) {
                    Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        block(Modifier.fillMaxWidth().height(164.dp))
                        block(Modifier.width(94.dp).height(10.dp))
                        block(Modifier.width(58.dp).height(8.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) RykoCyan else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(label, color = if (selected) Color(0xFF061216) else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CurvedCarousel(items: List<MediaCard>, onClick: (MediaCard) -> Unit) {
    if (items.isEmpty()) return
    val count = Int.MAX_VALUE
    val start = count / 2 - count / 2 % items.size
    val pager = rememberPagerState(initialPage = start, pageCount = { count })
    HorizontalPager(
        state = pager,
        contentPadding = PaddingValues(horizontal = 32.dp),
        pageSpacing = (-28).dp,
        modifier = Modifier.fillMaxWidth().height(238.dp),
    ) { page ->
        val item = items[page % items.size]
        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val distance = offset.absoluteValue
        val scale by animateFloatAsState(lerp(1f, 0.68f, distance.coerceIn(0f, 2f) / 2f), label = "rykoCarouselScale")
        Box(
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = offset * 18f
                translationY = distance * 18f
                alpha = lerp(1f, 0.55f, distance.coerceIn(0f, 2f) / 2f)
                cameraDistance = 12f * density
            }.aspectRatio(16f / 9f).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(RykoSurface).clickable { onClick(item) },
        ) {
            AsyncImage(item.banner ?: item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (distance < 0.5f) {
                Box(Modifier.fillMaxWidth().height(72.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                Text(item.title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(23.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
        Text(title, Modifier.padding(start = 10.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("SEE ALL  ›", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun MediaSection(title: String, items: List<MediaCard>, showProgress: Boolean = false, onClick: (MediaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 25.dp)) {
        SectionHeading(title)
        if (items.isEmpty()) {
            Text("Nothing to show right now", Modifier.padding(start = 20.dp, top = 12.dp), color = MutedText, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                items.forEach { item ->
                    Column(Modifier.width(112.dp).clickable { onClick(item) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(13.dp)).background(RykoSurface)) {
                            AsyncImage(item.cover, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (showProgress && item.progress != null) {
                                Text(
                                    if (item.progress > 0) "EP ${item.progress}" else "START",
                                    Modifier.align(Alignment.BottomStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xC0000000)).padding(horizontal = 6.dp, vertical = 4.dp),
                                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                        item.score?.let { Text("★ $it%", color = RykoCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun AiringTodaySection(items: List<AiringCard>, onClick: (AiringCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(4.dp)).background(RykoCyan))
            Text("Airing today", Modifier.padding(start = 10.dp), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Schedule  ›", color = RykoCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (items.isEmpty()) {
            Text("No more episodes scheduled for today.", Modifier.padding(start = 20.dp, top = 14.dp), color = MutedText, fontSize = 12.sp)
        } else {
            val formatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 13.dp)) {
                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(37.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                        }
                        Box(Modifier.clip(RoundedCornerShape(50)).background(RykoCyan).padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text("NOW", color = Color(0xFF061216), fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                items.forEach { slot ->
                    Column(Modifier.width(160.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val time = LocalDateTime.ofInstant(Instant.ofEpochSecond(slot.airingAt), ZoneId.systemDefault()).format(formatter)
                        Text(time, color = MutedText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(Color(0xFF3A3D42), androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Offset(size.width, size.height / 2), 1.dp.toPx())
                                drawCircle(RykoCyan, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2))
                            }
                        }
                        Box(
                            Modifier.width(150.dp).height(210.dp).clip(RoundedCornerShape(20.dp))
                                .background(RykoSurface).clickable { onClick(slot) },
                        ) {
                            AsyncImage(slot.media.cover, slot.media.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxWidth().height(68.dp).align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF5000000)))))
                            Text("EP ${slot.episode}", Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}

private fun openMedia(context: android.content.Context, id: Int, kind: MediaKind) {
    val path = if (kind == MediaKind.Anime) "anime" else "manga"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/$path/$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
