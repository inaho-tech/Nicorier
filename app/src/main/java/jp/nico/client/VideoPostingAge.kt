package jp.nico.client

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay

private val nicoPostingZone = ZoneId.of("Asia/Tokyo")

@Composable
internal fun videoPostingAge(postedAt: Long): String {
    if (postedAt < 0) return ""
    return key(postedAt) {
        val age by produceState(relativePostingAge(postedAt, Instant.now())) {
            while (true) {
                val now = Instant.now()
                value = relativePostingAge(postedAt, now)
                val seconds = (now.epochSecond - postedAt).coerceAtLeast(0)
                val interval = when {
                    seconds < 60 -> 1L
                    seconds < 3_600 -> 60L
                    else -> 3_600L
                }
                delay((interval - seconds % interval) * 1_000 - now.nano / 1_000_000)
            }
        }
        age
    }
}

private fun relativePostingAge(postedAt: Long, now: Instant): String {
    val seconds = (now.epochSecond - postedAt).coerceAtLeast(0)
    val days = seconds / 86_400
    if (seconds < 60) return "${seconds}秒前"
    if (seconds < 3_600) return "${seconds / 60}分前"
    if (days == 0L) return "${seconds / 3_600}時間前"
    if (days < 7) return "${days}日前"
    val posted = Instant.ofEpochSecond(postedAt).atZone(nicoPostingZone).toLocalDateTime()
    val current = now.atZone(nicoPostingZone).toLocalDateTime()
    val calendarDifference = (current.year - posted.year) * 12L + current.monthValue - posted.monthValue
    val months = calendarDifference - if (posted.plusMonths(calendarDifference).isAfter(current)) 1 else 0
    return when {
        months < 1 -> "${days / 7}週間前"
        months < 12 -> "${months}か月前"
        else -> "${months / 12}年前"
    }
}
