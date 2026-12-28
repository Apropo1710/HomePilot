package de.homepilot.app

import org.junit.Assert.assertEquals
import org.junit.Test

class BambuSdpFixTest {
    private fun filter(text: String): String =
        BambuSdpFixInputStream(text.toByteArray().inputStream()).readBytes().toString(Charsets.ISO_8859_1)

    @Test
    fun replacesStrayNewlineAfterTimestamp() {
        val sdp = "v=0\r\ni=Mon Dec 28 18:38:09 2026\n\r\nt=0 0\r\n"
        assertEquals("v=0\r\ni=Mon Dec 28 18:38:09 2026 \r\nt=0 0\r\n", filter(sdp))
    }

    @Test
    fun keepsNormalLinesAndLength() {
        val text = "RTSP/1.0 200 OK\r\nCSeq: 2\r\nContent-Length: 12\r\n\r\nabc\n12\nx\r\n"
        val result = filter(text)
        assertEquals(text.length, result.length)
        assertEquals("RTSP/1.0 200 OK\r\nCSeq: 2\r\nContent-Length: 12\r\n\r\nabc\n12\nx\r\n", result)
    }
}
