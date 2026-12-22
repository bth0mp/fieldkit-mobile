package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class ModelPresetTest {
    @Test fun aSwipedSheetKeepsUnsavedChangesUnlessTheSettingsMovedOn() {
        val model = catalog.first()
        val saved = ReplyOptions()
        val edit = ReplyEdit(model, saved, null)
        assertFalse(edit.resumes(model, saved, null)) // nothing typed, start fresh
        edit.draft = saved.copy(instructions = "Use metric units.")
        assertTrue(edit.resumes(model, saved, null))
        assertFalse(edit.resumes(catalog.last(), saved, null))
        assertFalse(edit.resumes(model, saved.copy(battery = BatteryMode.On), null))
        assertFalse(edit.resumes(model, saved, ModelPreset.quick))
    }

    private val model = catalog.first { it.isGgufChat() }
    private val second = catalog.last { it.isGgufChat() }
    private val custom = ModelPreset(Recall.Longer, Style.Creative, Length.Medium)
    private val defaults = ReplyOptions(Recall.Brief, Style.Focused, Length.Short, "Private instruction")

    private val turns = (1..18).map { Turn("Where?", "山", "old", excerpt = "not replayed") }
    private val log = ThreadLog(turns = turns, project = "Trail")
    private val rules = ProjectRules(mapOf("Trail" to "é"))

    @Test fun malformedSettingsFallBackAsAUnit() {
        for (raw in listOf(1, "Off:Focused", "Brief:Unknown:Default", custom.encode() + ":junk", "x".repeat(1000))) {
            assertNull(model.preset(mapOf(model.presetKey to raw)))
        }
        val plan = model.plan(defaults, null, rules, log.copy(project = "trail"), false, " Ask ", null)
        assertEquals(defaults, plan.settings)
        assertEquals("Ask", plan.prompt)
        assertEquals(turns.takeLast(2), plan.recalled)
    }

    @Test fun projectAndPowerOverrideOnlyWhatTheyOwn() {
        val auto = defaults.copy(battery = BatteryMode.Auto)
        val normal = model.plan(auto, custom, rules, log, false, "Hello", null)
        assertEquals("é", normal.settings.instructions)
        assertEquals(custom, normal.settings.preset())
        assertEquals(16, normal.recalled.size)
        assertEquals(384, normal.outputLimit)
        val light = model.plan(auto, custom, rules, log, true, "Hello", null)
        assertEquals(128, light.outputLimit)
        assertEquals(2, light.recalled.size)
        assertEquals(Style.Creative, light.settings.style)
        assertEquals(normal, model.plan(auto, custom, rules, log, false, "Hello", null))
        for (saver in listOf(false, true)) {
            assertTrue(model.plan(auto.copy(memory = Recall.Off), custom, rules, log, saver, "Hi", null).recalled.isEmpty())
            assertTrue(model.plan(auto, custom.copy(memory = Recall.Off), rules, log, saver, "Hi", null).recalled.isEmpty())
        }
    }

    @Test fun exactFitAndOverBudgetNeverSplitTurnsOrDropNewSource() {
        val last = turns.last()
        val question = "x".repeat(Recall.Brief.bytes - 2 - last.recallCost())
        val fit = model.plan(defaults, ModelPreset.quick, rules, log, false, question, null)
        assertEquals(listOf(last), fit.recalled)
        assertEquals(1800, fit.inputBytes)
        assertTrue(model.plan(defaults, null, rules, log, false, question + "x", null).recalled.isEmpty())
        val source = Passage("Guide", "山".repeat(950))
        val full = model.plan(defaults, null, rules, log, false, "Hi", source)
        assertEquals(sourcePrompt(source, "Hi"), full.prompt)
        assertTrue(full.recalled.isEmpty())
        assertEquals(full.prompt.toByteArray().size + 2, full.inputBytes)
    }

    @Test fun quickPlanRunsOnPinnedCpuModelWhenFixturesArePresent() {
        val fixtures = System.getenv("FIELDKIT_GGUF_FIXTURES")
        org.junit.Assume.assumeNotNull(fixtures)
        val dir = java.nio.file.Files.createTempDirectory("preset-check").toFile()
        try {
            java.io.File(fixtures, model.file).copyTo(model.location(dir))
            val plan = model.plan(ReplyOptions(style = Style.Creative), ModelPreset.quick, rules,
                ThreadLog(), false, CHECK_QUESTION, null)
            assertEquals(128, plan.settings.ggufLimit)
            assertEquals(Style.Default, plan.settings.style)
            val answer = kotlinx.coroutines.runBlocking {
                model.replyGguf(dir, plan.settings, plan.recalled, plan.prompt) {}
            }
            assertTrue(answer.contains("Paris"))
            println("Quick preset: ${model.name} · ${plan.outputLabel} · $answer")
        } finally { dir.deleteRecursively() }
    }

    @Test fun defaultLimitDependsOnEngine() {
        val lite = catalog.first { it.file.endsWith(".litertlm") }
        assertNull(lite.plan(ReplyOptions(), null, rules, log, false, "Hi", null).outputLimit)
        assertEquals(384, model.plan(ReplyOptions(), null, rules, log, false, "Hi", null).outputLimit)
        assertEquals(128, lite.plan(ReplyOptions(), ModelPreset.quick, rules, log, false, "Hi", null).outputLimit)
    }

    @Test fun restartSwitchAndResetUseFileIdentityNotDisplayNames() {
        val saved = mapOf(model.presetKey to custom.encode(), second.presetKey to ModelPreset.quick.encode())
        assertEquals(custom, model.preset(saved))
        assertEquals(custom, model.copy(name = "Renamed").preset(saved))
        assertEquals(ModelPreset.quick, second.copy(name = model.name).preset(saved))
        val reset = saved - model.presetKey
        assertNull(model.preset(reset))
        assertEquals(ModelPreset.quick, second.preset(reset))
        assertEquals(custom, model.preset(saved))
        assertFalse(defaults.preset().encode().contains(defaults.instructions))
    }
}
