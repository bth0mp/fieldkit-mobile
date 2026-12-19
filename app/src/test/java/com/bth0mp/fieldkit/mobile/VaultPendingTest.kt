package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class VaultPendingTest {
    @Test fun savedPickerActionComesBackOnlyForAKnownName() {
        assertEquals(VaultAction.FileCopy, savedVaultAction(VaultAction.FileCopy.name))
        assertEquals(VaultAction.Restore, savedVaultAction("Restore"))
        assertNull(savedVaultAction(null))
        assertNull(savedVaultAction(""))
        assertNull(savedVaultAction("Deleted"))
    }
}
