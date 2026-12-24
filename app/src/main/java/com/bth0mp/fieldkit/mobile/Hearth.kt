package com.bth0mp.fieldkit.mobile

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Request the next vsync just before a 30 Hz deadline; don't accumulate rounding
// error or schedule a burst after a slow frame.
internal fun fireDelayMillis(elapsedNanos: Long): Long {
    val slot = (elapsedNanos + 5_000_000) * 30 / 1_000_000_000 + 1
    val deadline = slot * 1_000_000_000 / 30
    return ((deadline - elapsedNanos) / 1_000_000 - 5).coerceAtLeast(1)
}

// The fire rests this long after the last touch. A screen nobody is using should not keep a processor core busy.
internal const val FIRE_REST_NANOS = 20_000_000_000L
internal fun fireResting(sinceTouchNanos: Long) = sinceTouchNanos >= FIRE_REST_NANOS

/** Coordinates in a 128-unit square. Each layer starts with a move, then cubic segments. */
internal class Hearth {
    companion object { const val PERIOD_MS = 4000L }
    val flames = arrayOf(FloatArray(38), FloatArray(38), FloatArray(26), FloatArray(14))
    val sparks = Array(20) { Spark(it) }
    var light = 1f
        private set

    class Spark(index: Int) {
        private val side = if (index % 2 == 0) -1 else 1
        private val seed = index * 2.399963
        private val offset = (index * 0.618034 + .11) % 1.0
        private val trips = 2 + (index * 7 % 3)
        private val rise = 57 + (index * 13 % 22)
        val radius = .6f + (index * 17 % 9) * .09f
        var x = 0f
        var y = 0f
        var alpha = 0f
        var lean = 0f

        fun step(time: Double) {
            val age = (time * trips + offset) % 1.0
            val angle = seed + age * 7 + 2 * PI * time
            x = (64 + side * (18 + 11 * cos(seed) + 10 * age) + 4 * sin(angle)).toFloat()
            y = (83 - rise * (1.32 * age - .32 * age * age)).toFloat()
            val pulse = sin(PI * age)
            alpha = (pulse * pulse * (.86 + .14 * cos(angle * 3))).toFloat()
            lean = cos(angle).toFloat()
        }
    }

    fun step(millis: Long) {
        val time = (millis % PERIOD_MS).toDouble() / PERIOD_MS
        for (spark in sparks) spark.step(time)
        val t = time * 2 * PI
        // Integral frequencies keep position and velocity continuous at the loop seam.
        val bend = (sin(3*t) + .37*sin(7*t+.4)).toFloat()
        val sway = sin(2*t-.9).toFloat()
        val lift = (.68*sin(5*t+.7) + .32*cos(9*t)).toFloat()
        val left = (.72*cos(6*t+.27) + .28*sin(11*t)).toFloat()
        val right = (.65*sin(4*t+2) + .35*cos(7*t)).toFloat()
        val curl = sin(5*t-1).toFloat()
        val wave = sin(8*t-1.4).toFloat()
        light = .83f + .09f*lift + .05f*wave + .03f*left
        with(flames[0]) {
            start(64f,90f)
            curve(0,37f,91f,28f+3*curl,67f,36f+4*right,44f+9*left)
            curve(1,38f+4*right,53f+7*left,42f,56f,46f,58f+3*curl)
            curve(2,42f+3*curl,40f,70f+7*sway,36f+5*lift,59f+7*bend,16f+6*lift)
            curve(3,80f+6*bend,30f+4*lift,69f+6*curl,43f,78f,53f+3*left)
            curve(4,82f,49f+3*left,87f+4*sway,42f+5*right,84f+3*sway,32f+8*right)
            curve(5,104f+3*right,56f,94f,91f,64f,90f)
        }
        with(flames[1]) {
            start(64f,89f)
            curve(0,43f,89f,39f+3*wave,73f,45f+3*curl,58f+5*right)
            curve(1,46f+2*curl,62f+4*right,50f,65f,54f,65f)
            curve(2,50f+4*right,51f,67f+6*bend,48f+4*curl,62f+5*sway,34f+6*curl)
            curve(3,80f+4*sway,49f,64f+5*wave,58f,74f,67f+3*left)
            curve(4,77f,64f,81f+3*lift,59f,81f+3*lift,52f+7*left)
            curve(5,91f,76f,80f,89f,64f,89f)
        }
        with(flames[2]) {
            start(64f,89f)
            curve(0,46f,86f,56f+3*curl,74f,52f+2*wave,65f+3*lift)
            curve(1,57f,67f,59f,69f,61f,73f)
            curve(2,67f,65f,68f+4*right,57f,65f+4*curl,48f+5*wave)
            curve(3,81f+2*lift,68f,81f,88f,64f,89f)
        }
        with(flames[3]) {
            start(64f,88f)
            curve(0,53f,85f,68f+3*wave,75f,64f+3*left,64f+4*right)
            curve(1,78f+3*curl,79f,72f,87f,64f,88f)
        }
    }

    private fun FloatArray.start(x: Float, y: Float) { this[0] = x; this[1] = y }
    private fun FloatArray.curve(n: Int, x: Float, y: Float, u: Float, v: Float, endX: Float, endY: Float) {
        val i = 2 + 6*n
        this[i] = x; this[i+1] = y; this[i+2] = u; this[i+3] = v
        this[i+4] = endX; this[i+5] = endY
    }
}
