package com.example.ui.theme

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object DrawableBitmapCache {
    // Cache up to 16MB of downsampled UI illustrations in memory so switching screens is instant
    private val cache = object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

private fun decodeSampledDrawable(
    context: Context,
    @DrawableRes resId: Int,
    reqMaxPx: Int
): ImageBitmap? {
    val res = context.resources
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeResource(res, resId, bounds)
    val srcWidth = bounds.outWidth
    val srcHeight = bounds.outHeight
    if (srcWidth <= 0 || srcHeight <= 0) return null

    var sampleSize = 1
    val safeTarget = reqMaxPx.coerceAtLeast(128)
    while ((srcWidth / (sampleSize * 2)) >= safeTarget &&
        (srcHeight / (sampleSize * 2)) >= safeTarget
    ) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
    }
    val bmp = BitmapFactory.decodeResource(res, resId, decodeOpts) ?: return null
    return bmp.asImageBitmap()
}

/**
 * Decodes large pre-bundled raster drawables off the main thread at an appropriate downsampled
 * resolution and caches the resulting ImageBitmap in memory, preventing first-frame UI-thread
 * stalls and oversized GPU texture uploads.
 */
@Composable
fun AsyncDrawableImage(
    @DrawableRes resId: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetMaxSize: Dp = 280.dp,
    placeholderColor: Color = Color(0xFFFBF6E9),
    onBitmapLoadedForTest: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val targetPx = remember(density, targetMaxSize) {
        with(density) { targetMaxSize.roundToPx().coerceIn(192, 960) }
    }
    val cacheKey = remember(resId, targetPx) { "${resId}_$targetPx" }
    val cached = remember(cacheKey) { DrawableBitmapCache.get(cacheKey) }

    val loadedState by produceState<Pair<String, ImageBitmap>?>(
        initialValue = cached?.let { cacheKey to it },
        key1 = cacheKey
    ) {
        val hit = DrawableBitmapCache.get(cacheKey)
        if (hit != null) {
            value = cacheKey to hit
            onBitmapLoadedForTest?.invoke(resId)
            return@produceState
        }
        val decoded = withContext(Dispatchers.IO) {
            runCatching { decodeSampledDrawable(context.applicationContext, resId, targetPx) }.getOrNull()
        }
        if (decoded != null) {
            DrawableBitmapCache.put(cacheKey, decoded)
            value = cacheKey to decoded
            onBitmapLoadedForTest?.invoke(resId)
        }
    }

    val bitmap = cached ?: loadedState?.takeIf { it.first == cacheKey }?.second ?: loadedState?.second
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale
        )
    } else {
        Box(modifier = modifier.background(placeholderColor))
    }
}
