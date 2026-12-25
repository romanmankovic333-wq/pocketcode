package dev.pocketcode.app.data.attachments

import kotlin.test.Test
import kotlin.test.assertEquals

class ImageSizesTest {
    @Test
    fun small_image_keeps_sample_one() {
        assertEquals(1, ImageSizes.sampleSizeFor(1000, 800, 1568))
    }

    @Test
    fun large_image_uses_power_of_two_sample() {
        assertEquals(2, ImageSizes.sampleSizeFor(3000, 2000, 1568))
        assertEquals(4, ImageSizes.sampleSizeFor(4000, 3000, 1568))
        assertEquals(8, ImageSizes.sampleSizeFor(6000, 5000, 1024))
    }

    @Test
    fun invalid_dimensions_fall_back_to_one() {
        assertEquals(1, ImageSizes.sampleSizeFor(0, 100, 512))
        assertEquals(1, ImageSizes.sampleSizeFor(100, 0, 512))
        assertEquals(1, ImageSizes.sampleSizeFor(100, 100, 0))
    }
}
