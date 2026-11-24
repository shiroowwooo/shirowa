package app.shirowa.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import app.shirowa.data.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import java.util.Locale

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF1A1C24)
private val Accent = Color(0xFFB69CFF)
private val Muted = Color(0xFF9A9BA8)

@Composable
fun SourceBrowseScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SourceSettings(context) }
    val providers = remember { listOf(MangaDexProvider()) }
    val directory = remember { SourceDirectory.entries }
    val custom = remember { mutableStateListOf<SourceEntry>().apply { addAll(settings.customSources()) } }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var directoryQuery by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showingDirectory by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<List<SourceTitle>>>(emptyList()) }
    var selectedTitle by remember { mutableStateOf<SourceTitle?>(null) }
    var chapters by remember { mutableStateOf<List<SourceChapter>>(emptyList()) }
    var selectedChapter by remember { mutableStateOf<SourceChapter?>(null) }
    var pages by remember { mutableStateOf<List<String>>(emptyList()) }

    Column(modifier.fillMaxSize().background(Ink)) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Sources", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${directory.size + custom.size} directory entries · ${providers.size} native API", color = Muted)
            }
            if (selectedTitle != null || selectedChapter != null) TextButton(onClick = {
                if (selectedChapter != null) { selectedChapter = null; pages = emptyList() }
                else { selectedTitle = null; chapters = emptyList() }
            }) { Text("Back") }
        }
        if (selectedChapter != null) {
            Text("${selectedTitle?.title} · ${selectedChapter?.name}", Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.SemiBold)
            Text("MangaDex chapter stream · source attribution retained", Modifier.padding(horizontal = 16.dp), color = Muted)
            LazyColumn(contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(pages) { url -> AsyncImage(model = url, contentDescription = "Chapter page", modifier = Modifier.fillMaxWidth(), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth) }
            }
        } else if (selectedTitle != null) {
            Text(selectedTitle!!.title, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleLarge)
            Text(selectedTitle!!.sourceName, Modifier.padding(horizontal = 16.dp), color = Accent)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(chapters) { chapter ->
                    Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).clickable {
                        scope.launch {
                            busy = true
                            try { pages = providers.first { it.id == selectedTitle!!.sourceId }.pages(chapter.id); selectedChapter = chapter }
                            catch (e: Exception) { message = e.message ?: "Chapter unavailable" }
                            finally { busy = false }
                        }
                    }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(chapter.name, Modifier.weight(1f)); Text(chapter.language.orEmpty(), color = Muted)
                    }
                }
            }
        } else {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!showingDirectory, { showingDirectory = false }, label = { Text("Search") })
                FilterChip(showingDirectory, { showingDirectory = true }, label = { Text("Directory (${directory.size + custom.size})") })
            }
            if (!showingDirectory) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp), label = { Text("Search enabled native sources") }, singleLine = true,
                    trailingIcon = { IconButton(enabled = query.isNotBlank() && !busy, onClick = {
                        scope.launch {
                            busy = true; message = null; results = emptyList()
                            val active = providers.filter { settings.isEnabled(it.id) }
                            if (active.isEmpty()) message = "Enable a native source in Directory first."
                            else {
                                val tasks = active.map { provider -> async { runCatching { provider.search(query) }.getOrDefault(emptyList()) } }
                                results = tasks.awaitAll().flatten().groupBy { it.title.trim().lowercase(Locale.ROOT) }
                                    .values.map { group -> group.distinctBy { it.sourceId + it.id } }
                                if (results.isEmpty()) message = "No matches, or enabled providers did not respond."
                            }
                            busy = false
                        }
                    }) { Icon(Icons.Default.Search, "Search") } })
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = Muted) }
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    items(results) { group ->
                        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(12.dp)) {
                            Text(group.first().title, fontWeight = FontWeight.SemiBold)
                            Text("${group.size} matching source${if (group.size == 1) "" else "s"}", color = Muted, style = MaterialTheme.typography.labelSmall)
                            group.forEach { result ->
                                Row(Modifier.fillMaxWidth().clickable {
                                    selectedTitle = result
                                    scope.launch {
                                        busy = true
                                        try { chapters = providers.first { it.id == result.sourceId }.chapters(result.id) }
                                        catch (e: Exception) { message = e.message ?: "Chapter list unavailable" }
                                        finally { busy = false }
                                    }
                                }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(result.coverUrl, null, Modifier.size(42.dp, 56.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(result.sourceName, color = Accent)
                                        Text(result.description, color = Muted, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Icon(Icons.Default.ChevronRight, null, tint = Muted)
                                }
                            }
                        }
                    }
                }
            } else {
                OutlinedTextField(directoryQuery, { directoryQuery = it }, Modifier.fillMaxWidth().padding(12.dp), label = { Text("Filter directory") }, singleLine = true)
                Row(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("All", "Official", "Community", "Scanlation").forEach { f -> FilterChip(filter == f, { filter = f }, label = { Text(f) }) }
                }
                OutlinedTextField(customUrl, { customUrl = it }, Modifier.fillMaxWidth().padding(12.dp), label = { Text("Add custom HTTPS URL") }, singleLine = true,
                    trailingIcon = { IconButton(onClick = {
                        if (settings.addCustom(customUrl)) { custom.clear(); custom.addAll(settings.customSources()); customUrl = ""; message = "Custom site added." }
                        else message = "Enter a valid HTTPS URL."
                    }) { Icon(Icons.Default.Add, "Add") } })
                message?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = Muted) }
                val visible = (directory + custom).filter { e ->
                    (filter == "All" || when (filter) { "Official" -> e.category == SourceCategory.OFFICIAL; "Community" -> e.category == SourceCategory.COMMUNITY; else -> e.category == SourceCategory.SCANLATION }) &&
                        (directoryQuery.isBlank() || e.name.contains(directoryQuery, true) || e.url.contains(directoryQuery, true))
                }
                LazyColumn(contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(visible, key = { it.id }) { entry ->
                        var enabled by remember(entry.id) { mutableStateOf(settings.isEnabled(entry.id)) }
                        Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(entry.url))) }
                                    .onFailure { message = "No browser available." }
                            }) {
                                Text(entry.name, fontWeight = FontWeight.Medium)
                                Text(entry.url, color = Muted, style = MaterialTheme.typography.labelSmall)
                                Text(if (entry.mode == SourceMode.NATIVE_API) "Native API" else "Website / external browser", color = Accent, style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(enabled, { enabled = it; settings.setEnabled(entry.id, it) })
                        }
                    }
                }
            }
        }
    }
}
