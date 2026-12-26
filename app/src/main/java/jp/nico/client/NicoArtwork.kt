package jp.nico.client

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale

internal suspend fun loadNicoArtwork(context: Context, source: Any): Bitmap? {
    val request = ImageRequest.Builder(context)
        .data(source)
        .size(512)
        .scale(Scale.FIT)
        .precision(Precision.EXACT)
        .allowHardware(false)
        .build()
    val result = context.imageLoader.execute(request) as? SuccessResult
    return (result?.drawable as? BitmapDrawable)?.bitmap
}
