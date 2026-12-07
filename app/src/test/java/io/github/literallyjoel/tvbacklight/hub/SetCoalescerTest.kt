package io.github.literallyjoel.tvbacklight.hub

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetCoalescerTest {

    @Test fun nothingPendingMeansNothingToWaitFor() {
        val c = SetCoalescer(120)
        assertNull(c.waitMs(0))
        assertNull(c.take(0))
    }

    @Test fun theFirstRequestAfterASilenceGoesAtOnce() {
        val c = SetCoalescer(120)
        c.offer(SetRequest(brightness = 50))
        assertEquals(0L, c.waitMs(1_000))
        assertEquals(SetRequest(brightness = 50), c.take(1_000))
    }

    @Test fun aHeldKeyIsMergedAndTheFinalValueIsAlwaysSent() {
        val c = SetCoalescer(120)
        c.offer(SetRequest(brightness = 50))
        c.take(0)
        // key repeats arrive every 30 ms while the 120 ms window is open
        for ((t, v) in listOf(30L to 55, 60L to 60, 90L to 65)) {
            c.offer(SetRequest(brightness = v))
            assertEquals("not yet at $t", null, c.take(t))
        }
        assertEquals(30L, c.waitMs(90))
        assertEquals(SetRequest(brightness = 65), c.take(120))
        assertNull(c.take(130)) // nothing left over
    }

    @Test fun atMostOneRequestPerInterval() {
        val c = SetCoalescer(120)
        var sent = 0
        for (t in 0L..1_000L step 10) {
            c.offer(SetRequest(brightness = (t / 10).toInt() % 100 + 1))
            if (c.take(t) != null) sent++
        }
        assertEquals(9, sent) // t = 0, 120, 240, ... 960
    }

    @Test fun waitShrinksAsTimePasses() {
        val c = SetCoalescer(120)
        c.offer(SetRequest(on = true)); c.take(0)
        c.offer(SetRequest(on = false))
        assertEquals(120L, c.waitMs(0))
        assertEquals(70L, c.waitMs(50))
        assertEquals(0L, c.waitMs(500))
    }

    @Test fun emptyRequestsAreIgnored() {
        val c = SetCoalescer()
        c.offer(SetRequest())
        assertNull(c.waitMs(0))
    }

    @Test fun clearDropsWhatIsPending() {
        val c = SetCoalescer()
        c.offer(SetRequest(on = true)); c.clear()
        assertNull(c.take(0))
    }

    // --- merging ---

    @Test fun laterFieldsWinAndOthersAreKept() {
        val merged = SetRequest(on = true, brightness = 20).then(SetRequest(brightness = 80))
        assertEquals(SetRequest(on = true, brightness = 80), merged)
        assertEquals(false, SetRequest(on = true).then(SetRequest(on = false)).on)
    }

    @Test fun aLaterColourReplacesAnEarlierWhiteAndViceVersa() {
        assertEquals(SetRequest(rgb = 0xFF0000), SetRequest(kelvin = 2700).then(SetRequest(rgb = 0xFF0000)))
        assertEquals(SetRequest(kelvin = 4000), SetRequest(rgb = 0xFF0000).then(SetRequest(kelvin = 4000)))
        assertEquals(SetRequest(brightness = 5, kelvin = 4000), SetRequest(kelvin = 4000).then(SetRequest(brightness = 5)))
    }

    // --- request body and optimistic state ---

    /** The body's fields, so the comparison doesn't depend on key order. */
    private fun fields(request: SetRequest): Map<String, Any> =
        JSONObject(request.toJson()).let { o -> o.keys().asSequence().associateWith { o.get(it) } }

    @Test fun jsonHasOnlyTheFieldsGivenAndTheHubsRanges() {
        assertEquals(mapOf("on" to false), fields(SetRequest(on = false)))
        assertEquals(mapOf("on" to true, "brightness" to 100), fields(SetRequest(on = true, brightness = 250)))
        assertEquals(mapOf("brightness" to 1), fields(SetRequest(brightness = -3)))
        assertEquals(mapOf("rgb" to 0xFF0000), fields(SetRequest(rgb = 0xFF0000)))
        assertEquals(mapOf("kelvin" to 9000), fields(SetRequest(kelvin = 12000)))
        assertEquals(mapOf("kelvin" to 2700), fields(SetRequest(rgb = 1, kelvin = 2700))) // kelvin wins, as at the hub
    }

    @Test fun applyingARequestShowsItAtOnce() {
        val base = HubState(on = false, brightness = 40, rgb = 0x00FF00, kelvin = 0)
        assertEquals(base.copy(on = true, brightness = 70), SetRequest(on = true, brightness = 70).applyTo(base))
        assertEquals(base.copy(rgb = 0x0000FF, kelvin = 0), SetRequest(rgb = 0x0000FF).applyTo(base))
        val white = SetRequest(kelvin = 2700).applyTo(base)
        assertEquals(2700, white.kelvin)
        assertEquals(true, white.rgb != 0x00FF00)
        assertEquals(base, SetRequest().applyTo(base))
    }
}
