package io.github.literallyjoel.tvbacklight.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HubProtocolTest {

    // --- SSE parser ---

    @Test fun parsesTwoStateEventsFromOneChunk() {
        val events = SseParser().feed("event: state\ndata: {\"state\":null}\n\nevent: state\ndata: {\"state\":1}\n\n")
        assertEquals(listOf(SseEvent("state", "{\"state\":null}"), SseEvent("state", "{\"state\":1}")), events)
    }

    @Test fun eventSplitAcrossReadsIsHeldUntilComplete() {
        val p = SseParser()
        assertEquals(emptyList<SseEvent>(), p.feed("event: sta"))
        assertEquals(emptyList<SseEvent>(), p.feed("te\ndata: {\"state\""))
        assertEquals(emptyList<SseEvent>(), p.feed(":null}\n"))
        assertEquals(listOf(SseEvent("state", "{\"state\":null}")), p.feed("\n"))
    }

    @Test fun pingCommentsAreIgnoredAndDoNotDispatch() {
        val p = SseParser()
        assertEquals(emptyList<SseEvent>(), p.feed(": ping\n\n: ping\n"))
        assertEquals(listOf(SseEvent("state", "x")), p.feed("event: state\n: mid\ndata: x\n\n"))
    }

    @Test fun multiLineDataJoinsWithNewline() {
        assertEquals(listOf(SseEvent("message", "a\nb")), SseParser().feed("data: a\ndata: b\n\n"))
    }

    @Test fun crlfLineEndingsAreHandledEvenWhenSplit() {
        val p = SseParser()
        assertEquals(emptyList<SseEvent>(), p.feed("event: state\r"))
        assertEquals(emptyList<SseEvent>(), p.feed("\ndata: 1\r\n"))
        assertEquals(listOf(SseEvent("state", "1")), p.feed("\r\n"))
    }

    @Test fun eventNameDoesNotLeakIntoTheNextEvent() {
        val events = SseParser().feed("event: a\ndata: 1\n\ndata: 2\n\n")
        assertEquals(listOf(SseEvent("a", "1"), SseEvent("message", "2")), events)
    }

    // --- state events ---

    @Test fun parsesAFullState() {
        val e = parseStateEvent("""{"state":{"on":true,"brightness":60,"rgb":16711680,"kelvin":0}}""")
        assertEquals(StateEvent(HubState(on = true, brightness = 60, rgb = 0xFF0000, kelvin = 0)), e)
    }

    @Test fun nullStateMeansTheHubHasNotHeardFromTheStripYet() {
        assertEquals(StateEvent(null), parseStateEvent("""{"state":null}"""))
    }

    @Test fun whiteStateKeepsItsKelvin() {
        val s = parseStateEvent("""{"state":{"on":false,"brightness":30,"rgb":16774880,"kelvin":2703}}""")!!.state!!
        assertEquals(2703, s.kelvin)
        assertEquals(true, s.isWhite)
        assertEquals(false, s.on)
    }

    @Test fun nonIntegerNumbersAreIgnored() {
        assertEquals(HubState(true, 100, 0xFFFFFF, 0), parseStateEvent("""{"state":{"on":true,"brightness":50.5,"rgb":1e20,"kelvin":"2700"}}""")!!.state)
    }

    @Test fun brightnessIsClampedAndMissingFieldsGetHarmlessDefaults() {
        assertEquals(1, parseStateEvent("""{"state":{"on":true,"brightness":0}}""")!!.state!!.brightness)
        assertEquals(100, parseStateEvent("""{"state":{"on":true,"brightness":250}}""")!!.state!!.brightness)
        val bare = parseStateEvent("""{"state":{"on":true}}""")!!.state!!
        assertEquals(HubState(true, 100, 0xFFFFFF, 0), bare)
    }

    @Test fun malformedStateEventsAreRejected() {
        assertNull(parseStateEvent("not json"))
        assertNull(parseStateEvent("[1]"))
        assertNull(parseStateEvent("""{"nope":1}"""))
        assertNull(parseStateEvent("""{"state":{"brightness":50}}""")) // no "on"
        assertNull(parseStateEvent("""{"state":5}"""))
        assertNull(parseStateEvent("""{"state":{"on":"true"}}"""))
    }

    // --- /status ---

    @Test fun parsesStatusNameHostAndState() {
        val s = parseStatus("""{"ok":true,"name":"TV Backlight","host":"zigpi","commissioned":true,"clients":2,"state":{"on":true,"brightness":10,"rgb":255,"kelvin":0}}""")
        assertEquals(HubStatus("TV Backlight", "zigpi", HubState(true, 10, 255, 0)), s)
    }

    @Test fun statusWithNoStateOrNameStillParses() {
        assertEquals(HubStatus(null, null, null), parseStatus("""{"ok":true,"name":" ","state":null}"""))
    }

    @Test fun statusThatIsNotOkIsRejected() {
        assertNull(parseStatus("""{"ok":false,"error":"x"}"""))
        assertNull(parseStatus("oops"))
    }

    // --- address ---

    @Test fun hubAddressParsing() {
        assertEquals("192.168.1.9" to 8738, parseHubAddress("192.168.1.9"))
        assertEquals("pi.local" to 9000, parseHubAddress(" http://pi.local:9000/ "))
        assertEquals("[fe80::1]" to 8738, parseHubAddress("[fe80::1]"))
        assertNull(parseHubAddress(""))
        assertNull(parseHubAddress("host:notaport"))
        assertNull(parseHubAddress("host:70000"))
        assertNull(parseHubAddress(":8738"))
    }
}
