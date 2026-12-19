package com.bth0mp.fieldkit.mobile

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoDialogTest {
    @Test fun unreadableOrientationCountsAsNoRotation() {
        assertEquals(6, photoOrientation { 6 })
        assertEquals(1, photoOrientation { throw IOException("WebP or PNG metadata") })
    }
}
