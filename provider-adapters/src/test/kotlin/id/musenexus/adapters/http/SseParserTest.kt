package id.musenexus.adapters.http

import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SseParserTest {

    @Test
    fun parsesLfCrlfStandaloneCrCommentsEventIdAndMultilineData() = runTest {
        val raw = "\uFEFF" +
            ": keep-alive comment\r\n" +
            "event: delta\r\n" +
            "id: 42\r\n" +
            "data: line 1\r\n" +
            "data: line 2\r\n" +
            "\r\n" +
            "data: single-lf\n" +
            "\n" +
            "event: end\rdata: after-cr\r\r"

        val events = mutableListOf<SseEvent>()
        val summary = SseParser.parse(Buffer().writeUtf8(raw)) { event ->
            events.add(event)
            true
        }

        assertEquals(3, summary.eventCount)
        assertFalse(summary.hadTrailingIncompleteData)
        assertEquals(SseEvent(event = "delta", id = "42", data = "line 1\nline 2"), events[0])
        assertEquals(SseEvent(event = null, id = "42", data = "single-lf"), events[1])
        assertEquals(SseEvent(event = "end", id = "42", data = "after-cr"), events[2])
    }

    @Test
    fun handlesOneByteFragmentationAcrossCrlfAndUtf8MultibyteCharacters() = runTest {
        val payload = "data: Halo dunia 🌍\r\n\r\ndata: kedua\r\n\r\n".toByteArray(Charsets.UTF_8)
        val fragmentedSource = OneByteAtATimeSource(payload).buffer()

        val events = mutableListOf<SseEvent>()
        val summary = SseParser.parse(fragmentedSource) { event ->
            events.add(event)
            true
        }

        assertEquals(2, summary.eventCount)
        assertFalse(summary.hadTrailingIncompleteData)
        assertEquals("Halo dunia 🌍", events[0].data)
        assertEquals("kedua", events[1].data)
    }

    @Test
    fun stopsEarlyWhenCallbackReturnsFalse() = runTest {
        val raw = "data: first\n\ndata: [DONE]\n\ndata: ignored\n\n"
        val events = mutableListOf<String>()
        val summary = SseParser.parse(Buffer().writeUtf8(raw)) { event ->
            events.add(event.data)
            event.data != "[DONE]"
        }

        assertEquals(listOf("first", "[DONE]"), events)
        assertEquals(2, summary.eventCount)
        assertFalse(summary.hadTrailingIncompleteData)
    }

    @Test
    fun reportsTrailingIncompleteDataWhenEofArrivesWithoutBlankLine() = runTest {
        val raw = "data: complete\n\ndata: truncated-chunk"
        val events = mutableListOf<String>()
        val summary = SseParser.parse(Buffer().writeUtf8(raw)) { event ->
            events.add(event.data)
            true
        }

        assertEquals(listOf("complete"), events)
        assertTrue(summary.hadTrailingIncompleteData)
    }

    @Test(expected = PayloadLimitExceededException::class)
    fun throwsWhenEventExceedsConfiguredByteLimit() = runTest {
        val raw = "data: " + "a".repeat(200) + "\n\n"
        SseParser.parse(Buffer().writeUtf8(raw), maxEventBytes = 64) { true }
    }

    private class OneByteAtATimeSource(private val bytes: ByteArray) : Source {
        private var offset = 0

        override fun read(sink: Buffer, byteCount: Long): Long {
            if (offset >= bytes.size) return -1L
            sink.writeByte(bytes[offset].toInt())
            offset++
            return 1L
        }

        override fun timeout(): Timeout = Timeout.NONE
        override fun close() = Unit
    }
}
