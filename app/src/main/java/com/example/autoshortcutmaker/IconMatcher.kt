package com.example.autoshortcutmaker

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.sqrt

data class CustomIconEntry(
    val id: String,
    val normalizedName: String,
    val bitmap: Bitmap,
    val signature: FloatArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CustomIconEntry) return false
        return id == other.id
    }

    override fun hashCode(): Int = id.hashCode()
}

object IconMatcher {
    private const val MIN_SILHOUETTE_SIMILARITY = 0.88f

    fun matchIconForApp(
        packageName: String,
        appLabel: String,
        appIcon: Bitmap?,
        candidates: List<CustomIconEntry>,
        usedIconIds: MutableSet<String>
    ): CustomIconEntry? {
        val available = candidates.filter { it.id !in usedIconIds }
        if (available.isEmpty()) return null

        val normPkg = normalizeKey(packageName)
        val normLabel = normalizeKey(appLabel)
        val pkgTail = normalizeKey(packageName.substringAfterLast('.'))

        // 1. Точное совпадение по пакету, названию или последней части пакета
        available.firstOrNull { icon ->
            icon.normalizedName == normPkg ||
                icon.normalizedName == normLabel ||
                (pkgTail.length >= 3 && icon.normalizedName == pkgTail)
        }?.let { matched ->
            usedIconIds.add(matched.id)
            return matched
        }

        // 2. Вхождение названия приложения (длина от 3 символов, чтобы избежать случайных совпадений)
        if (normLabel.length >= 3) {
            available.firstOrNull { icon ->
                icon.normalizedName.contains(normLabel) || normLabel.contains(icon.normalizedName)
            }?.let { matched ->
                usedIconIds.add(matched.id)
                return matched
            }
        }

        // 3. Подбор по силуэту только при высоком пороге сходства и среди свободных иконок
        val sourceBitmap = appIcon ?: return null
        val sourceSig = buildAlphaSignature(sourceBitmap)

        val bestMatch = available
            .map { icon -> icon to cosineSimilarity(sourceSig, icon.signature) }
            .filter { (_, score) -> score >= MIN_SILHOUETTE_SIMILARITY }
            .maxByOrNull { (_, score) -> score }
            ?.first

        if (bestMatch != null) {
            usedIconIds.add(bestMatch.id)
        }
        return bestMatch
    }

    fun normalizeKey(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9а-яё.]"), "")

    fun buildAlphaSignature(bitmap: Bitmap, size: Int = 16): FloatArray {
        val safeSource = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
        val scaled = Bitmap.createScaledBitmap(safeSource, size, size, true)
        val out = FloatArray(size * size)
        var normSq = 0f

        for (y in 0 until size) {
            for (x in 0 until size) {
                val pixel = scaled.getPixel(x, y)
                val alpha = Color.alpha(pixel) / 255f
                val lum = (
                    0.299f * Color.red(pixel) +
                        0.587f * Color.green(pixel) +
                        0.114f * Color.blue(pixel)
                    ) / 255f
                val value = alpha * (0.25f + 0.75f * lum)
                out[y * size + x] = value
                normSq += value * value
            }
        }

        if (scaled !== safeSource) scaled.recycle()
        if (safeSource !== bitmap) safeSource.recycle()

        val norm = sqrt(normSq)
        if (norm > 1e-6f) {
            for (i in out.indices) out[i] /= norm
        }
        return out
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot.coerceIn(-1f, 1f)
    }
}
