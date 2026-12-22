package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts

// Imports ask for files on this device, so cloud providers are not offered.
internal class LocalOpen : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

// Export destinations are limited to this device, so cloud providers are not offered.
internal class LocalDocument(mimeType: String) : ActivityResultContracts.CreateDocument(mimeType) {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}
