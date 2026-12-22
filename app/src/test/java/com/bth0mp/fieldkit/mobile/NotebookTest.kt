package com.bth0mp.fieldkit.mobile

import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NotebookTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun pinsLeadWithoutChangingLibraryOrderOrLineNumbers() {
        val newer = Note(4, "valve")
        val other = Note(3, "hose", pinned = true)
        val older = Note(2, "repair\r\n\nValve", pinned = true)
        val notes = listOf(newer, other, older)
        assertEquals(listOf(other, older, newer), noteResults(notes, " ", false).map { it.first })
        assertEquals(listOf(older to 3, newer to 1), noteResults(notes, " valve ", false))
        assertEquals(listOf(older to 3), noteResults(notes, "VALVE", true))
        assertTrue(noteResults(listOf(newer), "", true).isEmpty())
        assertEquals(listOf(newer, other, older), notes)
    }

    @Test fun pinSurvivesEditAndRestoreWithoutTakingARevision() {
        val original = Note(7, "first", 1)
        val pinned = original.togglePin { it == original }!!
        assertEquals(original.copy(pinned = true), pinned)
        val edited = pinned.revise("second") { _, revision, _ -> revision == 1L }!!
        val restored = edited.revise(original.text) { _, revision, _ -> revision == 2L }!!
        assertEquals(pinned.copy(revision = 3), restored)
        assertEquals(original.copy(revision = 3), restored.togglePin { it == restored })
    }

    @Test fun cancelledStaleOrFailedPinCannotPublishANewState() {
        val saved = Note(6, "current", 2)
        assertNull(saved.togglePin { it.revision == 3L })
        assertNull(saved.togglePin { it.pinned })
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            saved.togglePin { throw java.util.concurrent.CancellationException() }
        }
        assertThrows(java.io.IOException::class.java) {
            saved.togglePin { throw java.io.IOException("full") }
        }
        assertEquals(Note(6, "current", 2), saved)
    }

    @Test fun refusesBlankOrOversizedNotesRatherThanTruncating() {
        assertFalse(canSave(" \n "))
        assertTrue(canSave("x".repeat(8000)))
        assertFalse(canSave("x".repeat(8001)))
    }

    @Test fun rejectsEmbeddedNullsAndBrokenUtf16BeforeReplacingSavedText() {
        assertFalse(canSave("first\u0000hidden"))
        assertFalse(canSave("broken\uD83D"))
        assertTrue(canSave("\uD83D\uDD25".repeat(4000)))
    }

    @Test fun editAndRestoreKeepIdentityAndAdvanceEvenWhenReturningToOriginal() {
        val original = Note(9, "  old\r\nbody ")
        val edited = original.revise("x".repeat(MAX_LENGTH)) { id, revision, text ->
            assertEquals(9L, id)
            assertEquals(0L, revision)
            assertEquals(MAX_LENGTH, text.length)
            true
        }!!
        assertEquals(Note(9, "x".repeat(MAX_LENGTH), 1), edited)
        val restored = edited.revise(original.text) { _, version, _ -> version == 1L }
        assertEquals(original.copy(revision = 2), restored)
        assertNotEquals(original, restored)
    }

    @Test fun cancelledInvalidOrUnchangedEditsCannotRotateHistory() {
        val original = Note(1, "current", 5)
        for (draft in listOf(null, "", "   ", original.text, "x".repeat(MAX_LENGTH + 1))) {
            assertNull(original.revise(draft) { _, _, _ -> error("Unexpected write") })
        }
    }

    @Test fun staleAndFailedWritesNeverReturnAnUpdatedNote() {
        val original = Note(1, "saved", 3)
        assertNull(original.revise("draft") { _, revision, _ -> revision == 4L })
        assertThrows(java.io.IOException::class.java) {
            original.revise("draft") { _, _, _ -> throw java.io.IOException("full") }
        }
        assertEquals(Note(1, "saved", 3), original)
    }

    @Test fun browsingDoesNotCiteAnArbitraryLine() {
        assertNull(matchingLine("one", "  "))
    }

    @Test fun searchesLiteralPunctuationNotPatterns() {
        assertNull(matchingLine("bad", "b.d"))
        assertEquals(1, matchingLine("b.d\nb.d", "b.d"))
    }

    @Test fun findsTheOriginalLineEvenAfterBlankLines() {
        val text = "Service record\r\n\r\nUse filter K42."
        assertEquals(3, matchingLine(text, " k42 "))
    }

    @Test fun onlyACorruptFileCountsAsDamageAndOnlyANewerOneIsRefused() {
        assertEquals(NotebookProblem.Damaged, notebookProblem(SQLiteDatabaseCorruptException("file is not a database")))
        assertEquals(NotebookProblem.Newer, notebookProblem(NewerNotebook()))
        assertEquals(NotebookProblem.Unavailable, notebookProblem(SQLiteException("disk full")))
        assertEquals(NotebookProblem.Unavailable, notebookProblem(java.io.IOException("gone")))
    }

    @Test fun damagedNotebookAndItsJournalMoveAsideTogetherAndNothingElseMoves() {
        val database = folder.newFile("notebook.db").apply { writeText("damaged") }
        folder.newFile("notebook.db-wal").writeText("journal")
        folder.newFile("unrelated.txt").writeText("keep")
        val kept = setAsideNotebook(database)
        assertEquals(listOf("notebook.db.damaged", "notebook.db-wal.damaged"), kept.map { it.name })
        assertFalse(database.exists())
        assertEquals("damaged", kept[0].readText())
        assertEquals("journal", kept[1].readText())
        assertEquals("keep", File(folder.root, "unrelated.txt").readText())
        assertTrue(setAsideNotebook(database).isEmpty())
    }

    @Test fun aNotebookStartedAfterADamagedOneNumbersItsNotesPastTheOldOnes() {
        val database = File(folder.root, "notebook.db")
        assertEquals(0L, noteIdFloor(database))
        for (round in 1L..2L) {
            database.writeText("damaged")
            File(folder.root, "notebook.db-wal").writeText("journal")
            setAsideNotebook(database)
            assertEquals(round * 1_000_000, noteIdFloor(database))
        }
    }

    @Test fun journalFilesMoveFirstAndTheDatabaseLastAndOneSuffixIsUsedForTheSet() {
        val database = folder.newFile("notebook.db").apply { writeText("damaged") }
        for (name in listOf("notebook.db-wal", "notebook.db-shm", "notebook.db-journal")) folder.newFile(name).writeText(name)
        val moves = mutableListOf<String>()
        val kept = setAsideNotebook(database) { from, to -> moves += from.name; moveFile(from, to) }
        assertEquals(listOf("notebook.db-journal", "notebook.db-shm", "notebook.db-wal", "notebook.db"), moves)
        assertEquals(listOf("notebook.db.damaged", "notebook.db-wal.damaged", "notebook.db-shm.damaged",
            "notebook.db-journal.damaged"), kept.map { it.name })
        assertEquals("damaged", kept[0].readText())
        assertEquals("notebook.db-journal", kept[3].readText())
        assertFalse(database.exists())
    }

    @Test fun aTakenNameMovesTheWholeSetToTheNextSuffixAndOverwritesNothing() {
        val database = folder.newFile("notebook.db").apply { writeText("damaged") }
        folder.newFile("notebook.db-journal").writeText("journal")
        folder.newFile("notebook.db-journal.damaged").writeText("earlier")
        val kept = setAsideNotebook(database)
        assertEquals(listOf("notebook.db.damaged-1", "notebook.db-journal.damaged-1"), kept.map { it.name })
        assertEquals("damaged", kept[0].readText())
        assertEquals("journal", kept[1].readText())
        assertEquals("earlier", File(folder.root, "notebook.db-journal.damaged").readText())
        assertFalse(File(folder.root, "notebook.db.damaged").exists())
    }

    @Test fun aMoveThatFailsHalfWayGoesBackAndNothingNewIsMade() {
        val database = folder.newFile("notebook.db").apply { writeText("damaged") }
        folder.newFile("notebook.db-wal").writeText("wal")
        folder.newFile("notebook.db-shm").writeText("shm")
        folder.newFile("notebook.db-journal").writeText("journal")
        val before = folder.root.listFiles()!!.map { it.name }.sorted()
        assertThrows(java.io.IOException::class.java) {
            setAsideNotebook(database) { from, to ->
                if (from.name == "notebook.db-shm") throw java.io.IOException("disk full")
                moveFile(from, to)
            }
        }
        assertEquals(before, folder.root.listFiles()!!.map { it.name }.sorted())
        assertEquals("damaged", database.readText())
        assertEquals("journal", File(folder.root, "notebook.db-journal").readText())
        assertEquals("wal", File(folder.root, "notebook.db-wal").readText())
    }

    @Test fun stoppingTheAppWritesOnlyAChangedSavableEditAndNeverReplacesASavedDraft() {
        val saved = Note(5, "valve\nstep")
        val draft = EditorDraft(5, 0, "valve\nstep\nnew")
        assertTrue(stopWritesDraft(true, saved, saved.text + "\nnew", null, null))
        assertFalse(stopWritesDraft(true, saved, saved.text, null, null))
        assertFalse(stopWritesDraft(true, saved, saved.text + "\nnew", draft, null))
        assertFalse(stopWritesDraft(true, saved, " \n ", null, null))
        assertFalse(stopWritesDraft(true, saved, null, null, null))
        assertFalse(stopWritesDraft(true, saved, "x".repeat(MAX_LENGTH + 1), null, null))
        assertTrue(stopWritesDraft(true, null, "new note", null, null))
        assertFalse(stopWritesDraft(true, null, "", null, null))
    }

    // Drafts stay in memory unless draft recovery is on (docs/android.md). The stop-time write follows that switch.
    @Test fun stoppingTheAppWritesNothingWhileDraftRecoveryIsOff() {
        val saved = Note(5, "valve\nstep")
        assertFalse(stopWritesDraft(false, saved, saved.text + "\nnew", null, null))
        assertFalse(stopWritesDraft(false, null, "new note", null, null))
    }

    // The draft the app wrote by itself follows the edit. A draft the user kept is never replaced.
    @Test fun anAutomaticDraftIsUpdatedAtTheNextStopAndAKeptDraftIsNot() {
        val note = Note(5, "valve")
        val auto = EditorDraft(5, 0, "valve one")
        assertTrue(stopWritesDraft(true, note, "valve one two", auto, auto))
        assertFalse("nothing new to write", stopWritesDraft(true, note, "valve one", auto, auto))
        val kept = EditorDraft(5, 0, "kept by hand")
        assertFalse(stopWritesDraft(true, note, "valve one two", kept, null))
        assertFalse(stopWritesDraft(true, note, "valve one two", kept, auto))
    }

    // Saving or discarding the edit removes the draft the app wrote for it. Any other draft stays.
    @Test fun theAutomaticDraftGoesWithItsEdit() {
        val auto = EditorDraft(5, 0, "valve one")
        assertEquals(auto, autoDraftToDrop(checkpoint = auto, auto = auto))
        assertNull(autoDraftToDrop(checkpoint = EditorDraft(5, 0, "kept by hand"), auto = auto))
        assertNull(autoDraftToDrop(checkpoint = auto, auto = null))
        assertNull(autoDraftToDrop(checkpoint = null, auto = auto))
    }

    // An automatic draft found when the app starts belongs to no edit: the user has not seen it yet. Saving,
    // discarding or leaving another edit, or a fresh edit of the same note, must not remove or replace it.
    @Test fun anAutomaticDraftFoundAtStartUpIsLeftAloneUntilItIsResumed() {
        val auto = EditorDraft(5, 0, "valve one")
        val found = DraftOwner().reloaded(auto, auto.mark())
        assertEquals(auto, found.auto)
        assertNull(autoDraftToDrop(auto, found.own))
        assertFalse(stopWritesDraft(true, Note(7, "pump"), "pump two", auto, found.own))
        assertFalse(stopWritesDraft(true, Note(5, "valve"), "valve x", auto, found.own))
    }

    @Test fun aResumedAutomaticDraftFollowsItsEditAgainUntilTheEditorCloses() {
        val auto = EditorDraft(5, 0, "valve one")
        val resumed = DraftOwner().reloaded(auto, auto.mark()).resumed(auto)
        assertEquals(auto, autoDraftToDrop(auto, resumed.own))
        assertTrue(stopWritesDraft(true, Note(5, "valve"), "valve one two", auto, resumed.own))
        assertNull(resumed.editorClosed().own)
        assertEquals("still automatic, so Review saved draft can say so", auto, resumed.editorClosed().auto)
    }

    @Test fun aDraftWrittenAtAStopBelongsToThatEditAndAKeptDraftToNone() {
        val auto = EditorDraft(5, 0, "valve one")
        val open = DraftOwner().writtenAtStop(auto)
        assertEquals(auto, open.own)
        assertEquals("Retry in the editor reads the notebook again", auto, open.reloaded(auto, auto.mark()).own)
        val other = auto.copy(body = "changed on file")
        assertNull(open.reloaded(other, other.mark()).own)
        val kept = EditorDraft(5, 0, "kept by hand")
        assertNull(DraftOwner().reloaded(kept, null).resumed(kept).own)
    }

    // While the notebook is closed a saved draft cannot be compared with its note, so it is not offered for review.
    @Test fun aSavedDraftIsNotOfferedForReviewWhileTheNotebookIsClosed() {
        val draft = EditorDraft(5, 0, "valve one")
        assertNull(reviewableDraft(null, draft))
        assertEquals(draft, reviewableDraft(emptyList(), draft))
        assertNull(reviewableDraft(emptyList(), null))
    }

    // Sources from notes are left out while the notebook is closed. A screen that would use them says so.
    @Test fun screensThatUseNoteSourcesSayWhenTheNotebookIsClosed() {
        assertEquals("Notes unavailable. Sources from notes are left out until the notebook opens.", noteSourcesNotice(null, true))
        assertNull("a project does not use notes", noteSourcesNotice(null, false))
        assertNull(noteSourcesNotice(emptyList(), true))
        assertTrue(localSources(null, true).isEmpty())
        assertEquals(listOf("note:5"), localSources(listOf(Note(5, "valve")), true).map { it.identity })
    }

    // Compose isn't rendered on the JVM. Check the complete list of direct calls in main sources, not
    // just the screens we already know. New calls and changed argument lists require an explicit review.
    // The current arguments contain identifiers, operators and nested calls, not string literals.
    private fun sourceCalls(name: String): Map<String, List<String>> {
        val root = File("src/main")
        val call = Regex("""\b(fun\s+)?${Regex.escape(name)}\s*\(""")
        val comments = Regex("""(?m)^[ \t]*//.*|/\*[\s\S]*?\*/""")
        val found = mutableMapOf<String, List<String>>()
        for (file in root.walkTopDown().onFail { _, error -> throw error }.filter { it.extension == "kt" }) {
            val text = file.readText()
            if (name !in text) continue
            val code = text.replace(comments, " ")
            val arguments = mutableListOf<String>()
            for (match in call.findAll(code)) {
                if (match.groups[1] != null) continue // Only the function declaration.
                val start = match.range.last + 1
                var end = start
                var depth = 1
                while (end < code.length && depth > 0) {
                    when (code[end++]) {
                        '(' -> depth++
                        ')' -> depth--
                    }
                }
                check(depth == 0) { "Unclosed $name in $file" }
                arguments += code.substring(start, end - 1).filterNot(Char::isWhitespace)
            }
            if (arguments.isNotEmpty()) found[file.relativeTo(root).invariantSeparatorsPath] = arguments.sorted()
        }
        return found
    }

    private val mobile = "java/com/bth0mp/fieldkit/mobile"

    @Test fun everyScreenSaysWhetherNotesApplyBeforeItAsksForTheLine() {
        val expected = mapOf(
            "$mobile/ChatScreen.kt" to listOf("notes,turn.excerpt.isNotEmpty()&&vm.thread.project.isEmpty()"),
            "$mobile/EvidenceReview.kt" to listOf("notes,log.project.isEmpty()"),
            "$mobile/EvidenceSheet.kt" to listOf("notes,selection==null"),
            "$mobile/SourceDialog.kt" to listOf("notes,notesApply")
        )
        assertEquals(expected, sourceCalls("noteSourcesNotice"))
    }

    @Test fun sourceDialogUsesTheProjectScopeOfTheScreenThatOpenedIt() {
        val expected = mapOf(
            "$mobile/ChatScreen.kt" to listOf(
                "packet.snapshot(vm.draft,vm.thread.project),books,notes,notesApply=vm.thread.project.isEmpty()",
                "turn,books,notes,notesApply=vm.thread.project.isEmpty(),vm,index"
            ).sorted(),
            "$mobile/EvidenceSheet.kt" to listOf(
                "preview,books,notes,notesApply=selection==null,initial=original"
            )
        )
        assertEquals(expected, sourceCalls("SourceDialog"))
    }

    // With the notebook closed a linked note cannot be shown, so its link must not be removable unseen.
    @Test fun linkingAndUnlinkingANoteNeedTheNotebook() {
        assertFalse(canChangeNoteLink(ready = true, notes = null, linked = true, count = 3))
        assertFalse(canChangeNoteLink(ready = true, notes = null, linked = false, count = 3))
        assertTrue(canChangeNoteLink(ready = true, notes = emptyList(), linked = true, count = 3))
        assertFalse(canChangeNoteLink(ready = true, notes = emptyList(), linked = false, count = 100))
        assertTrue(canChangeNoteLink(ready = true, notes = emptyList(), linked = true, count = 100))
        assertFalse(canChangeNoteLink(ready = false, notes = emptyList(), linked = true, count = 3))
    }

    // Saving a note and removing the draft the app wrote for that edit are one step: both happen or neither does.
    // A removal that fails after the note was saved would leave the editor open, and the next Save would add the
    // note a second time.
    @Test fun aNoteWriteAndItsDraftRemovalAreOneStep() {
        val log = mutableListOf<String>()
        val atomically: (() -> Pair<String?, Boolean>) -> Pair<String?, Boolean> = { work ->
            log += "begin"
            try { work().also { log += "commit" } } catch (e: IllegalStateException) { log += "rollback"; throw e }
        }
        assertEquals("note" to true, saveWithDraft(atomically, { log += "write"; "note" }) { log += "drop"; true })
        assertEquals(listOf("begin", "write", "drop", "commit"), log)
        log.clear()
        assertThrows(IllegalStateException::class.java) {
            saveWithDraft(atomically, { log += "write"; "note" }) { log += "drop"; error("disk full") }
        }
        assertEquals("the write is undone together with the failed removal", listOf("begin", "write", "drop", "rollback"), log)
        log.clear()
        assertEquals(null to false, saveWithDraft(atomically, { log += "write"; null }) { log += "drop"; true })
        assertEquals("nothing was saved, so the draft stays", listOf("begin", "write", "commit"), log)
        log.clear()
        assertEquals("note" to false, saveWithDraft(atomically, { log += "write"; "note" }, null))
        assertEquals(listOf("begin", "write", "commit"), log)
    }

    // Which draft is automatic is remembered across a restart by a fingerprint, never by the text.
    @Test fun theMarkOfAnAutomaticDraftDoesNotHoldItsText() {
        val draft = EditorDraft(5, 2, "the gate code is 4471")
        assertFalse(draft.mark().contains("4471"))
        assertFalse(draft.mark().contains("gate"))
        assertTrue(draft.mark().length in 32..64)
        assertEquals(draft.mark(), EditorDraft(5, 2, "the gate code is 4471").mark())
        assertNotEquals(draft.mark(), draft.copy(body = "the gate code is 4472").mark())
        assertNotEquals(draft.mark(), draft.copy(noteId = null).mark())
        assertNotEquals(draft.mark(), draft.copy(revision = 3).mark())
        assertEquals(draft, automaticDraft(draft, draft.mark()))
        assertNull(automaticDraft(draft, null))
        assertNull(automaticDraft(draft.copy(body = "changed"), draft.mark()))
        assertNull(automaticDraft(null, draft.mark()))
    }

    @Test fun notesLabelsSayUnavailableInsteadOfZeroWhileTheNotebookIsClosed() {
        assertEquals("0 notes", notesCountLabel(0))
        assertEquals("1 note", notesCountLabel(1))
        assertEquals("Notes unavailable", notesCountLabel(null))
        assertEquals("Write or paste text", notesToolHint(emptyList(), 0))
        assertEquals("2 saved", notesToolHint(listOf(Note(1, "a"), Note(2, "b")), 2))
        assertEquals("Notes unavailable", notesToolHint(null, 0))
        assertEquals("Save a note in Notes first.", notesHint(emptyList()))
        assertNull(notesHint(listOf(Note(1, "a"))))
        assertEquals("Notes unavailable.", notesHint(null))
    }

    @Test fun importsNeedRoomForEveryNoteAtOnce() {
        assertTrue(roomFor(0, 100))
        assertTrue(roomFor(99, 1))
        assertFalse(roomFor(1, 100))
        assertFalse(roomFor(99, 2))
        assertFalse(roomFor(0, 0))
    }
}
