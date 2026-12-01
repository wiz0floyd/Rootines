package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import java.io.ByteArrayOutputStream

data class EncodedImageIcon(
    val label: String,
    val encodedData: String
)

/**
 * Encodes user-selected images (from the zero-permission Android Photo Picker) into compact
 * WebP Base64 payloads stored inside [CustomSketchIcon.strokesData] with the prefix "img_webp:".
 * Guaranteed to stay within [SketchStrokeCodec.MAX_ENCODED_LENGTH] (16,000 chars) so uploaded
 * icons sync cleanly to Cloud Firestore and export/import seamlessly in JSON packs.
 */
object CustomIconImageCodec {
    const val IMAGE_PREFIX = "img_webp:"
    private const val MAX_PAYLOAD_CHARS = 15_500

    fun isImageIconData(strokesData: String): Boolean =
        strokesData.startsWith(IMAGE_PREFIX)

    fun decodeToBitmap(strokesData: String): Bitmap? {
        if (!isImageIconData(strokesData)) return null
        return runCatching {
            val base64 = strokesData.removePrefix(IMAGE_PREFIX)
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    fun encodeUriToIconData(context: Context, uri: Uri): Result<EncodedImageIcon> = runCatching {
        val resolver = context.contentResolver

        // Pass 1: inspect dimensions without allocating full bitmap
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        } ?: error("Could not read selected image.")

        val srcWidth = boundsOpts.outWidth
        val srcHeight = boundsOpts.outHeight
        require(srcWidth > 0 && srcHeight > 0) { "Selected file is not a supported image." }

        val targetDecodeSize = 256
        var sampleSize = 1
        while (srcWidth / (sampleSize * 2) >= targetDecodeSize &&
            srcHeight / (sampleSize * 2) >= targetDecodeSize
        ) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: error("Could not decode selected image.")

        val squareBitmap = centerCropSquare(rawBitmap)
        if (squareBitmap !== rawBitmap) {
            rawBitmap.recycle()
        }

        try {
            val encoded = compressToBudget(squareBitmap)
                ?: error("Image was too large to fit as an icon.")
            val label = queryDisplayName(context, uri)
            EncodedImageIcon(label = label, encodedData = encoded)
        } finally {
            squareBitmap.recycle()
        }
    }

    private fun centerCropSquare(source: Bitmap): Bitmap {
        val size = minOf(source.width, source.height)
        val left = (source.width - size) / 2
        val top = (source.height - size) / 2
        return Bitmap.createBitmap(source, left, top, size, size)
    }

    private fun compressToBudget(squareBitmap: Bitmap): String? {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

        val sizes = listOf(96, 80, 64, 48)
        val qualities = listOf(82, 68, 52, 38)

        for (dim in sizes) {
            val scaled = Bitmap.createScaledBitmap(squareBitmap, dim, dim, true)
            try {
                for (quality in qualities) {
                    val out = ByteArrayOutputStream()
                    scaled.compress(format, quality, out)
                    val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    val payload = "$IMAGE_PREFIX$b64"
                    if (payload.length <= MAX_PAYLOAD_CHARS) {
                        return payload
                    }
                }
            } finally {
                if (scaled !== squareBitmap) {
                    scaled.recycle()
                }
            }
        }
        return null
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        val rawName = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()

        if (rawName.isNullOrBlank()) return "Custom Icon"
        val withoutExt = rawName.substringBeforeLast('.')
        val cleaned = withoutExt
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.isBlank() || cleaned.startsWith("IMG", ignoreCase = true) || cleaned.startsWith("PXL", ignoreCase = true)) {
            "Custom Icon"
        } else {
            cleaned.take(30)
        }
    }
}
