package app.shirowa.data

object SourceDirectory {
    private val catalogCapabilities = setOf(
        SourceCapability.CATALOG, SourceCapability.MANGA_DETAILS
    )
    private val experimentalCapabilities = setOf(
        SourceCapability.SEARCH, SourceCapability.CATALOG, SourceCapability.MANGA_DETAILS,
        SourceCapability.CHAPTER_LIST, SourceCapability.CHAPTER_PAGES,
        SourceCapability.READING, SourceCapability.UNIFIED_CHAPTER_SEARCH
    )
    private val mangaDexCapabilities = experimentalCapabilities + setOf(
        SourceCapability.READING, SourceCapability.UNIFIED_CHAPTER_SEARCH
    )

    val entries: List<SourceEntry> = buildList {
        fun official(name: String, url: String) = add(SourceEntry(
            "official-" + size, name, url, SourceCategory.OFFICIAL, SourceMode.UNAVAILABLE,
            status = SourceImplementationStatus.UNAVAILABLE
        ))
        fun community(name: String, url: String, native: Boolean = false) {
            val id = name.lowercase().replace(Regex("[^a-z0-9]+"), "-")
            when (name) {
                "MangaDex" -> add(SourceEntry(
                    "mangadex", name, url, SourceCategory.COMMUNITY, SourceMode.NATIVE_API,
                    status = SourceImplementationStatus.DEDICATED_API,
                    note = "Dedicated public API adapter; native chapter reading is verified after an in-app end-to-end test.",
                    capabilities = mangaDexCapabilities,
                    readingVerified = false,
                    safeContentAccess = true
                ))
                "MyAnimeList Manga", "Kitsu", "AniList Manga", "MangaUpdates",
                "Anime-Planet", "Novel Updates" -> add(SourceEntry(
                    id, name, url, SourceCategory.COMMUNITY, SourceMode.UNAVAILABLE,
                    note = "Catalog metadata only; no native chapter-page adapter is registered.",
                    status = SourceImplementationStatus.CATALOG_ONLY,
                    capabilities = catalogCapabilities
                ))
                else -> add(SourceEntry(
                    id, name, url, SourceCategory.COMMUNITY,
                    if (native) SourceMode.NATIVE_API else SourceMode.NATIVE_PARSER,
                    note = "Generic Madara/Themesia selectors are implemented; this source has not been individually verified.",
                    status = SourceImplementationStatus.PARSER_UNVERIFIED,
                    capabilities = experimentalCapabilities,
                    readingVerified = false
                ))
            }
        }
        fun group(name: String, url: String) {
            // Asura's responsive site is JS-rendered; its public JSON API is the reliable path.
            if (name == "Asura Scans") {
                add(SourceEntry(
                    "asura-scans", name, url, SourceCategory.SCANLATION, SourceMode.NATIVE_API,
                    note = "Dedicated public JSON API adapter; native chapter reading is verified after an in-app end-to-end test.",
                    status = SourceImplementationStatus.DEDICATED_API,
                    capabilities = mangaDexCapabilities,
                    readingVerified = false,
                    safeContentAccess = true
                ))
                return
            }
            add(SourceEntry(
                "group-" + size, name, url, SourceCategory.SCANLATION, SourceMode.NATIVE_PARSER,
                note = "Generic HTML parser implemented; source-specific compatibility is unverified.",
                status = SourceImplementationStatus.PARSER_UNVERIFIED,
                capabilities = experimentalCapabilities,
                readingVerified = false
            ))
        }

        // Official publisher/platform entries: unavailable until a documented permitted integration exists.
        official("WEBTOON", "https://www.webtoons.com/"); official("MANGA Plus", "https://mangaplus.shueisha.co.jp/")
        official("VIZ Manga", "https://www.viz.com/"); official("K MANGA", "https://kmanga.kodansha.com/")
        official("Manta", "https://manta.net/"); official("Tapas", "https://tapas.io/")
        official("Tappytoon", "https://www.tappytoon.com/"); official("Lezhin Comics", "https://www.lezhinus.com/")
        official("Pocket Comics", "https://www.pocketcomics.com/"); official("INKR Comics", "https://inkr.com/")
        official("Comikey", "https://comikey.com/"); official("Toomics", "https://toomics.com/")
        official("Bomtoon", "https://www.bomtoon.com/"); official("RIDI", "https://ridibooks.com/")
        official("KakaoPage", "https://page.kakao.com/"); official("Kakao Webtoon", "https://webtoon.kakao.com/")
        official("Naver Series", "https://series.naver.com/"); official("Naver Webtoon", "https://comic.naver.com/")
        official("Piccoma", "https://piccoma.com/"); official("LINE Manga", "https://manga.line.me/")
        official("BookWalker", "https://global.bookwalker.jp/"); official("MangaPlaza", "https://mangaplaza.com/")
        official("Azuki", "https://www.azuki.co/"); official("Mangamo", "https://www.mangamo.com/")
        official("Manga UP!", "https://global.manga-up.com/"); official("MangaHot", "https://mangahot.jp/")
        official("Sunday Webry", "https://www.sunday-webry.com/"); official("Magazine Pocket", "https://pocket.shonenmagazine.com/")
        official("Ganma!", "https://ganma.jp/"); official("Cycomi", "https://cycomi.com/")

        // Community catalog/API and HTML-template sources.
        community("MangaDex", "https://mangadex.org/", true); community("MangaUpdates", "https://www.mangaupdates.com/")
        community("AniList Manga", "https://anilist.co/search/manga"); community("MyAnimeList Manga", "https://myanimelist.net/manga.php")
        community("Kitsu", "https://kitsu.io/manga"); community("Anime-Planet", "https://www.anime-planet.com/manga/")
        community("Novel Updates", "https://www.novelupdates.com/"); community("MangaPark", "https://mangapark.io/")
        community("MangaFire", "https://mangafire.to/"); community("MangaReader", "https://mangareader.to/")
        community("MangaBuddy", "https://mangabuddy.com/"); community("MangaKakalot", "https://mangakakalot.com/")
        community("MangaSee", "https://mangasee123.com/"); community("Bato.to", "https://bato.to/")
        community("ComicK", "https://comick.io/"); community("WeebCentral", "https://weebcentral.com/"); community("MangaKatana", "https://mangakatana.com/")
        community("MangaNato", "https://manganato.com/"); community("MangaReader.to", "https://mangareader.to/")
        community("MangaOwl", "https://mangaowl.net/"); community("MangaHere", "https://www.mangahere.cc/")
        community("KissManga", "https://kissmanga.com/"); community("MangaTown", "https://www.mangatown.com/")
        community("MangaFreak", "https://mangafreak.me/"); community("MangaStream", "https://mangastream.moe/")
        community("MangaHub", "https://mangahub.io/"); community("MangaTX", "https://mangatx.com/")
        community("MangaGo", "https://www.mangago.me/"); community("MangaOni", "https://mangaoni.com/")
        community("MangaGeko", "https://mangageko.com/")
        community("MangaPill", "https://mangapill.com/"); community("MangaZip", "https://mangazip.org/")
        community("MangaDex Forums", "https://forums.mangadex.org/"); community("MangaCola", "https://mangacola.com/")
        community("MangaHihi", "https://mangahihi.com/")

        // Group and scanlation directory entries remain experimental until individually validated.
        // Dedicated API providers (individually implemented)
        add(SourceEntry(
            "reaperscans", "Reaper Scans", "https://reaperscans.com/", SourceCategory.SCANLATION, SourceMode.NATIVE_API,
            note = "Dedicated public JSON API adapter; native chapter reading is verified after an in-app end-to-end test.",
            status = SourceImplementationStatus.DEDICATED_API,
            capabilities = mangaDexCapabilities,
            readingVerified = false,
            safeContentAccess = true
        ))
        add(SourceEntry(
            "flamecomics", "Flame Comics", "https://flamecomics.com/", SourceCategory.SCANLATION, SourceMode.NATIVE_API,
            note = "Dedicated HTML parser adapter; native chapter reading is verified after an in-app end-to-end test.",
            status = SourceImplementationStatus.DEDICATED_API,
            capabilities = mangaDexCapabilities,
            readingVerified = false,
            safeContentAccess = true
        ))
        add(SourceEntry(
            "luminousscans", "Luminous Scans", "https://luminousscans.com/", SourceCategory.SCANLATION, SourceMode.NATIVE_API,
            note = "Dedicated public JSON API adapter; native chapter reading is verified after an in-app end-to-end test.",
            status = SourceImplementationStatus.DEDICATED_API,
            capabilities = mangaDexCapabilities,
            readingVerified = false,
            safeContentAccess = true
        ))
        add(SourceEntry(
            "voidscans", "Void Scans", "https://void-scans.com/", SourceCategory.SCANLATION, SourceMode.NATIVE_API,
            note = "Dedicated public JSON API adapter; native chapter reading is verified after an in-app end-to-end test.",
            status = SourceImplementationStatus.DEDICATED_API,
            capabilities = mangaDexCapabilities,
            readingVerified = false,
            safeContentAccess = true
        ))
        add(SourceEntry(
            "manhuaplus", "ManhuaPlus", "https://manhuaplus.org/", SourceCategory.SCANLATION, SourceMode.NATIVE_API,
            note = "Dedicated HTML parser adapter; native chapter reading is verified after an in-app end-to-end test.",
            status = SourceImplementationStatus.DEDICATED_API,
            capabilities = mangaDexCapabilities,
            readingVerified = false,
            safeContentAccess = true
        ))
        add(SourceEntry(
            "toonily", "Toonily", "https://toonily.com/", SourceCategory.SCANLATION, SourceMode.NATIVE_API,
            note = "Dedicated HTML parser adapter; native chapter reading is verified after an in-app end-to-end test.",
            status = SourceImplementationStatus.DEDICATED_API,
            capabilities = mangaDexCapabilities,
            readingVerified = false,
            safeContentAccess = true
        ))
        group("Reset Scans", "https://reset-scans.com/"); group("Leviatan Scans", "https://leviatanscans.com/")
        group("Alpha Scans", "https://alphascans.org/"); group("Immortal Updates", "https://immortalupdates.com/")
        group("Night Scans", "https://nightscans.net/"); group("Zero Scans", "https://zeroscans.com/")
        group("Realm Scans", "https://realmscans.com/"); group("Asura Light", "https://asuralight.com/")
        group("MangaLife", "https://manga4life.com/"); group("KunManga", "https://kunmanga.com/")
        group("Harimanga", "https://harimanga.com/"); group("ManhuaUS", "https://manhuaus.com/")
        group("ManhuaScan", "https://manhuascan.com/"); group("ManhwaClan", "https://manhwaclan.com/")
        group("Manhwa18", "https://manhwa18.cc/"); group("Webtoon.xyz", "https://webtoon.xyz/")
        group("MangaSY", "https://mangasy.com/"); group("MangaRaw", "https://mangaraw.to/")
        group("Rawkuma", "https://rawkuma.com/"); group("Korean Webtoons", "https://www.mangaupdates.com/")
        group("Scanlation Wiki", "https://www.mangaupdates.com/groups.html")
        group("Bored Corona Kids", "https://boredcoronakids.com/"); group("Gourmet Scans", "https://gourmetscans.net/")
        group("Cursed Speech", "https://cursed-speech.com/"); group("Dragon Tea", "https://dragontea.ink/")
        group("Trinitia Scans", "https://trinitiascans.com/"); group("SushiScan", "https://sushiscan.net/")
        group("Kun Manga Groups", "https://kunmanga.com/")
    }
}
