package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
private fun Include(label: String, included: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(included, enabled, Role.Checkbox, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(included, null, Modifier.padding(10.dp), enabled = enabled)
        Text(label, Modifier.padding(vertical = 10.dp))
    }
}

private fun <T> Set<T>.withItem(item: T, keep: Boolean) = if (keep) this + item else this - item

@Composable
internal fun ReplyPreview(vm: ChatModel, model: LocalModel) {
    val work = vm.work
    val project = if (vm.temporary) "" else vm.thread.project
    val root = LocalContext.current.noBackupFilesDir
    val scope = rememberCoroutineScope()
    val selected = vm.reviewChoice ?: return
    var facts by remember(project) { mutableStateOf(emptyList<ProjectFact>()) }
    var failed by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(project) {
        try {
            if (project.isNotEmpty()) facts = withContext(Dispatchers.IO) { ProjectMemory(root, project).load(System.currentTimeMillis()) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    LaunchedEffect(facts) {
        while (true) {
            now = System.currentTimeMillis()
            val next = facts.map { it.expires }.filter { it > now }.minOrNull() ?: break
            delay((next - now).coerceAtMost(60000))
        }
    }
    val active = facts.matching("", now)
    val review = model.reviewTurn(vm.options, vm.activePreset, vm.rules, vm.thread, vm.saver, work.draft,
        work.source, vm.temporary, selected, active, now)
    val plan = review.reply
    val recall = plan.settings.memory
    fun confirm() {
        if (checking) return
        checking = true
        scope.launch {
            try {
                val fresh = withContext(Dispatchers.IO) {
                    if (project.isNotEmpty()) review.source?.let { check(ProjectSources(root, project).load().allows(it)) }
                    if (selected.facts.isEmpty()) emptyList() else ProjectMemory(root, project).load(System.currentTimeMillis())
                }
                ensureActive()
                if (vm.reviewChoice !== selected || vm.work != work || vm.active != model) return@launch
                val time = System.currentTimeMillis()
                if (selected.facts.isNotEmpty() && (fresh != facts || selected.facts.any { !it.active(time) })) {
                    facts = fresh
                    vm.reviewChoice = selected.copy(facts = emptySet())
                    vm.error = "Project memory changed. Choose facts again."
                } else vm.confirmReply(model, work, selected, fresh.matching("", time), review)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { vm.error = "Couldn’t verify project files or memory. Review your selection or remove those items." }
            finally { checking = false }
        }
    }
    AlertDialog(onDismissRequest = vm::cancelReview, title = { Text("Next reply") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(model.name + " · " + if (vm.temporary) "Temporary · no recall" else project.ifEmpty { "No project" }, color = Violet)
            Text("${plan.settings.style} · ${plan.outputLabel} · Battery ${plan.settings.battery} (${if (review.limited) "limited" else "unlimited by battery"})")
            if (model.isGgufChat()) Text("Repetition control: ${plan.settings.repetition}")
            Text(plan.budget(model.isGgufChat()).label, color = Quiet)
            Text("${plan.inputBytes} input bytes · ${review.remaining} of ${recall.bytes} recall bytes left")
            Text("The engine checks its own limit. Choices apply only to this turn.", color = Quiet)
            if (review.instruction.isNotEmpty()) Include("Instruction\n${review.instruction}", selected.instruction, !checking) {
                vm.reviewChoice = selected.copy(instruction = it)
            }
            if (model.isGgufChat() && !plan.settings.omitSystem && plan.settings.instructions.isBlank())
                Text("Model default: You are a helpful assistant.", color = Quiet)
            if (project.isNotEmpty()) {
                Text("Project facts · off unless selected", color = Violet)
                when {
                    loading -> LinearProgressIndicator()
                    failed -> Text("Couldn’t read memory. No facts included.")
                    recall == Recall.Off -> Text("Memory off in reply settings.")
                    active.isEmpty() -> Text("No active facts.")
                }
                if (recall != Recall.Off) active.forEach { fact ->
                    FactWarnings(fact, active)
                    Include(fact.text, fact in selected.facts, !checking) {
                        vm.reviewChoice = selected.copy(facts = selected.facts.withItem(fact, it))
                    }
                }
                if (selected.facts.any { it !in active }) TextButton({ vm.reviewChoice = selected.copy(facts = emptySet()) }) { Text("Clear expired selection") }
            }
            if (!review.temporary) work.source?.reviewParts()?.forEachIndexed { i, part ->
                Include("${part.title}\n${part.body.take(950)}", i !in selected.skipPassages, !checking) {
                    vm.reviewChoice = selected.copy(skipPassages = selected.skipPassages.withItem(i, !it))
                }
            }
            if (review.candidates.isNotEmpty()) Text("Earlier exchanges · ${plan.recalled.size} included", color = Violet)
            var remaining = plan.recalled.size
            review.candidates.indices.reversed().forEach { i ->
                val turn = review.candidates[i]
                val index = vm.thread.turns.size - review.candidates.size + i
                val skipped = index in selected.skipTurns
                val fits = !skipped && remaining > 0
                if (fits) remaining--
                Include((if (!fits && !skipped) "Outside budget\n" else "") + "${turn.question}\n${turn.answer}",
                    fits, !checking && (fits || skipped)) {
                    vm.reviewChoice = selected.copy(skipTurns = selected.skipTurns.withItem(index, !it))
                }
            }
            // The exact text handed to the model, markers included. Useful for checking, not needed to send.
            var exact by remember { mutableStateOf(false) }
            TextButton({ exact = !exact }) { Text(if (exact) "Hide exact input" else "Show exact input") }
            if (exact) {
                Text(if (model.isGgufChat()) "Effective input · ChatML" else "Message to model", color = Violet)
                Text(if (model.isGgufChat()) plan.settings.chatInput(plan.recalled, plan.prompt).decodeToString() else plan.prompt)
            }
            if (review.source?.partialSearch == true) Text("Partial search · question or results limited", color = Violet)
            if (review.evidenceStop != null) Text("${review.evidenceStop} Review or remove the attachment before sending.", color = Violet)
            else if (!review.valid) Text("Selection expired or exceeds the recall budget. Remove facts or shorten your message.", color = Violet)
        }
    }, confirmButton = {
        Button(::confirm, enabled = !loading && !checking && review.valid && vm.engineIdle && !vm.organizing) { Text("Send") }
    }, dismissButton = { TextButton(vm::cancelReview) { Text("Back to draft") } })
}
