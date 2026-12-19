package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException

class ProjectSourcesTest {
    @get:Rule val folder = TemporaryFolder()
    private val guide = ShelfSource("camp.txt", text = { "Bluebird trail starts north." })
    private val other = ShelfSource("camp.txt", archive = { error("outside scope") }, identity = "link:private")
    private val shelf = listOf(other, guide)

    @Test fun retryResolvesTheSameProjectRulesAndOnlyItsVersionedSelection() {
        val rules = ProjectRules().edit("A", "Use metric").edit("B", "Use inches")
        val b = ShelfSource("camp.txt", text = { "Bluebird is in project B" }, identity = "link:b")
        ProjectSources(folder.root, "A").save(listOf(guide))
        ProjectSources(folder.root, "B").save(listOf(b))
        val original = ThreadLog("first", listOf(Turn("Bluebird", "north", "m")), project = "A")
        val branch = original.revisit(0).branch
        assertEquals("Use metric", rules.resolve(ReplyOptions(), branch.project).instructions)
        val selection = ProjectSources(folder.root, branch.project).load()
        val found = selection.search("Bluebird", listOf(b, guide)).matches.single()
        assertTrue(found.body.contains("north"))
        assertTrue(selection.search("Bluebird", listOf(b)).matches.isEmpty())
        assertFalse(ProjectSources(folder.root, "B").load().allows(found))
        assertEquals("A", original.project)
    }

    @Test fun missingChangedAmbiguousOrRevokedStopsEvenPartialResults() {
        val store = ProjectSources(folder.root, "Hill")
        val second = ShelfSource("second", text = { "Bluebird" })
        val scope = store.save(listOf(guide, second))
        val revoked = ShelfSource("second", text = { throw SecurityException() })
        val changed = ShelfSource("second", text = { "Bluebird new file" })
        for (files in listOf(shelf, shelf + revoked, shelf + changed, shelf + second + second)) {
            val result = scope.search("Bluebird", files)
            assertTrue(result.matches.isEmpty())
            assertTrue(result.unavailable > 0)
        }
        assertEquals(2, scope.search("Bluebird", shelf + second).matches.size)
        assertThrows(SecurityException::class.java) { store.save(listOf(revoked)) }
        assertEquals(scope, store.load())
    }

    @Test fun cancelAndOversizePreservePreviousSelection() {
        val store = ProjectSources(folder.root, "../Hill")
        val saved = store.save(listOf(guide))
        assertThrows(CancellationException::class.java) { store.save(emptyList()) { throw CancellationException() } }
        assertThrows(CancellationException::class.java) { saved.search("Bluebird", shelf) { throw CancellationException() } }
        assertThrows(IllegalArgumentException::class.java) { store.save(List(13) { ShelfSource("$it", text = { "" }) }) }
        assertThrows(IllegalArgumentException::class.java) { store.save(listOf(guide, guide)) }
        assertThrows(IllegalArgumentException::class.java) { ProjectSources(folder.root, " Hill") }
        assertEquals(saved, store.load())
        assertEquals(1, folder.root.listFiles()!!.single().listFiles()!!.size)
    }

    @Test fun staleOrUnattributedPicksCannotReplaceDraftSources() {
        val saved = ProjectSources(folder.root, "Hill").save(listOf(guide))
        val passage = saved.search("Bluebird", shelf).matches.single()
        assertTrue(saved.allows(passage))
        assertFalse(saved.allows(passage.copy(sourceCount = 2)))
        assertFalse(saved.allows(passage.copy(links = emptyList())))
        assertFalse(saved.allows(guide.document("camp.txt", "New private content")))
        assertFalse(saved.allows(other.document("camp.txt", passage.body)))
    }

    @Test fun malformedSelectionCannotBecomeGlobal() {
        val store = ProjectSources(folder.root, "Hill")
        store.save(listOf(guide))
        val file = folder.root.listFiles()!!.single().listFiles()!!.single()
        file.writeText("bad data")
        assertThrows(IllegalArgumentException::class.java) { store.load() }
        file.writeText("a:b\na:c")
        assertThrows(IllegalArgumentException::class.java) { store.load() }
    }

    @Test fun archiveEditionSurvivesReloadAndKeepsCitation() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeTrue(sample != null)
        val book = ShelfSource("Reference", archive = { Archive(File(sample!!)) }, identity = "link:archive")
        val store = ProjectSources(folder.root, "Hill")
        store.save(listOf(book))
        val saved = store.load()
        val result = saved.search("abacus", shelf + book)
        assertEquals(saved.versions.values.single(), result.matches.first().links.single().edition)
        assertTrue(saved.search("Bluebird", shelf + book).matches.isEmpty())
    }

    @Test fun reloadOnlyOpensSelectedIdentityEvenWithDuplicateNames() {
        val store = ProjectSources(folder.root, "Hill")
        store.save(listOf(guide))
        val saved = ProjectSources(folder.root, "Hill").load()
        val hit = saved.search("Bluebird", shelf).matches.single()
        assertEquals("Bluebird trail starts north.", hit.body)
        assertEquals(saved.versions.keys.single(), hit.links.single().key)
        assertTrue(ProjectSources(folder.root, "hill").load().search("Bluebird", shelf).matches.isEmpty())
        store.save(emptyList())
        assertTrue(store.load().search("Bluebird", shelf).matches.isEmpty())
    }
}
