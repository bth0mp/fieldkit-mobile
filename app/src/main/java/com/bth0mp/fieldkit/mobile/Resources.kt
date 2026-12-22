package com.bth0mp.fieldkit.mobile

import android.content.Intent
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

enum class ResourcePage { Kiwix, Guides }

internal fun android.content.Context.openResource(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(this, "No browser available.", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(this, "This phone blocked the link.", Toast.LENGTH_SHORT).show()
    }
}

private data class Resource(val name: String, val use: String, val url: String)
private val kiwix = listOf(
    Resource("Kiwix library", "Browse and download ZIM files", "https://browse.library.kiwix.org/"),
    Resource("Kiwix for Android on GitHub", "Source, releases and issues", "https://github.com/kiwix/kiwix-android")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResourceSheet(page: ResourcePage, close: () -> Unit) {
    if (page == ResourcePage.Guides) {
        GuideDirectorySheet(close)
        return
    }
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel, contentColor = MaterialTheme.colorScheme.onSurface) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 24.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text("Get ZIM files", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Text("A ZIM is a website saved in one file. You don’t need the Kiwix app to link it here.",
                    Modifier.padding(vertical = 12.dp), color = Quiet)
            }
            itemsIndexed(listOf(
                "On Wi-Fi, open the Kiwix library below. Pick a language and topic. Look for a smaller “nopic” edition to save space.",
                "Save .zim files together in a local folder such as Downloads/Kiwix. Avoid cloud storage and the Downloads root.",
                "Tap Link ZIM folder, select that folder and choose Use this folder. Refresh after changes. Subfolders aren’t scanned. Use + for a private copy.",
                "Open an article before going offline. Search checks titles in every entry, a page at a time with Next. For split or unsupported archives, try Kiwix."
            )) { index, step ->
                Row(Modifier.padding(vertical = 8.dp)) {
                    Text("${index + 1}.", Modifier.width(28.dp), color = Violet)
                    Text(step, fontSize = 15.sp)
                }
            }
            item { Text("Links open outside Fieldkit and need internet.", Modifier.padding(vertical = 12.dp), color = Quiet, fontSize = 13.sp) }
            items(kiwix) { resource ->
                HorizontalDivider(color = Rule)
                Row(Modifier.fillMaxWidth().clickable {
                    context.openResource(resource.url)
                }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(resource.name, fontWeight = FontWeight.SemiBold, color = Violet)
                        Text(resource.use, color = Quiet, fontSize = 14.sp)
                    }
                    Text("↗", color = Violet, fontSize = 20.sp)
                }
            }
        }
    }
}
