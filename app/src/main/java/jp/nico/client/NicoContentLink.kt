package jp.nico.client

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal sealed interface NicoContentLink {
    data class Watch(val video: Video) : NicoContentLink
    data class Author(val publisher: Publisher) : NicoContentLink
    data class Playlist(val playlist: NicoPlaylist) : NicoContentLink
    data class Search(val query: String, val type: SearchType) : NicoContentLink

    companion object {
        private val videoHosts = setOf("www.nicovideo.jp", "sp.nicovideo.jp", "nicovideo.jp")
        private val numericId = Regex("[0-9]{1,20}")
        private val channelSlug = Regex("[A-Za-z0-9_-]{1,100}")
        private val channelSitePages = setOf("article", "articles", "blomaga", "category", "channels", "help", "live",
            "login", "my", "new", "portal", "ranking", "search", "video")
        private val authorTabs = setOf("video", "series", "mylist")

        fun fromUrl(value: String): NicoContentLink? {
            val url = value.toHttpUrlOrNull() ?: return null
            val webPort = if (url.isHttps) 443 else 80
            if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.port != webPort) return null
            Video.fromInput(url.toString())?.let { return Watch(it) }
            val path = url.pathSegments.dropLastWhile(String::isEmpty)
            val first = path.firstOrNull() ?: return null
            if (url.host == "ch.nicovideo.jp") {
                if (channelSlug.matches(first) && first.lowercase() !in channelSitePages &&
                    (path.size == 1 || path.size == 2 && path[1] == "video")) {
                    return Author(Publisher(first, "", "", channel = true))
                }
                return null
            }
            if (url.host !in videoHosts && url.host != "nico.ms") return null
            val second = path.getOrNull(1) ?: return null
            if (url.host in videoHosts && first == "user" && numericId.matches(second) &&
                (path.size == 2 || path.size == 3 && path[2] in authorTabs)) {
                return Author(Publisher(second, "", "", channel = false))
            }
            if (path.size != 2) return null
            return when (first) {
                "mylist", "series" -> if (numericId.matches(second)) {
                    val series = first == "series"
                    Playlist(NicoPlaylist(second, if (series) "シリーズ" else "マイリスト", "", -1, series))
                } else null
                "tag", "search" -> second.trim().takeIf(String::isNotEmpty)?.let { query ->
                    Search(query, if (first == "tag") SearchType.Tag else SearchType.Keyword)
                }
                else -> null
            }
        }
    }
}
