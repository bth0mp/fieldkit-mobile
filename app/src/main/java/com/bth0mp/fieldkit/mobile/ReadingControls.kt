package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private fun LazyListState.position() = ReadingPosition(firstVisibleItemIndex, firstVisibleItemScrollOffset)

// The last item is an end marker, not a possibly taller-than-screen answer. Observe
// layout rather than tokens so wrapping, keyboard resize and final actions count too.
@Composable
internal fun ColumnScope.ReadingControls(list: LazyListState, thread: String, jump: Int?, recent: Boolean, sending: Boolean) {
    var following by rememberSaveable(thread) { mutableStateOf(jump == null) }
    var positioned by rememberSaveable(thread, jump) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var sentBefore by remember { mutableStateOf(sending) }
    LaunchedEffect(sending) {
        if (resumesFollowing(sentBefore, sending)) {
            following = true
            list.scrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
        }
        sentBefore = sending
    }
    LaunchedEffect(list, jump, recent) {
        if (recent) return@LaunchedEffect
        if (!positioned && jump != null) {
            following = false
            list.scrollToItem(jump)
        }
        positioned = true
        var previous = list.position()
        snapshotFlow {
            if (list.layoutInfo.totalItemsCount == 0) null
            else Triple(list.position(), list.canScrollForward, list.isScrollInProgress)
        }.collect { state ->
            val (here, more, moving) = state ?: return@collect
            following = here.follow(following, previous, !more)
            previous = here
            if (following && more && !moving) {
                list.scrollToItem(list.layoutInfo.totalItemsCount - 1)
                previous = list.position()
            }
        }
    }
    if (!following) TextButton(onClick = {
        scope.launch {
            list.scrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
            following = true
        }
    }, modifier = Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally)) {
        Text("Jump to latest", maxLines = 1)
    }
}

@Composable
internal fun StopChoice(vm: ChatModel, request: PartialReplyChoice) {
    val large = vm.appearance.large
    AlertDialog(onDismissRequest = {}, containerColor = Panel,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Reply stopped", style = MaterialTheme.typography.titleLarge)
                Text(if (vm.temporary) "Keep only in this temporary chat, or discard to edit the question. Ending this chat clears both."
                    else "Keep this partial answer with its question, or discard the answer to edit the question again. If kept, later replies won’t use this exchange or earlier turns.")
                val body = chatBodyStyle(large)
                Text(request.draft, color = Violet, style = body)
                Text(request.partial?.answer.orEmpty(), style = body)
            }
        }, confirmButton = {
            TextButton({ vm.resolveStop(request, true) }, enabled = !vm.savingReply) {
                Text(if (vm.savingReply) "Saving…" else "Keep partial")
            }
        }, dismissButton = {
            TextButton({ vm.resolveStop(request, false) }, enabled = !vm.savingReply) { Text("Discard") }
        })
}
