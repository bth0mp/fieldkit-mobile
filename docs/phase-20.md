# Vault and recovery — private preview

Disposable material only. Independent security review, physical key-loss handling and an offline restore on a clean second device have not passed acceptance yet.

Home → Settings → Privacy → Vault and recovery. Android 11+ with a device PIN, password or pattern is required. Confirm the system credential for each session. Lock now, leaving the activity, losing focus or a two-minute absolute deadline closes it. Unsaved selections and passphrases are discarded. The non-exported, screenshot-protected activity has no incoming links or sharing routes.

Unlock to browse or copy a saved note. For files, select a local document before unlocking. Review and confirm. Only the copy is protected: originals, ordinary search results, drafts, prior shares and provider history are unchanged. Files are stored as bytes with a text/hex viewer, not opened in other apps. No plaintext export. Limit: 48 records, nonempty files up to 1 MiB, 2 MiB total payload. No deletion or replacement in this preview.

Titles and content share one AES-256-GCM snapshot under noBackupFilesDir, separate from notes, search, chat and recent lists. Android Keystore requires device credentials; the key is not exported. A missing key with existing data fails closed. Removing the lock, key loss, app removal or storage loss can make local copies unrecoverable. Unlock cannot repair corruption or recover a lost key.

Create a portable backup in a new trusted local document. Unlock, check the desired copies and confirm a unique passphrase. Keep the passphrase separately; no reset. Portable v1 uses PBKDF2-HMAC-SHA256 (600,000 iterations, random 16-byte salt) and AES-256-GCM. Both formats authenticate their version and use fresh provider IVs. Export checks readback. Canceled or failed exports may leave an empty, partial or unverified document; discard it. The picker requests local-only storage; trust the provider and keyboard.

On a clean installation choose the backup offline, unlock with that device's credential, enter the backup passphrase and review the authenticated contents. Confirm to add all listed copies; conflicts keep both with numbered names shown before confirmation. Imports sync an encrypted candidate, decrypt and compare it, then publish by atomic rename. An abandoned stage is discarded on next open. After interruption around publication, reopen to check whether the full batch landed before retrying.

Host tests use synthetic keys, data and injected failures. Still required on disposable devices: exercise credential cancellation, timeout, Recents, search, links, share, actual low space and invalidation; restore on a second device offline and compare bytes. Verify wrong passphrase, truncation and interrupted restore preserve existing records. No protection claimed against a compromised device, malicious keyboard, memory inspection or rollback.
