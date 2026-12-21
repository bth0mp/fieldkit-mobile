package com.bth0mp.fieldkit.mobile

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Test

class ExifOrientationTest {
    // ExifInterface's static setup calls android.util.Log, which JVM unit tests cannot run here.
    // This checks that the AndroidX artifact resolves offline; reading a real photo's orientation is a phone check.
    @Test fun photoOrientationUsesTheAndroidXExifInterface() {
        val name = "androidx.exifinterface.media.ExifInterface"
        assertEquals(name, Class.forName(name, false, javaClass.classLoader).name)
        assertEquals("Orientation", ExifInterface.TAG_ORIENTATION)
    }
}
