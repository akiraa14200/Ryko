@file:Suppress("ktlint:standard:max-line-length")

package eu.kanade.tachiyomi.ui.home

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mihon.app.di.appGraph
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class AniListPersonDetailsScreen(
    private val personId: Int,
    private val isStaff: Boolean,
) : Screen() {
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val colors = MaterialTheme.colorScheme
        var person by remember(personId, isStaff) { mutableStateOf<JsonObject?>(null) }
        var loading by remember(personId, isStaff) { mutableStateOf(true) }
        var error by remember(personId, isStaff) { mutableStateOf<String?>(null) }
        var expanded by remember(personId, isStaff) { mutableStateOf(false) }

        LaunchedEffect(personId, isStaff) {
            loading = true
            error = null
            try {
                person = withContext(Dispatchers.IO) {
                    val selection = if (isStaff) {
                        """
                        Staff(id: ${'$'}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: ${'$'}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: $id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: ${' {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
 }id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: ${' {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: $id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: ${' {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
 }id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: $id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: ${' {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
 }id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: ${' {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: $id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age yearsActive homeTown languageV2
                          dateOfBirth { year month day } primaryOccupations
                          characterMedia(perPage: 30, sort: POPULARITY_DESC) {
                            edges { character { id name { full } image { large } } node { id title { romaji english } coverImage { large } } }
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        Character(id: ${' {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
}id) {
                          id name { full native alternative } image { large }
                          description(asHtml: false) age gender
                          dateOfBirth { year month day }
                          media(perPage: 30, sort: POPULARITY_DESC) {
                            edges { characterRole voiceActors(language: JAPANESE) { id name { full } image { large } languageV2 } node { id title { romaji english } coverImage { large } type format } }
                          }
                        }
                        """.trimIndent()
                    }
                    val query = "query RykoPerson(\$id: Int!) { $selection }"
                    val body = buildJsonObject {
                        put("query", query)
                        put("variables", buildJsonObject { put("id", personId) })
                    }
                    val request = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Accept", "application/json")
                        .build()
                    context.appGraph.networkHelper.client.newCall(request).execute().use { response ->
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                        val apiError = runCatching { root["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull }.getOrNull()
                        if (!response.isSuccessful || apiError != null) {
                            throw IllegalStateException(apiError ?: "AniList request failed (${response.code})")
                        }
                        root["data"]?.jsonObject?.get(if (isStaff) "Staff" else "Character")?.jsonObject
                            ?: throw IllegalStateException("AniList profile was not found")
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Unable to load profile"
            } finally {
                loading = false
            }
        }

        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.primary)
                }
                person == null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error ?: "Profile unavailable", color = colors.error)
                        Text("Go back", Modifier.clickable { navigator.pop() }, color = colors.primary)
                    }
                }
                else -> {
                    val data = person!!
                    val name = data.personName()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                            AsyncImage(
                                data.personImage(),
                                name,
                                Modifier.fillMaxWidth().height(230.dp),
                                contentScale = ContentScale.Crop,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(255.dp).background(
                                    Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.45f), colors.background)),
                                ),
                            )
                            Surface(
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp).size(42.dp).clickable { navigator.pop() },
                                color = colors.surface.copy(alpha = 0.82f),
                                shape = RoundedCornerShape(50),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("‹", color = colors.onSurface, fontSize = 31.sp)
                                }
                            }
                            Row(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                AsyncImage(
                                    data.personImage(),
                                    name,
                                    Modifier.width(116.dp).height(150.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.weight(1f).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(name, color = colors.onBackground, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    data.personNativeName()?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, maxLines = 2) }
                                    Text(if (isStaff) "VOICE ACTOR / STAFF" else "CHARACTER", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }

                        PersonInfoCard(
                            title = "PERSONAL INFORMATION",
                            items = if (isStaff) {
                                listOf(
                                    "Birthday" to data.personDate(),
                                    "Age" to data.personValue("age"),
                                    "Birthplace" to data.personValue("homeTown"),
                                    "Language" to data.personValue("languageV2"),
                                    "Occupations" to data.personStringList("primaryOccupations").takeIf { it.isNotEmpty() }?.joinToString(),
                                )
                            } else {
                                listOf(
                                    "Gender" to data.personValue("gender"),
                                    "Age" to data.personValue("age"),
                                    "Birthday" to data.personDate(),
                                )
                            },
                        )

                        val description = data.personValue("description")?.replace(Regex("<[^>]*>"), "")?.replace("&amp;", "&")
                        if (!description.isNullOrBlank()) {
                            PersonInfoCard(title = "BIOGRAPHY") {
                                Text(
                                    description,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (description.length > 260) {
                                    Text(if (expanded) "Read less  ⌃" else "Read more  ⌄", Modifier.clickable { expanded = !expanded }, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }

                        val edges = data.personEdges(if (isStaff) "characterMedia" else "media")
                        PersonSectionHeading(if (isStaff) "KNOWN ROLES" else "APPEARANCES")
                        if (edges.isEmpty()) {
                            Text("No linked entries available.", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
                        } else {
                            edges.forEach { edge ->
                                val media = edge["node"]?.jsonObject
                                val character = edge["character"]?.jsonObject
                                val title = media?.personMediaTitle() ?: character?.personName() ?: "Untitled"
                                val image = media?.personCover() ?: character?.personImage()
                                val subtitle = if (isStaff) character?.personName() else edge["characterRole"]?.jsonPrimitive?.contentOrNull
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AsyncImage(image, title, Modifier.size(width = 58.dp, height = 78.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(title, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        subtitle?.let { Text(it, color = colors.onSurfaceVariant, fontSize = 11.sp) }
                                        Text(if (isStaff) "Character role" else "AniList appearance", color = colors.primary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonInfoCard(
    title: String,
    items: List<Pair<String, String?>> = emptyList(),
    content: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        if (items.isNotEmpty()) {
            items
                .filter { !it.second.isNullOrBlank() }
                .chunked(2)
                .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(label, color = colors.onSurfaceVariant, fontSize = 10.sp)
                            Text(
                                value.orEmpty(),
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        content?.invoke()
    }
}

@Composable
private fun PersonSectionHeading(title: String) {
    val colors = MaterialTheme.colorScheme
    Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), color = colors.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
}

private fun JsonObject.personValue(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }.getOrNull()
private fun JsonObject.personName(): String = runCatching { this["name"]?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Unknown"
private fun JsonObject.personNativeName(): String? = runCatching { this["name"]?.jsonObject?.get("native")?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
private fun JsonObject.personImage(): String? = runCatching { this["image"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personCover(): String? = runCatching { this["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull }.getOrNull()
private fun JsonObject.personMediaTitle(): String = runCatching {
    val title = this["title"]?.jsonObject
    title?.get("english")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: title?.get("romaji")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
}.getOrNull() ?: "Untitled"
private fun JsonObject.personDate(): String? = runCatching {
    val date = this["dateOfBirth"]?.jsonObject ?: return null
    val year = date["year"]?.jsonPrimitive?.contentOrNull
    val month = date["month"]?.jsonPrimitive?.contentOrNull
    val day = date["day"]?.jsonPrimitive?.contentOrNull
    listOfNotNull(year, month?.padStart(2, '0'), day?.padStart(2, '0')).joinToString("-").takeIf { it.isNotBlank() }
}.getOrNull()
private fun JsonObject.personStringList(key: String): List<String> = runCatching {
    this[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
}.getOrNull().orEmpty()
private fun JsonObject.personEdges(key: String): List<JsonObject> = runCatching {
    this[key]?.jsonObject?.get("edges")?.jsonArray?.map { it.jsonObject }
}.getOrNull().orEmpty()
