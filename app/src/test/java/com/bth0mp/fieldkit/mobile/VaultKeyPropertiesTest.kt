package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class VaultKeyPropertiesTest {
    @Test fun newKeysNeedAnUnlockedDeviceFromAndroid9Only() {
        assertFalse(unlockedDeviceRequired(26))
        assertFalse(unlockedDeviceRequired(27))
        assertTrue(unlockedDeviceRequired(28))
        assertTrue(unlockedDeviceRequired(36))
    }
}
