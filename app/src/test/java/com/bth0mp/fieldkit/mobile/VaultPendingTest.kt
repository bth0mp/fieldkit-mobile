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

    // A chosen file is never saved, so only the unlock step, which needs no file, comes back on its own.
    @Test fun onlyTheUnlockStepIsRebuiltAfterARecreation() {
        assertEquals(VaultAction.Browse, restoredUnlockAction(VaultAction.Browse.name))
        assertNull(restoredUnlockAction(VaultAction.FileCopy.name))
        assertNull(restoredUnlockAction(VaultAction.Export.name))
        assertNull(restoredUnlockAction(VaultAction.Restore.name))
        assertNull(restoredUnlockAction(null))
        assertNull(restoredUnlockAction("Deleted"))
    }
}
