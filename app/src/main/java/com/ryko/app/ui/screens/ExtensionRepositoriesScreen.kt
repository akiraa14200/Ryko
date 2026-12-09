package com.ryko.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ryko.app.data.manga.MangaDatabase
import com.ryko.app.data.manga.ExtensionRepoEntity
import com.ryko.app.data.manga.extension.ExtensionIndexClient
import com.ryko.app.data.manga.extension.ExtensionRepoClient
import kotlinx.coroutines.launch

@Composable
fun ExtensionRepositoriesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val dao = remember(context) { MangaDatabase.get(context).mangaDao() }
    val repos by dao.observeExtensionRepos().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val repoClient = remember { ExtensionRepoClient() }
    val indexClient = remember { ExtensionIndexClient() }
    var repoUrl by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var extensionCount by remember { mutableStateOf<Int?>(null) }
    var checkingUrl by remember { mutableStateOf<String?>(null) }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(onClick = onBack, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", modifier = Modifier.padding(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("Extension repositories", style = MaterialTheme.typography.headlineSmall)
                    Text("Manage source indexes", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Add repository", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = repoUrl, onValueChange = { repoUrl = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Repository URL") },
                        placeholder = { Text("https://example.org/repo") }, singleLine = true, enabled = !loading)
                    Button(onClick = {
                        scope.launch {
                            loading = true
                            status = null
                            extensionCount = null
                            try {
                                val details = repoClient.fetchDetails(repoUrl)
                                dao.saveExtensionRepo(ExtensionRepoEntity(details.baseUrl, details.name,
                                    details.shortName, details.website, details.signingKeyFingerprint))
                                repoUrl = ""
                                status = "Added ${details.name}. Refresh its index to inspect compatible entries."
                            } catch (error: Exception) {
                                status = error.message ?: "Could not add repository."
                            } finally { loading = false }
                        }
                    }, enabled = repoUrl.isNotBlank() && !loading, modifier = Modifier.fillMaxWidth()) {
                        if (loading) CircularProgressIndicator() else Text("Validate and add")
                    }
                    Text("HTTPS and valid Yokai repo.json metadata are required. This stage does not install or execute extensions.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            status?.let { Text(it, color = if (it.startsWith("Could not") || it.contains("HTTP")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
            extensionCount?.let { Text("Index check found $it compatible, non-NSFW entries.") }
            Text("Saved repositories", style = MaterialTheme.typography.titleLarge)
            if (repos.isEmpty()) Text("No repositories added yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(repos, key = { it.baseUrl }) { repo ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(repo.name, style = MaterialTheme.typography.titleMedium)
                            Text(repo.baseUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Signing-key fingerprint recorded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = {
                                    scope.launch {
                                        checkingUrl = repo.baseUrl
                                        status = null
                                        extensionCount = null
                                        try {
                                            extensionCount = indexClient.fetch(repo.baseUrl).size
                                            status = "Index refreshed for ${repo.name}."
                                        } catch (error: Exception) {
                                            status = error.message ?: "Index refresh failed."
                                        } finally { checkingUrl = null }
                                    }
                                }, enabled = checkingUrl == null) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null)
                                    Text(if (checkingUrl == repo.baseUrl) "Checking…" else "Refresh index")
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { scope.launch { dao.deleteExtensionRepo(repo.baseUrl) } }, enabled = checkingUrl == null) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = null)
                                    Text("Remove")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
