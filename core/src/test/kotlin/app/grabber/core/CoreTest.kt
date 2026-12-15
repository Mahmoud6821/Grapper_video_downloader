package app.grabber.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private val youtubeLike = listOf(
        FormatInfo("140", "m4a", 0, "none", "mp4a.40.2", 4_000_000),
        FormatInfo("251", "webm", 0, "none", "opus", 3_500_000),
        FormatInfo("137", "mp4", 1080, "avc1", "none", 80_000_000),
        FormatInfo("136", "mp4", 720, "avc1", "none", 37_000_000),
        FormatInfo("22", "mp4", 720, "avc1", "mp4a", 40_000_000),
        FormatInfo("18", "mp4", 360, "avc1", "mp4a", 0, tbrKbps = 500),
    )

    @Test fun optionsListBestThenHeightsThenAudio() {
        val keys = Formats.options(youtubeLike, durationSec = 252).map { it.key }
        assertEquals(listOf("video:best", "video:1080", "video:720", "video:360", "audio:m4a", "audio:mp3"), keys)
    }

    @Test fun videoOnlySizeAddsBestAudio() {
        val o = Formats.options(youtubeLike).first { it.key == "video:1080" }
        assertEquals(84_000_000L, o.estimatedBytes)
    }

    @Test fun sizeFromBitrateWhenFilesizeMissing() {
        val o = Formats.options(youtubeLike, durationSec = 100).first { it.key == "video:360" }
        assertEquals(500L * 1000 / 8 * 100, o.estimatedBytes)
    }

    @Test fun oddHeightsSnap() {
        assertEquals(1080, Formats.snapHeight(1088))
        assertEquals(720, Formats.snapHeight(704))
    }

    @Test fun singleFileSiteGetsBestOnly() {
        val keys = Formats.options(listOf(FormatInfo("0", "mp4", 0, null, null, 1000))).map { it.key }
        assertEquals(listOf("video:best"), keys)
    }

    @Test fun argsForHeightCapsAndMerges() {
        val args = Formats.argsFor("video:720")
        assertTrue(args.contains("bv*[height<=720]+ba/b[height<=720]/bv*+ba/b"))
        assertTrue(args.contains("--merge-output-format"))
    }

    @Test fun argsForAudioExtracts() {
        assertEquals(listOf("-f", "ba", "-x", "--audio-format", "mp3", "--audio-quality", "0"), Formats.argsFor("audio:mp3"))
        assertEquals(MediaKind.AUDIO, Formats.kindOf("audio:m4a"))
        assertEquals(MediaKind.VIDEO, Formats.kindOf("video:best"))
    }

    @Test fun unknownKeyFallsBackToBest() {
        assertEquals(Formats.argsFor("video:best"), Formats.argsFor("nonsense"))
    }

    @Test fun extractsLinkFromSharedText() {
        assertEquals("https://youtu.be/abc123", Links.extract("Watch this! https://youtu.be/abc123."))
        assertEquals("https://x.com/a/status/1?s=20", Links.extract("https://x.com/a/status/1?s=20 via X"))
        assertNull(Links.extract("no link here"))
        assertNull(Links.extract(null))
    }

    @Test fun humanSizes() {
        assertEquals("Size unknown", Sizes.human(0))
        assertEquals("512 B", Sizes.human(512))
        assertEquals("86.0 MB", Sizes.human(86L * 1024 * 1024))
        assertEquals("4:12", Sizes.duration(252))
        assertEquals("1:01:01", Sizes.duration(3661))
        assertEquals("10s left", Sizes.eta(10))
    }

    @Test fun safeFileNames() {
        assertEquals("a_b_c.mp4", FileNames.safe("a/b:c", "mp4"))
        assertEquals("download.m4a", FileNames.safe("  ...  ", "m4a"))
    }
}
