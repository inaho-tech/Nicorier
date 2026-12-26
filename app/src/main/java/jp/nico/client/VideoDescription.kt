package jp.nico.client

import android.text.Html
import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val hashtag = Regex("[#＃]([\\p{L}\\p{M}\\p{N}_]+)")

internal fun videoDescription(
    html: String, videoUrl: String, styles: TextLinkStyles,
    openUrl: (String) -> Unit, searchTag: (String) -> Unit,
): AnnotatedString {
    val parsed = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT)
    val plain = parsed.toString()
    val builder = AnnotatedString.Builder(plain)
    val linked = mutableListOf<IntRange>()
    val base = videoUrl.toHttpUrlOrNull()

    fun annotate(start: Int, end: Int, link: LinkAnnotation) {
        if (start < 0 || start >= end || linked.any { start <= it.last && end > it.first }) return
        when (link) {
            is LinkAnnotation.Url -> builder.addLink(link, start, end)
            is LinkAnnotation.Clickable -> builder.addLink(link, start, end)
        }
        linked += start until end
    }

    fun tagLink(tag: String) = LinkAnnotation.Clickable(tag, styles) { searchTag(tag) }
    fun urlLink(url: String) = LinkAnnotation.Url(url, styles) { openUrl(url) }

    for (span in parsed.getSpans(0, parsed.length, URLSpan::class.java)) {
        val start = parsed.getSpanStart(span)
        val end = parsed.getSpanEnd(span)
        val tag = hashtag.matchEntire(plain.substring(start, end).trim())?.groupValues?.get(1)
        if (tag != null) {
            annotate(start, end, tagLink(tag))
        } else {
            val url = base?.resolve(span.url)?.toString() ?: span.url.toHttpUrlOrNull()?.toString() ?: continue
            annotate(start, end, urlLink(url))
        }
    }

    val webLinks = SpannableString(plain)
    Linkify.addLinks(webLinks, Linkify.WEB_URLS)
    for (span in webLinks.getSpans(0, webLinks.length, URLSpan::class.java)) {
        annotate(webLinks.getSpanStart(span), webLinks.getSpanEnd(span), urlLink(span.url))
    }
    for (match in hashtag.findAll(plain)) {
        annotate(match.range.first, match.range.last + 1, tagLink(match.groupValues[1]))
    }

    val start = plain.indexOfFirst { !it.isWhitespace() }
    if (start < 0) return AnnotatedString("")
    return builder.toAnnotatedString().subSequence(start, plain.indexOfLast { !it.isWhitespace() } + 1)
}
