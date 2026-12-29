package io.github.sid1524.craftfolio.pdfcraft

/** Limit memory while keeping common 12 MP and 16 MP still-image sizes. */
internal fun chooseScanPhotoSize(sizes: List<Pair<Int, Int>>): Pair<Int, Int>? {
    val valid = sizes.filter { it.first > 0 && it.second > 0 }
    fun pixels(size: Pair<Int, Int>) = size.first.toLong() * size.second
    return valid.filter { pixels(it) <= 16_777_216L }.maxByOrNull(::pixels)
        ?: valid.minByOrNull(::pixels)
}

/** Width / height of the camera frame as shown on the display. */
internal fun displayedPreviewAspect(width: Int, height: Int, sensorDegrees: Int, displayDegrees: Int): Float {
    require(width > 0 && height > 0)
    val swapped = (sensorDegrees - displayDegrees + 360) % 180 != 0
    return if (swapped) height.toFloat() / width else width.toFloat() / height
}
