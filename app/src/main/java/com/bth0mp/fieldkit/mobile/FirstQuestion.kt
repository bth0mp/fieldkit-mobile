package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun FirstQuestion(home: HomeComposer, chat: ChatModel, initial: LocalModel?, close: () -> Unit) {
    var choice by remember { mutableStateOf(initial) }
    val model = choice
    // An offer to join an existing transfer never authorizes another network request.
    val joining = initial != null
    val installed = model in chat.installed
    AlertDialog(onDismissRequest = close,
        title = { Text(model?.name ?: "Choose a chat model") },
        text = {
            key(model) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your question stays here until you send it. Keep Fieldkit open. Closing the app can lose this draft.")
                    if (model == null) {
                        val pick = remember { chat.capacity.recommended(chat.savedHashes) }
                        firstChoices(pick).forEach { option ->
                            OutlinedButton({ choice = option }, Modifier.fillMaxWidth()) {
                                Text((if (option == pick) "Recommended for this phone\n" else "") + "${option.name} · ${option.label}\n${chat.fit(option).status} · ${option.advice()}")
                            }
                        }
                    } else {
                        Text("${model.repo}\n${model.file}\n${model.label} · ${chat.fit(model).status}")
                        Text(model.advice())
                        when {
                            installed -> Text("On this phone")
                            joining && chat.downloading == model ->
                                Text("Already downloading · ${transferStatus(chat.percent, chat.pausing)}")
                            joining -> Text("Download stopped. You can retry separately.")
                            else -> {
                                Text("Download from Hugging Face and make this the active model. Only use publishers you trust. A checksum checks the transfer, not safety or compatibility.")
                                if (chat.capacity.savedBytes(model) > 0) {
                                    Text("${chat.capacity.downloadLabel(model)}. A retry may download the whole file again.")
                                }
                            }
                        }
                        if (initial == null) TextButton({ choice = null }) { Text("Choose another") }
                        if (!joining && !installed) TextButton(chat::refresh) { Text("Recheck memory and space") }
                    }
                }
            }
        },
        confirmButton = {
            if (model != null) TextButton(onClick = {
                if (home.waitFor(model)) {
                    if (!joining && !installed && chat.transferIdle) chat.download(model)
                    close()
                }
            }, enabled = home.ready && (joining || installed ||
                (chat.transferIdle && chat.capacity.plan(listOf(model), chat.savedHashes).ready))) {
                Text(when {
                    joining -> "Wait for this file"
                    installed -> "Keep for this model"
                    else -> "Download and wait"
                })
            }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
internal fun WaitingQuestion(home: HomeComposer, chat: ChatModel, model: LocalModel, sent: () -> Unit) {
    var retry by remember(model) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Text("Question for ${model.name}", color = Violet)
        when {
            chat.importing -> Text("Import in progress")
            chat.downloading == model -> {
                Text("Downloading · ${transferStatus(chat.percent, chat.pausing)} · Keep Fieldkit open")
                TextButton({ if (chat.downloading == model && !chat.importing) chat.cancelDownload() }, enabled = !chat.pausing) {
                    Text("Pause download queue")
                }
            }
            !chat.engineIdle || chat.organizing -> Text("Waiting for other work to finish")
            model !in chat.installed -> {
                Text("Not installed · ${chat.capacity.downloadLabel(model)}")
                TextButton({ chat.refresh(); retry = true }) { Text("Retry download") }
            }
            chat.active != model -> {
                Text("A different model is active. Nothing sent.")
                TextButton({ chat.select(model) }) { Text("Select ${model.name}") }
            }
            chat.draft.isNotEmpty() || chat.source != null -> Text("Finish or clear the draft in Chats first.")
            else -> Button({ if (chat.sendWaiting(home, model)) sent() }, enabled = home.ready) {
                Text("Send to ${model.name}")
            }
        }
        TextButton(home::cancelWait) { Text("Cancel wait · keep draft and downloads") }
    }
    if (retry) {
        AlertDialog(onDismissRequest = { retry = false }, title = { Text("Retry ${model.name}?") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Hugging Face · ${model.repo}\n${model.file}\n${chat.capacity.downloadLabel(model)} · ${chat.fit(model).status}")
                Text("This makes the model active and may download all ${model.label} again. Your question stays here.")
            } },
            confirmButton = { TextButton({
                retry = false
                if (chat.transferIdle && home.canRetry(model, chat.capacity, chat.savedHashes)) chat.download(model)
            }, enabled = chat.transferIdle && home.canRetry(model, chat.capacity, chat.savedHashes)) {
                Text("Retry")
            } }, dismissButton = { TextButton({ retry = false }) { Text("Cancel") } })
    }
}
