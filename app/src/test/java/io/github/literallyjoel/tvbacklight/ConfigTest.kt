package io.github.literallyjoel.tvbacklight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConfigTest {

    @Test fun removedActionNamesParseToNone() {
        for (old in listOf("NEXT_FAVOURITE", "PREVIOUS_FAVOURITE", "TOGGLE_AMBIENT", "nonsense", "", "toggle_power")) {
            assertEquals(old, Action.NONE, Action.parse(old))
        }
        assertEquals(Action.NONE, Action.parse(null))
    }

    @Test fun everyRemainingActionParsesFromItsName() {
        assertEquals(
            listOf("NONE", "TOGGLE_POWER", "OPEN_PANEL", "BRIGHTNESS_UP", "BRIGHTNESS_DOWN", "CYCLE_BRIGHTNESS"),
            Action.entries.map { it.name },
        )
        for (a in Action.entries) assertEquals(a, Action.parse(a.name))
    }

    @Test fun anOldBindingKeepsItsKeptActionsAndLosesTheRemovedOnes() {
        val saved = """{"183":{"press":"TOGGLE_POWER","hold":"NONE"},"186":{"press":"NEXT_FAVOURITE","hold":"PREVIOUS_FAVOURITE"}}"""
        val bindings = BindingsCodec.decode(saved)!!
        assertEquals(Binding(Action.TOGGLE_POWER, Action.NONE), bindings[183])
        assertEquals(Binding(Action.NONE, Action.NONE), bindings[186])
        assertEquals(false, bindings.getValue(186).isActive)
    }

    @Test fun bindingsRoundTrip() {
        val b = mapOf(183 to Binding(Action.TOGGLE_POWER, Action.NONE), 186 to Binding(Action.BRIGHTNESS_UP, Action.BRIGHTNESS_DOWN))
        assertEquals(b, BindingsCodec.decode(BindingsCodec.encode(b)))
    }

    @Test fun badEntriesAreSkippedAndGarbageIsRejected() {
        val decoded = BindingsCodec.decode("""{"183":{"press":"TOGGLE_POWER"},"abc":{"press":"NONE"},"0184":{"press":"NONE"},"185":3,"19":{"press":"NONE"}}""")!!
        assertEquals(setOf(183), decoded.keys) // 19 is DPAD_UP (reserved)
        assertNull(BindingsCodec.decode("not json"))
        assertNull(BindingsCodec.decode("[1]"))
        assertEquals(emptyMap<Int, Binding>(), BindingsCodec.decode("{}"))
    }

    @Test fun atMostSixteenButtonsAreRead() {
        val many = (100..130).associateWith { Binding(Action.TOGGLE_POWER, Action.NONE) }
        assertEquals(BindingsCodec.MAX, BindingsCodec.decode(BindingsCodec.encode(many))!!.size)
    }
}
