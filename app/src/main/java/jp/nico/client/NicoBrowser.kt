package jp.nico.client

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun Context.openInBrowser(url: String): Boolean {
    val target = url.toHttpUrlOrNull() ?: return false
    val browserLookup = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/"))
        .addCategory(Intent.CATEGORY_BROWSABLE)
    val manager = packageManager
    val preferred = manager.resolveActivity(browserLookup, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    val browsers = manager.queryIntentActivities(browserLookup, PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo.packageName }
        .filterNot { it == packageName }
        .distinct()
        .sortedByDescending { it == preferred }
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target.toString())).addCategory(Intent.CATEGORY_BROWSABLE)
    for (browser in browsers) {
        try {
            startActivity(intent.setPackage(browser))
            return true
        } catch (_: ActivityNotFoundException) {
            // The browser may have been removed or accept only one web scheme.
        }
    }
    return false
}
