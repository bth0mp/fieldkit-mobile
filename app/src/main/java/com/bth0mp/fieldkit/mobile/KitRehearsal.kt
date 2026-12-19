package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*

private fun Boolean?.report() = when (this) { true -> "yes"; false -> "failed"; null -> "not tested" }
private fun whenChecked(time: Long) = if (time <= 0) "" else " · ${DateFormat.getDateTimeInstance().format(Date(time))}"

@Composable
internal fun ColumnScope.KitRehearsal(kit: FieldKit, chat: ChatModel, files: List<ShelfSource>, work: KitWork,
                                      session: KitConversation, open: (Page) -> Unit,
                                      edit: () -> Unit, save: suspend (FieldKit) -> Unit) {
    val model = kit.model
    val root = chat.getApplication<android.app.Application>().noBackupFilesDir
    var verified by remember { mutableStateOf<Boolean?>(null) }
    var missing by remember { mutableStateOf<List<String>?>(null) }
    var stale by remember { mutableStateOf(emptySet<String>()) }
    var passage by session::passage
    var turns by session::turns
    val question = session.question
    fun change(text: String) { session.question = text }
    val idle = !work.busy
    val canLeave = question.isEmpty() && idle
    val intact = missing?.isEmpty() == true
    fun verify() = work.run("Checking local versions…") {
        missing = null; verified = null
        chat.refresh()
        stale = withContext(Dispatchers.IO) { kit.staleSearches(files) { ensureActive() } }
        missing = withContext(Dispatchers.IO) { kit.repairs(files) { ensureActive() } }
        if (!missing.isNullOrEmpty()) { passage = null; turns = emptyList() }
        verified = model != null && model in chat.installed && withContext(Dispatchers.IO) {
            checkModel(root, model) { ensureActive() } == ModelCheck.Verified
        }
    }
    LaunchedEffect(Unit) { session.bind(kit); verify() }
    fun reopen(key: String) = work.run("Opening original…") {
        val record = kit.results.getValue(key)
        val next = try {
            withContext(Dispatchers.IO) { kit.reopen(checkNotNull(kit.source(key, files))) { ensureActive() } }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        val result = record.copy(reopened = next != null, openedAt = System.currentTimeMillis())
        if (passage?.links != next?.links) turns = emptyList()
        passage = next
        if (next == null) {
            missing = missing.orEmpty() + kit.names.getValue(key)
            work.message = "Citation changed or unavailable. Restore ${kit.names[key]} in Library."
        }
        save(kit.copy(results = kit.results + (key to result)))
    }
    fun ask(current: Passage) = work.run("Running on this phone…") {
        val key = current.links.single().key
        val prior = turns.lastOrNull()
        val fresh = try {
            withContext(Dispatchers.IO) {
                if (kit.repairs(files) { ensureActive() }.isEmpty()) {
                    kit.reopen(checkNotNull(kit.source(key, files))) { ensureActive() }
                } else null
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        if (fresh != current) {
            passage = null; turns = emptyList(); missing = null
            work.message = "Guide unavailable. Recheck versions before retrying."
            return@run
        }
        session.cut = null
        val reply = try { chat.kitReply(kit, fresh, prior, question) }
        catch (e: CancellationException) { throw e }
        catch (e: KitEvidenceStop) {
            work.message = e.message ?: "Check the passage."
            return@run
        }
        catch (_: LinkageError) { null }
        catch (_: Exception) { null }
        when {
            reply == null -> work.message = "No reply. Check model and memory, or shorten your question and retry."
            reply.partial -> {
                // Keep the question so it can be narrowed. The cut text is shown below, marked.
                session.cut = reply
                work.message = "Incomplete reply: it reached the output limit. Shown below, not counted. Try a narrower question."
            }
            else -> { turns = (turns + reply).takeLast(2); change("") }
        }
        save(kit.replied(prior, reply, System.currentTimeMillis()))
    }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Offline rehearsal", style = MaterialTheme.typography.titleMedium)
        Text("Disconnect yourself before testing. This checks local work, not network settings or answer quality. Questions and replies aren’t added to chat history.")
        Text("${model?.name ?: "Unknown model"} · ${kit.modelSha.take(12)}")
        when (verified) {
            null -> Text("Model not verified")
            false -> Text("Missing or changed model. Restore the exact GGUF in Models or edit the kit.")
            true -> {
                Text("Model file verified · ${model?.let(chat::fit)?.status}")
                if (intact) Text("Model ran: ${kit.ran.report()} · Follow-up: ${kit.followed.report()}${whenChecked(kit.repliedAt)}")
            }
        }
        missing.orEmpty().forEach { Text("Repair $it · restore the original in Library or approve new versions in Edit.") }
        TextButton(::verify, enabled = idle) { Text("Recheck versions") }
        TextButton(edit, enabled = canLeave) { Text("Edit kit or replace references") }
        if (verified == false) TextButton({ open(Page.Models) }, enabled = canLeave) { Text("Repair in Models") }
        TextButton({ open(Page.Library) }, enabled = canLeave) { Text("Restore or index files in Library") }
        HorizontalDivider(color = Rule)
        Text("Known phrase: ${kit.phrase}${whenChecked(kit.searchedAt)}")
        Button({
            work.run("Searching each guide…") {
                val next = withContext(Dispatchers.IO) { kit.searchBodies(files) { ensureActive() } }
                save(next)
                passage = null; turns = emptyList(); stale = emptySet()
                missing = next.results.filterValues { !it.readable }.keys.map { kit.names.getValue(it) }
            }
        }, enabled = canLeave) { Text("Search selected bodies") }
        kit.names.forEach { (key, label) ->
            val result = kit.results[key]
            Text(label, style = MaterialTheme.typography.titleMedium)
            when {
                missing == null -> Text("Not verified")
                label in missing.orEmpty() -> Text("Unavailable · prior checks invalid")
                result == null -> Text("Read, search and citation: not tested")
                else -> {
                    val search = if (key in stale) "outdated · restore the index and search again" else when (result.search) {
                        KitSearch.Found -> "matched body"
                        KitSearch.FoundLimited -> "matched body · limited coverage"
                        KitSearch.NoMatch -> "no match · edit the phrase"
                        KitSearch.NeedsIndex -> "not tested · index article text in Library"
                        KitSearch.IndexError -> "failed · check or rebuild index in Library"
                        KitSearch.Limited -> "no match in limited results"
                        KitSearch.Unavailable -> "unavailable · retry"
                    }
                    Text("Readable: ${result.readable.report()} · Search: $search")
                    Text("Citation reopened: ${result.reopened.report()}${whenChecked(result.openedAt)}")
                    if (result.link != null) TextButton({ reopen(key) }, enabled = canLeave && intact) {
                        Text("Reopen citation · use this passage")
                    }
                }
            }
        }
        passage?.let { current ->
            HorizontalDivider(color = Rule)
            Text("Original · ${current.title} · character ${current.links.single().start + 1}", color = Violet)
            Text(current.body)
            turns.forEach { Text(it.question, color = Violet); Text(it.answer) }
            // Tied to the passage it was generated from, so a stale one can never be shown under another.
            session.cut?.takeIf { it.links == current.links && it.excerpt == current.body }?.let {
                Text(it.question, color = Violet)
                Text("Incomplete reply · stopped at the output limit · not counted", color = Quiet)
                Text(it.answer)
            }
            Text("Uses only this passage and the last exchange. Up to ${kitOptions(chat.lightMode).ggufLimit} output tokens. Only complete replies count. Verify against the original.")
        }
        if (passage != null || question.isNotEmpty()) {
            OutlinedTextField(question, { if (it.length <= 500) change(it) }, Modifier.fillMaxWidth(), enabled = idle,
                label = { Text(if (turns.isEmpty()) "Ask about this passage" else "Follow-up") })
            if (passage == null) Text("Keep your text or clear it to choose a citation again.")
            if (model != null && !chat.fit(model).allowed) Text("Close other apps and recheck memory or choose a smaller model.")
            Button({ passage?.let(::ask) }, enabled = idle && chat.engineIdle && intact && verified == true &&
                passage != null && model != null && chat.fit(model).allowed && question.isNotBlank()) {
                Text(if (turns.isEmpty()) "Get local reply" else "Send follow-up")
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
