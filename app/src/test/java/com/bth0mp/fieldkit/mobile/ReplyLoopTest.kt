package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

// A GGUF reply that keeps repeating itself is stopped, and the repeats are cut from what is kept.
class ReplyLoopTest {
    private fun kept(text: String) = repeatStart(text)?.let { text.substring(0, it).trim() }

    // A reply arrives piece by piece and is checked after each piece.
    private fun everStops(text: String) = (1..text.length).any { repeatStart(text.substring(0, it)) != null }

    @Test fun repetitionControlIsOnUnlessTheUserTurnedItOff() {
        assertEquals(Repetition.Mild, ReplyOptions().repetition)
        assertEquals(Repetition.Mild, savedRepetition(null, chosen = false))
        // "Off" was written with every save before Mild became the default, whether or not it was chosen.
        assertEquals(Repetition.Mild, savedRepetition("Off", chosen = false))
        assertEquals(Repetition.Off, savedRepetition("Off", chosen = true))
        assertEquals(Repetition.Strong, savedRepetition("Strong", chosen = false))
        assertEquals(Repetition.Mild, savedRepetition("Mild", chosen = true))
        assertEquals(Repetition.Mild, savedRepetition("unknown", chosen = true))
    }

    @Test fun theSameLineOrSentenceThreeTimesInARowIsALoop() {
        assertEquals("Pack these:\n1. Water\n2. Map\n3. Bear spray canister",
            kept("Pack these:\n1. Water\n2. Map\n3. Bear spray canister\n4. Bear spray canister\n5. Bear spray canister\n"))
        assertEquals("Stay put. If you are in a group, signal for help.",
            kept("Stay put. " + "If you are in a group, signal for help. ".repeat(3)))
        assertEquals("* Bear spray", kept("* Bear spray\n".repeat(3)))
        // Numbering on one line: the next number shows that the third item is finished.
        assertEquals("List: 41. Bear spray canister", kept("List: 41. Bear spray canister 42. Bear spray canister 43. Bear spray canister 44. B"))
        assertNull(repeatStart("List: 41. Bear spray canister 42. Bear spray canister 43. Bear spray canister"))
    }

    // "1)" and "(1)" number a list as "1." does. A line that only changes its number is the same line.
    @Test fun listNumbersWithABracketAreIgnoredToo() {
        assertEquals("Pack these:\n1) Bear spray canister",
            kept("Pack these:\n1) Bear spray canister\n2) Bear spray canister\n3) Bear spray canister\n4) B"))
        assertEquals("(1) Bear spray canister", kept("(1) Bear spray canister\n(2) Bear spray canister\n(3) Bear spray canister\n(4"))
        assertFalse(everStops("1) Water\n2) Map\n3) Compass\n4) Knife\n5) Whistle\n6) Torch\n"))
        // A time or a ratio is not a list number.
        assertFalse(everStops("10:30 the train leaves.\n11:30 the train leaves.\n12:30 the train leaves.\n13:30 done\n"))
    }

    @Test fun twoInARowOrAnUnfinishedThirdIsNotALoop() {
        assertNull(repeatStart("Boil the water. Boil the water. "))
        assertNull(repeatStart("Boil the water. Boil the water. Boil the wat"))
        assertNull(repeatStart("Boil the water. Boil the water. Boil the water"))
    }

    @Test fun aSingleWordNeedsSixInARow() {
        assertNull(repeatStart("- Water\n".repeat(5)))
        assertEquals("- Water", kept("- Water\n".repeat(6)))
        assertNull(repeatStart("No. No. No. "))
    }

    @Test fun aGroupOfLinesThreeTimesInARowIsALoop() {
        assertEquals("Bring:\nA map and compass\nA first aid kit", kept("Bring:\n" + "A map and compass\nA first aid kit\n".repeat(3)))
        assertNull(repeatStart("Bring:\n" + "A map and compass\nA first aid kit\n".repeat(2)))
        val six = (1..6).joinToString("") { "Step $it is here.\n" }
        assertEquals(six.trim(), kept(six.repeat(3)))
    }

    // Only the fourth copy is cut. The first three stay: the steps between them differ and are worth keeping.
    @Test fun aSentenceSaidForTheFourthTimeIsALoopWhenTwoInFiveSentencesAreRepeats() {
        val text = "Boil the water first. Then filter it. Boil the water first. Let it cool. Boil the water first. Store it. Boil the water first. "
        assertEquals(text.trim().removeSuffix("Boil the water first.").trim(), kept(text))
        assertEquals(3, Regex("Boil the water first").findAll(checkNotNull(kept(text))).count())
        assertNull(repeatStart(text.replace("Store it. Boil the water first. ", "Store it. ")))
        assertNull(repeatStart("Stir well. Add salt. Stir well. Add flour. Stir well. Add water. Stir well. "))
    }

    @Test fun aRepeatedInstructionBetweenDifferentStepsIsNotALoop() {
        val workout = listOf("Push-ups", "Squats", "Lunges", "Plank").joinToString("") { "$it: do ten slow repetitions. Rest for one minute. " }
        assertFalse(everStops(workout))
        val song = (1..4).joinToString("") { verse ->
            (1..4).joinToString("") { "Verse $verse line $it goes here\n" } + "Sing it by the fire\nUnder the open sky\n"
        }
        assertFalse(everStops(song))
    }

    @Test fun sentencesThatEndInDifferentNumbersAreDifferentSentences() {
        assertFalse(everStops("Boil for 5. Boil for 10. Boil for 15. Boil for 20. "))
        assertFalse(everStops("Heat it to 100. Heat it to 200. Heat it to 300. Heat it to 400. "))
        // Numbers that count up are the numbering of a list written on one line.
        assertFalse(everStops("1. Water 2. Map 3. Compass 4. Knife 5. Whistle 6. Torch 7. Rope "))
        assertEquals("1. Water 2. Map 3. Bear spray canister",
            kept("1. Water 2. Map 3. Bear spray canister 4. Bear spray canister 5. Bear spray canister 6. B"))
    }

    @Test fun rowsOfNumbersAreNotSentences() {
        assertFalse(everStops("[[0, 0, 0],\n [0, 0, 0],\n [0, 0, 0],\n [0, 0, 0]]\n"))
        assertFalse(everStops("| 0 | 0 |\n".repeat(8)))
        assertFalse(everStops("-----\n".repeat(8) + "=====\n".repeat(8)))
    }

    @Test fun insideACodeBlockOnlySixIdenticalLinesInARowAreALoop() {
        val row = "<li><a href=\"#\">Link</a></li>\n"
        assertFalse(everStops("```html\n<ul>\n" + row.repeat(5) + "</ul>\n```\nThat is the list.\n"))
        assertEquals("```html\n<ul>\n" + row.trim(), kept("```html\n<ul>\n" + row.repeat(6)))
        // The same condition four times in one function.
        val checks = listOf("a", "b", "c", "d").joinToString("") { "if (x == null) {\n  $it()\n}\n" }
        assertFalse(everStops("```kotlin\n$checks```\nThat is all.\n"))
        // An empty table with three rows.
        assertFalse(everStops("```html\n<table>\n" + "<tr>\n<td></td>\n<td></td>\n</tr>\n".repeat(3) + "</table>\n```\n"))
        // After the block closes, the rules for sentences apply again.
        assertTrue(everStops("```\nx = 1\n```\n" + "Run the code again now.\n".repeat(3)))
        // A long run that keeps coming back is a loop in code too.
        val lines = "val reading = sensor.readTemperature()\nprintln(\"Temperature is \" + reading)\n"
        assertTrue(everStops("```kotlin\n" + lines.repeat(4)))
    }

    @Test fun theSameLongRunOfTextForTheThirdTimeIsALoop() {
        val block = "the water will be clean and safe to drink after you have boiled it for one minute and "
        assertEquals("Start with " + block.trim(), kept("Start with " + block.repeat(3)))
        assertNull(repeatStart("Start with " + block.repeat(2)))
    }

    // From a real reply: item 2 came back as items 5 and 6. Items 3 and 4 were new and are kept.
    @Test fun aRunThatComesBackLaterIsCutAtTheSentenceBeforeItsSecondCopy() {
        val items = listOf("Include a list of common first aid supplies such as bandages and antiseptic wipes.",
            "Include a list of emergency supplies like a portable stove, fuel, batteries, and a spare tire.",
            "Include a list of medications you may need, including prescription drugs.",
            "Include a list of personal items such as a flashlight and a whistle.")
        fun line(number: Int, text: String) = "$number. **First Aid Kit:** $text\n\n"
        val start = items.mapIndexed { i, text -> line(i + 1, text) }.joinToString("")
        val reply = start + line(5, items[1]) + "6. **First Aid Kit:** Include a list of emergency supplies like a portable"
        assertEquals(start.trim(), kept(reply))
        assertNull(repeatStart(start + line(5, items[1])))
    }

    @Test fun listsThatShareAPatternAreNotLoops() {
        assertFalse(everStops((1..24).joinToString("") { "Item $it\n" }))
        val parts = listOf("oil", "tyres", "lights", "brakes", "water", "belts", "battery", "fuses", "wipers", "horn", "mirrors", "jack")
        assertFalse(everStops(parts.mapIndexed { i, part -> "${i + 1}. Check the $part.\n" }.joinToString("")))
        assertFalse(everStops("| Metal | Melts |\n| --- | --- |\n| Iron | 1538 |\n| Tin | 232 |\n| Lead | 327 |\n"))
        assertFalse(everStops("fun a() {\n  return 1\n}\nfun b() {\n  return 2\n}\nfun c() {\n  return 3\n}\n"))
        assertFalse(everStops("1.\n2.\n3.\n4.\n5.\n6.\n7.\n"))
        assertFalse(everStops("Paris is the capital of France. It is on the Seine. "))
        assertFalse(everStops("Day 1: walk to the lake.\nDay 2: walk to the hut.\nDay 3: walk to the pass.\nDay 4: walk to the road.\n"))
        assertNull(repeatStart(""))
    }

    // A short phrase without a full stop. Its second copy starts one phrase later, not 72 characters later.
    @Test fun aShortPhraseOnALoopKeepsOneCopy() {
        assertEquals("and then you boil it", kept("and then you boil it ".repeat(12)))
        assertNull(repeatStart("and then you boil it ".repeat(9)))
    }

    private fun upTo(text: String, cut: Int?) = cut?.let { text.substring(0, it) }

    // One word over and over has no sentence end, so the rules for sentences never see it.
    @Test fun aWordTwelveTimesInARowIsCutAfterItsFirstCopy() {
        val text = "Boil the water. Then go " + "go ".repeat(11)
        assertEquals("Boil the water. Then go", upTo(text, wordLoopStart(text)))
        assertNull(wordLoopStart("Then go " + "go ".repeat(10)))
        // A piece can bring two words, so the run may be longer than twelve when it is seen.
        val longer = "Then blue " + "Blue ".repeat(12)
        assertEquals("Then blue", upTo(longer, wordLoopStart(longer)))
        val line = "Steps:\n" + "wait ".repeat(13)
        assertEquals("Steps:\nwait", upTo(line, wordLoopStart(line)))
    }

    @Test fun inACodeBlockARepeatedWordIsNotALoop() {
        assertNull(wordLoopStart("```\ninsert into t values (" + " NULL".repeat(12)))
        val after = "```\nx = 1\n```\nThen wait " + "wait ".repeat(11)
        assertEquals("```\nx = 1\n```\nThen wait", upTo(after, wordLoopStart(after)))
    }

    // A reply arrives piece by piece. The first cut that is reported is the one that is used.
    private fun stopped(guard: LoopGuard, text: String) =
        (1..text.length).firstNotNullOfOrNull { guard.cutAt(text.substring(0, it)) }?.let { text.substring(0, it).trim() }

    private val list = "Tidy this list:\n- oat milk\n- oat milk\n- oat milk\n- brown eggs"

    @Test fun whatTheMessageItselfRepeatsMayBeRepeatedBack() {
        val reply = "Here is the list:\n- oat milk\n- oat milk\n- oat milk\n- brown eggs\nDone.\n"
        assertEquals("Here is the list:\n- oat milk", stopped(LoopGuard(Repetition.Mild, "Tidy this list."), reply))
        assertNull(stopped(LoopGuard(Repetition.Mild, list), reply))
        // As often as the message has it, not more.
        assertEquals("Here is the list:\n- oat milk",
            stopped(LoopGuard(Repetition.Mild, list), "Here is the list:\n" + "- oat milk\n".repeat(5)))
    }

    // Before, a message that repeated anything switched the whole check off for its reply.
    @Test fun aLoopOnOtherTextIsStillStoppedWhenTheMessageRepeats() {
        val guard = LoopGuard(Repetition.Strong, list)
        assertEquals("Here is the list. I can help you with that.",
            stopped(guard, "Here is the list. " + "I can help you with that. ".repeat(3)))
        assertEquals("Here is the list: oat", stopped(guard, "Here is the list: oat " + "oat ".repeat(11)))
        assertEquals("and then you boil it", stopped(guard, "and then you boil it ".repeat(12)))
    }

    @Test fun aWordRunInTheMessageMayBeRepeatedBack() {
        val chant = "Finish this chant: " + "na ".repeat(12) + "hey"
        assertNull(stopped(LoopGuard(Repetition.Mild, chant), "na ".repeat(12) + "hey hey goodbye"))
        assertEquals("na", stopped(LoopGuard(Repetition.Mild, "Finish this chant."), "na ".repeat(12) + "hey hey goodbye"))
    }

    @Test fun withRepetitionControlOffNothingIsStopped() {
        val guard = LoopGuard(Repetition.Off, "Hello")
        assertNull(stopped(guard, "Go north now. ".repeat(6)))
        assertNull(stopped(guard, "go ".repeat(20)))
    }

    @Test fun whatIsKeptIsNeverEmpty() {
        for (text in listOf("Go north. ".repeat(3), "A\nB\n".repeat(9), "x y z. ".repeat(4), "- Water\n".repeat(6))) {
            assertTrue(text, kept(text)!!.isNotEmpty())
        }
    }
}
