package app.shirowa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MangaDexProvider : SourceProvider {

    override val id = "mangadex"
    override val displayName = "MangaDex"

    private val baseUrl = "https://api.mangadex.org"

    private suspend fun request(path: String): JSONObject =
        withContext(Dispatchers.IO) {
            val connection = URL("$baseUrl$path")
                .openConnection() as HttpURLConnection

            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.setRequestProperty(
                    "User-Agent",
                    "Shirowa/0.3.0 (Android)"
                )
                connection.setRequestProperty(
                    "Accept",
                    "application/json"
                )

                val code = connection.responseCode
                if (code !in 200..299) {
                    throw Exception("MangaDex returned HTTP $code")
                }

                val body = connection.inputStream
                    .bufferedReader()
                    .use { it.readText() }

                JSONObject(body)
            } finally {
                connection.disconnect()
            }
        }

    private fun localized(json: JSONObject): String {
        if (json.has("en")) return json.optString("en")
        val keys = json.keys()
        return if (keys.hasNext()) json.optString(keys.next()) else ""
    }

    override suspend fun search(query: String): List<SourceTitle> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")

        val searchPart = if (query.isBlank()) {
            "order%5BfollowedCount%5D=desc"
        } else {
            "title=$encoded"
        }

        val response = request(
            "/manga?$searchPart" +
                "&limit=20" +
                "&contentRating%5B%5D=safe" +
                "&includes%5B%5D=cover_art"
        )

        val data = response.optJSONArray("data") ?: return emptyList()

        return (0 until data.length()).mapNotNull { index ->
            val manga = data.optJSONObject(index) ?: return@mapNotNull null
            val attributes = manga.optJSONObject("attributes")
                ?: return@mapNotNull null

            val title = localized(
                attributes.optJSONObject("title") ?: JSONObject()
            )

            val description = localized(
                attributes.optJSONObject("description") ?: JSONObject()
            )

            val relationships = manga.optJSONArray("relationships")
            var coverUrl: String? = null

            if (relationships != null) {
                for (i in 0 until relationships.length()) {
                    val relation = relationships.optJSONObject(i) ?: continue
                    if (relation.optString("type") == "cover_art") {
                        val filename = relation
                            .optJSONObject("attributes")
                            ?.optString("fileName")
                            .orEmpty()

                        if (filename.isNotBlank()) {
                            coverUrl =
                                "https://uploads.mangadex.org/covers/" +
                                "${manga.optString("id")}/$filename.256.jpg"
                        }
                        break
                    }
                }
            }

            SourceTitle(
                id = manga.optString("id"),
                title = title.ifBlank { "Untitled" },
                description = description,
                coverUrl = coverUrl
            )
        }
    }


    override suspend fun chapters(titleId: String): List<SourceChapter> {
        val allChapters = mutableListOf<SourceChapter>()
        var offset = 0
        val limit = 500

        while (true) {
            val response = request(
                "/manga/$titleId/feed" +
                    "?limit=$limit" +
                    "&offset=$offset" +
                    "&translatedLanguage%5B%5D=en" +
                    "&contentRating%5B%5D=safe" +
                    "&order%5Bchapter%5D=desc"
            )

            val data = response.optJSONArray("data") ?: break
            if (data.length() == 0) break

            for (index in 0 until data.length()) {
                val chapter = data.optJSONObject(index) ?: continue
                val attributes = chapter.optJSONObject("attributes") ?: continue

                val numberText = attributes.optString("chapter")
                val number = numberText.toFloatOrNull()
                val title = attributes.optString("title")

                allChapters.add(
                    SourceChapter(
                        id = chapter.optString("id"),
                        name = when {
                            title.isNotBlank() -> title
                            number != null -> "Chapter $number"
                            else -> "Chapter"
                        },
                        number = number
                    )
                )
            }

            offset += data.length()

            val total = response.optInt("total", offset)
            if (offset >= total) break
        }

        return allChapters
    }

    override suspend fun pages(chapterId: String): List<String> {
        val response = request("/at-home/server/$chapterId")
        val base = response.optString("baseUrl")
        val chapter = response.optJSONObject("chapter") ?: return emptyList()
        val hash = chapter.optString("hash")
        val files = chapter.optJSONArray("dataSaver") ?: return emptyList()

        if (base.isBlank() || hash.isBlank()) return emptyList()

        return (0 until files.length()).mapNotNull { index ->
            val filename = files.optString(index)
            if (filename.isBlank()) null
            else "$base/data-saver/$hash/$filename"
        }
    }
}
