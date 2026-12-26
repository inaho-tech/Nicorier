package jp.nico.client

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.NeedLoginException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import java.io.IOException

enum class WatchIssue(val title: String, val loginRelevant: Boolean) {
    Login("ログインが必要な動画です", true),
    Age("年齢制限のある動画です", true),
    Premium("プレミアム会員向けの動画です", true),
    Membership("チャンネル会員向けの動画です", true),
    Paid("購入が必要な動画です", true),
    Region("現在の地域からは視聴できません", false),
    Unavailable("動画が公開されていません", false),
    Permission("この動画の視聴が制限されています", true),
}

internal class WatchAccessException(val issue: WatchIssue) : IOException(issue.title)

internal object WatchAccess {
    fun fromWatchFailure(response: Response, cause: Exception): WatchIssue? {
        val html = response.responseBody()
        val data = runCatching {
            val embedded = NicoPageParser.response(html)
            if (embedded.has("\$watchV4")) embedded.getObject("\$watchV4").getObject("data") else embedded
        }.getOrNull()
        if (data != null) {
            fromData(data)?.let { return it }
        }
        val finalUrl = response.latestUrl().toHttpUrlOrNull()
        if (finalUrl?.host == "account.nicovideo.jp") return WatchIssue.Login
        if (cause is GeographicRestrictionException) return WatchIssue.Region
        if (cause is NeedLoginException) return WatchIssue.Login
        if (response.responseCode() == 404 || response.responseCode() == 410) return WatchIssue.Unavailable

        val message = Jsoup.parse(html).selectFirst("p.fail-message, .fail-message")?.text().orEmpty() +
            " " + cause.message.orEmpty()
        return when {
            message.contains("年齢") || message.contains("成人") || message.contains("age restrict", true) -> WatchIssue.Age
            message.contains("ログイン") || message.contains("requires login", true) -> WatchIssue.Login
            message.contains("チャンネル会員") || message.contains("channel member", true) -> WatchIssue.Membership
            message.contains("プレミアム") || message.contains("premium", true) -> WatchIssue.Premium
            message.contains("購入") || message.contains("有料") || cause is PaidContentException -> WatchIssue.Paid
            response.responseCode() == 401 -> WatchIssue.Login
            response.responseCode() == 403 -> WatchIssue.Permission
            cause is ContentNotAvailableException -> WatchIssue.Unavailable
            else -> null
        }
    }

    fun fromStreamFailure(response: Response, watch: JsonObject): WatchIssue? {
        val meta = runCatching { JsonParser.`object`().from(response.responseBody()).getObject("meta") }.getOrNull()
        fromCode(meta?.getString("reasonCode").orEmpty())?.let { return it }
        fromCode(meta?.getString("errorCode").orEmpty())?.let { return it }
        if (response.responseCode() == 401) return WatchIssue.Login
        if (response.responseCode() == 404 || response.responseCode() == 410) return WatchIssue.Unavailable
        return if (response.responseCode() == 403) fromData(watch) ?: WatchIssue.Permission else null
    }

    fun fromData(data: JsonObject): WatchIssue? {
        fromCode(data.getString("reasonCode", ""))?.let { return it }
        fromCode(data.getString("errorCode", ""))?.let { return it }
        val payment = data.getObject("payment")
        val video = payment.getObject("video")
        val billing = video.getString("billingType", payment.getString("billingType", ""))
        val audience = payment.getString("watchableUserType", "")
        return when {
            video.getBoolean("isPremium") || audience == "premium_only" -> WatchIssue.Premium
            billing == "member_only" || audience == "member_only" -> WatchIssue.Membership
            audience == "purchaser" || billing in setOf("payment", "paid", "rental", "ticket", "sell") ||
                data.getString("okReason") == "PAYMENT_PREVIEW_SUPPORTED" -> WatchIssue.Paid
            else -> null
        }
    }

    private fun fromCode(code: String): WatchIssue? {
        val normalized = code.uppercase(java.util.Locale.ROOT)
        return when {
            normalized.contains("HARMFUL") || normalized.contains("AGE_RESTRICT") ||
                normalized.contains("ADULT") || normalized.contains("AGE_LIMIT") -> WatchIssue.Age
            normalized.contains("DOMESTIC") || normalized.contains("GEO_RESTRICT") ||
                normalized.contains("REGION_RESTRICT") -> WatchIssue.Region
            normalized.contains("PREMIUM") -> WatchIssue.Premium
            normalized.contains("MEMBER_ONLY") || normalized.contains("MEMBERSHIP_REQUIRED") -> WatchIssue.Membership
            normalized.contains("PAYMENT") || normalized.contains("PURCHASE") -> WatchIssue.Paid
            normalized.contains("LOGIN") || normalized == "UNAUTHORIZED" -> WatchIssue.Login
            normalized.contains("NOT_FOUND") || normalized.contains("DELETED") || normalized == "PRIVATE" ->
                WatchIssue.Unavailable
            else -> null
        }
    }
}

