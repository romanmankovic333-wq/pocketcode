package dev.pocketcode.core.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VideoFormatTest {
    @Test
    fun formatsMetadata() {
        val text = VideoFormat.formatInfo(
            "clip.mp4",
            VideoMetadata(
                durationMs = 12_345,
                width = 1920,
                height = 1080,
                mime = "video/mp4",
                size = 3L * 1024 * 1024,
                bitrate = 2_000_000,
                hasAudio = true,
            ),
        )
        assertTrue(text.contains("1920x1080"))
        assertTrue(text.contains("0:12.345"))
        assertTrue(text.contains("video/mp4"))
        assertTrue(text.contains("Аудио: есть"))
        assertTrue(text.contains("3.0 МБ"))
    }

    @Test
    fun brokenFileMessage() {
        val text = VideoFormat.formatInfo("bad.mp4", VideoMetadata())
        assertTrue(text.contains("Не удалось прочитать"))
    }

    @Test
    fun picksEvenFrameTimesAndCapsAtSix() {
        val times = VideoFormat.frameTimesUs(10_000, 3)
        assertEquals(listOf(0L, 5_000_000L, 10_000_000L), times)
        assertEquals(1, VideoFormat.frameTimesUs(10_000, 0).size)
        assertEquals(6, VideoFormat.frameTimesUs(10_000, 20).size)
        assertEquals(listOf(0L), VideoFormat.frameTimesUs(null, 3))
        assertEquals(listOf(5_000_000L), VideoFormat.frameTimesUs(10_000, 1))
    }
}
