package app.shirowa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.shirowa.data.CoverImagePolicy
import app.shirowa.data.MangaItem
import app.shirowa.data.SourceEntry
import app.shirowa.data.SourceReaderPolicy
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest

private fun coverData(url: String): Any =
    if (url.startsWith("file://")) java.io.File(url.removePrefix("file://"))
    else if (url.startsWith("/")) java.io.File(url)
    else url

private val CoverBackground = Color(0xFF2B2E39)
private val CoverForeground = Color(0xFFB69CFF)

/** Manhwa cover with source-aware headers, safe retry candidates, and a local fallback. */
@Composable
fun MangaCover(
    coverUrl: String?,
    title: String,
    sourceUrl: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    shape: Shape = RoundedCornerShape(10.dp)
) {
    val candidates = remember(coverUrl, sourceUrl) {
        CoverImagePolicy.mangaCandidates(coverUrl, sourceUrl)
    }
    ResilientCover(
        candidates = candidates,
        referer = sourceUrl,
        label = title,
        description = "$title cover",
        modifier = modifier,
        contentScale = contentScale,
        shape = shape
    )
}

@Composable
fun MangaCover(
    manga: MangaItem,
    sourceUrl: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    shape: Shape = RoundedCornerShape(10.dp)
) = MangaCover(manga.coverUrl, manga.title, sourceUrl ?: manga.sourceUrl, modifier, contentScale, shape)

/** Source avatar derived from the source's own favicon, with a letter fallback. */
@Composable
fun SourceIcon(
    entry: SourceEntry,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit
) {
    val candidates = remember(entry.id, entry.url) { CoverImagePolicy.sourceIconCandidates(entry) }
    ResilientCover(
        candidates = candidates,
        referer = entry.url,
        label = entry.name,
        description = "${entry.name} icon",
        modifier = modifier,
        contentScale = contentScale,
        shape = CircleShape
    )
}

@Composable
private fun ResilientCover(
    candidates: List<String>,
    referer: String?,
    label: String,
    description: String,
    modifier: Modifier,
    contentScale: ContentScale,
    shape: Shape
) {
    val context = LocalContext.current
    var attempt by remember(candidates) { mutableIntStateOf(0) }
    var exhausted by remember(candidates) { mutableStateOf(candidates.isEmpty()) }

    Box(modifier.background(CoverBackground, shape), contentAlignment = Alignment.Center) {
        Text(CoverImagePolicy.initial(label), color = CoverForeground, fontWeight = FontWeight.Bold)
        if (!exhausted && candidates.isNotEmpty()) {
            val url = candidates[attempt.coerceAtMost(candidates.lastIndex)]
            val request = remember(context, url, referer) {
                ImageRequest.Builder(context)
                    .data(coverData(url))
                    .setHeader("User-Agent", SourceReaderPolicy.BROWSER_USER_AGENT)
                    .setHeader("Accept", SourceReaderPolicy.IMAGE_ACCEPT)
                    .setHeader("Accept-Language", SourceReaderPolicy.ACCEPT_LANGUAGE)
                    .apply { referer?.takeIf { it.isNotBlank() }?.let { setHeader("Referer", it) } }
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = description,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
                onError = {
                    if (attempt >= candidates.lastIndex) exhausted = true else attempt++
                }
            )
        }
    }
}
