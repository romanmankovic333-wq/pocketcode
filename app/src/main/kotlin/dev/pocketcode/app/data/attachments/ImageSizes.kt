package dev.pocketcode.app.data.attachments

object ImageSizes {
    /** Степень двойки для BitmapFactory.Options.inSampleSize. */
    fun sampleSizeFor(width: Int, height: Int, maxSide: Int): Int {
        if (width <= 0 || height <= 0 || maxSide <= 0) return 1
        var sample = 1
        val largest = maxOf(width, height)
        while (largest / sample > maxSide) sample *= 2
        return sample
    }
}
