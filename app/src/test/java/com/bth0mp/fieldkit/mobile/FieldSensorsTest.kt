package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class FieldSensorsTest {
    private val flat = SensorSample(1000, 3, 0.0, 0.0, 9.81)
    private val north = SensorSample(1000, 2, 0.0, 24.0, -40.0)
    private val air = SensorSample(1000, 3, 987.6)

    @Test fun missingHardwareDoesNotBlockOtherReadings() {
        val partial = fieldReadings(1100, 0, flat, null, null)
        assertNotNull(partial.level.value)
        assertEquals("Magnetometer unavailable", partial.compass.status)
        assertEquals("Barometer unavailable", partial.pressure.status)
        val pressureOnly = fieldReadings(1100, 0, null, north, air)
        assertNull(pressureOnly.compass.value)
        assertNull(pressureOnly.level.value)
        assertNotNull(pressureOnly.pressure.value)
    }

    @Test fun rejectBadSamplesAndDoNotKeepStaleNumbers() {
        for (bad in listOf(flat.copy(millis = 1101), flat.copy(accuracy = 0), flat.copy(x = Double.NaN),
            flat.copy(z = -9.81), flat.copy(y = 8.0))) {
            val panel = fieldReadings(1100, 0, bad, north, air)
            assertNull(panel.level.value)
            assertNull(panel.compass.value)
        }
        for (bad in listOf(north.copy(millis = 400), north.copy(y = 0.0), north.copy(y = 100.0),
            north.copy(x = Double.POSITIVE_INFINITY), north.copy(accuracy = -1))) {
            assertNull(fieldReadings(1100, 0, flat, bad, air).compass.value)
        }
        assertNull(fieldReadings(1100, 0, flat, north, air.copy(x = 0.0)).pressure.value)
        val stale = fieldReadings(3001, 0, flat, north, air)
        for (reading in listOf(stale.level, stale.compass, stale.pressure)) {
            assertNull(reading.value)
            assertEquals("No recent reading", reading.status)
        }
    }

    @Test fun closedSessionForgetsSamplesAndRejectsLateCallbacks() {
        val session = SensorSession(900, setOf(Channel.Motion, Channel.Magnetic))
        assertNull(session.read(1000, 0).level.value)
        session.accept(Channel.Motion, flat.copy(millis = 899))
        session.accept(Channel.Air, air)
        assertNull(session.read(1000, 0).level.value)
        assertNull(session.read(1000, 0).pressure.value)
        session.accept(Channel.Motion, flat)
        session.accept(Channel.Magnetic, north)
        assertNotNull(session.read(1000, 0).compass.value)
        session.close()
        session.accept(Channel.Motion, flat)
        assertNull(session.read(1000, 0).level.value)
        assertNull(session.read(1000, 0).compass.value)
    }

    @Test fun topOfScreenFollowsRotationAndTilt() {
        for (turn in 0..3) {
            val panel = fieldReadings(1010, turn, flat, north, air)
            assertEquals(listOf("0° N", "90° E", "180° S", "270° W")[turn], panel.compass.value)
            assertEquals("Medium", panel.compass.status)
            assertEquals("987.6 hPa", panel.pressure.value)
        }
        val tilt = flat.copy(x = 4.905, z = 8.496)
        val tilted = fieldReadings(1100, 0, tilt, north.copy(x = -20.0, z = -34.64), air)
        assertEquals("0° N", tilted.compass.value)
        assertEquals("Right edge +30.0° · Top edge 0.0°", tilted.level.value)
        assertEquals("Right edge 0.0° · Top edge +30.0°", fieldReadings(1100, 1, tilt, north, air).level.value)
    }
}
