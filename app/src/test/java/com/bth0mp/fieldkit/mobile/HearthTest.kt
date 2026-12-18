package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class HearthTest {
    @Test fun animationWrapsWithoutReversingOrHolding() {
        val fire = Hearth()
        fun sample(t: Long): FloatArray {
            fire.step(t)
            return fire.flames.flatMap { it.toList() }.toFloatArray()
        }
        val period = Hearth.PERIOD_MS
        val first = sample(0)
        assertArrayEquals(first, sample(period), 0f)
        assertArrayEquals(sample(37), sample(period + 37), 0f)
        val before = sample(period - 1)
        val after = sample(1)
        assertFalse(before.contentEquals(after))
        for (i in first.indices) assertEquals(first[i] - before[i], after[i] - first[i], 0.001f)
        assertNotEquals(sample(period / 4).toList(), sample(period * 3 / 4).toList())
    }

    @Test fun embersRiseAndFadeBeforeRecycling() {
        val fire = Hearth()
        var wraps = 0
        fire.step(0)
        val last = fire.sparks.map { it.y }.toMutableList()
        for (ms in 16L..Hearth.PERIOD_MS step 16L) {
            fire.step(ms)
            fire.sparks.forEachIndexed { i, spark ->
                assertTrue(spark.x in 1f..127f && spark.y in 1f..127f)
                if (spark.y > last[i]) { wraps++; assertTrue(spark.alpha < .06f) }
                last[i] = spark.y
            }
            assertTrue(fire.flames.all { path -> path.all { it in 0f..128f } })
        }
        assertTrue(wraps >= fire.sparks.size && wraps > 0)
    }
}
