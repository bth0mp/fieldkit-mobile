package com.bth0mp.fieldkit.mobile

import java.io.File

// The word the user types to confirm that the vault copies and their key are erased.
internal const val ERASE_WORD = "ERASE"

internal fun eraseConfirmed(typed: String) = typed.trim() == ERASE_WORD

// Only the vault's own files: its saved copies and its staged write. Notes and backups are never listed here.
internal fun vaultFiles(root: File): List<File> = listOf("records", "pending").map { File(root, it) }

// Files go first. If one cannot be removed, the key stays, so the same erase can be tried again.
internal fun eraseVault(root: File, deleteKey: () -> Unit) {
    vaultFiles(root).forEach { it.delete() }
    check(vaultFiles(root).none { it.exists() }) { "Vault files could not be removed." }
    deleteKey()
}
