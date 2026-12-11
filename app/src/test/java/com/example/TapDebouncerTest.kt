package com.example

import com.example.ui.theme.TapDebounceTier
import com.example.ui.theme.TapDebouncer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapDebouncerTest {

    @Test
    fun standardTier_blocksWithin500ms_andAllowsAt500ms() {
        var now = 0L
        val debouncer = TapDebouncer(clockMs = { now })

        assertTrue("First tap at uptime 0 should succeed", debouncer.tryAcquire(TapDebounceTier.Standard))

        now = 100L
        assertFalse("Repeat tap at 100ms should be blocked", debouncer.tryAcquire(TapDebounceTier.Standard))

        now = 499L
        assertFalse("Repeat tap at 499ms should still be blocked", debouncer.tryAcquire(TapDebounceTier.Standard))

        now = 500L
        assertTrue("Tap at 500ms should succeed", debouncer.tryAcquire(TapDebounceTier.Standard))
    }

    @Test
    fun doneActionTier_blocksAllOtherButtonsForFull1000ms() {
        var now = 1_000L
        val debouncer = TapDebouncer(clockMs = { now })

        assertTrue(debouncer.tryAcquire(TapDebounceTier.DoneAction))

        now = 1_250L
        assertFalse(
            "Accidental palm graze on a 250ms stepper during 1s Done lockout should be blocked",
            debouncer.tryAcquire(TapDebounceTier.Stepper)
        )

        now = 1_600L
        assertFalse(
            "Accidental tap on a 500ms button during 1s Done lockout should be blocked",
            debouncer.tryAcquire(TapDebounceTier.Standard)
        )

        now = 1_999L
        assertFalse(
            "Repeat Done tap at 999ms should be blocked",
            debouncer.tryAcquire(TapDebounceTier.DoneAction)
        )

        now = 2_000L
        assertTrue(
            "Tap at exactly 1000ms after Done should succeed",
            debouncer.tryAcquire(TapDebounceTier.Standard)
        )
    }

    @Test
    fun stepperTier_allowsRapidParentTapsEvery250ms_whileBlockingBounce() {
        var now = 5_000L
        val debouncer = TapDebouncer(clockMs = { now })
        var minutesAdded = 0

        debouncer.runIfAllowed(TapDebounceTier.Stepper) { minutesAdded++ }
        assertEquals(1, minutesAdded)

        // Accidental bounce 80ms later is ignored
        now += 80L
        debouncer.runIfAllowed(TapDebounceTier.Stepper) { minutesAdded++ }
        assertEquals(1, minutesAdded)

        // Intentional parent tap at 250ms succeeds
        now = 5_250L
        debouncer.runIfAllowed(TapDebounceTier.Stepper) { minutesAdded++ }
        assertEquals(2, minutesAdded)

        // Another intentional tap 250ms later succeeds
        now = 5_500L
        debouncer.runIfAllowed(TapDebounceTier.Stepper) { minutesAdded++ }
        assertEquals(3, minutesAdded)
    }

    @Test
    fun blockedTapsDoNotExtendCooldownWindow() {
        var now = 10_000L
        val debouncer = TapDebouncer(clockMs = { now })

        assertTrue(debouncer.tryAcquire(TapDebounceTier.Standard))

        // Toddler keeps tapping rapidly every 100ms
        for (offset in listOf(100L, 200L, 300L, 400L, 490L)) {
            now = 10_000L + offset
            assertFalse(debouncer.tryAcquire(TapDebounceTier.Standard))
        }

        // Original 500ms window still expires cleanly at 10_500ms
        now = 10_500L
        assertTrue(debouncer.tryAcquire(TapDebounceTier.Standard))
    }

    @Test
    fun reset_clearsActiveLockoutImmediately() {
        var now = 20_000L
        val debouncer = TapDebouncer(clockMs = { now })

        assertTrue(debouncer.tryAcquire(TapDebounceTier.DoneAction))
        now += 50L
        assertFalse(debouncer.tryAcquire(TapDebounceTier.Standard))

        debouncer.reset()
        assertTrue(debouncer.tryAcquire(TapDebounceTier.Standard))
    }
}
