package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

// The answer gate compares literals. These cases keep it from rejecting a faithful answer for its formatting.
class AnswerGateTest {
    private fun guide(body: String) = Passage("Guide", body)
    private val boil = "To make water safe, bring it to a rolling boil for one minute, then let it cool in a clean " +
        "covered container. Filter cloudy water through a clean cloth first."

    @Test fun numberedStepsCopiedFromThePassageAreShown() {
        val steps = "1. Filter cloudy water through a clean cloth [1].\n2. Bring it to a rolling boil for one minute [1].\n" +
            "3. Let it cool in a clean covered container [1]."
        assertFalse(guide(boil).withhold(steps))
        assertNotNull(reviewedReply("How do I make water safe?", steps, "local", guide(boil), ""))
        assertFalse(guide(boil).withhold(steps.replace("1. ", "1) ").replace("2. ", "2) ").replace("3. ", "3) ")))
        assertFalse(guide(boil).withhold(steps.replace("1. ", "**Step 1:** ").replace("2. ", "**Step 2:** ").replace("3. ", "**Step 3:** ")))
    }

    @Test fun aLeadingNumberIsListNumberingWhenTheLinesCountOrTwoWordsFollowIt() {
        val gate = guide("North gate 9.")
        assertTrue(gate.withhold("7. North gate [1]."))
        assertTrue(gate.withhold("2. North gate [1].\n3. South gate [1]."))
        assertFalse(gate.withhold("1. North gate [1]."))
        assertTrue(gate.withhold("1. North gate 7 [1].\n2. It is open [1]."))
        assertFalse(gate.withhold("1. North gate 9 [1].\n2. It is open [1]."))
        assertFalse(gate.withhold("What to do:\n1. Go to gate 9 [1].\n2. Wait [1].\n\nWhat to bring:\n1. Water [1].\n2. A map [1]."))
        assertTrue(guide(boil).withhold("1. Boil for 3 minutes [1].\n2. Let it cool [1]."))
    }

    // One numbered line is list numbering when its number is 1 and at least two words follow it on the line.
    @Test fun oneLineNumberedAnswerIsCheckedWithoutItsNumberOnlyWithWordsAfterIt() {
        assertFalse(guide(boil).withhold("1. Boil for one minute [1]."))
        assertTrue(guide("Boil for 5 minutes.").withhold("1. Boil for 10 minutes [1]."))
        assertTrue(guide(boil).withhold("1."))
        assertTrue(guide(boil).withhold("1. Yes [1]."))
        assertTrue(guide(boil).withhold("7. Boil the water [1]."))
    }

    @Test fun rangesMatchWhicheverDashIsUsed() {
        val enDash = guide("A bloomery runs at 1,000–1,200 °C and yields a spongy mass of iron called a bloom.")
        val hyphen = guide("A bloomery runs at 1,000-1,200 °C and yields a spongy mass of iron called a bloom.")
        assertFalse(enDash.withhold("A bloomery runs at 1,000-1,200 °C and yields a bloom [1]."))
        assertFalse(hyphen.withhold("A bloomery runs at 1,000 to 1,200 °C and yields a bloom [1]."))
        assertFalse(hyphen.withhold("A bloomery runs at 1,000–1,200 °C [1]."))
        assertTrue(hyphen.withhold("A bloomery runs at 1,000-1,300 °C [1]."))
    }

    @Test fun aHyphenAfterALetterIsNotAMinusSign() {
        assertFalse(guide("Vitamin B 12 and omega 3 are listed.").withhold("It lists vitamin B-12 and omega-3 [1]."))
        assertTrue(guide("Store it at 5 °C.").withhold("Store it at -5 °C [1]."))
        assertFalse(guide("Store it at −5 °C.").withhold("Store it at -5 °C [1]."))
    }

    @Test fun thousandsSeparatorsAndPercentWordsMatch() {
        assertFalse(guide("The kiln reaches 1000 degrees.").withhold("The kiln reaches 1,000 degrees [1]."))
        assertFalse(guide("The kiln reaches 1,000 degrees.").withhold("The kiln reaches 1000 degrees [1]."))
        assertFalse(guide("Add about 10 percent lime by weight.").withhold("Add about 10% lime by weight [1]."))
        assertFalse(guide("Add about 10% lime by weight.").withhold("Add about 10 per cent lime by weight [1]."))
        assertTrue(guide("Add about 10 grams of lime.").withhold("Add about 10% lime [1]."))
        assertTrue(guide("Use 1,5 litres.").withhold("Use 15 litres [1]."))
    }

    @Test fun aDigitMatchesTheSameNumberSpelledOutBeforeTheSameWord() {
        assertFalse(guide("Boil for one minute.").withhold("Boil for 1 minute [1]."))
        assertFalse(guide("Add two chlorine tablets.").withhold("Add 2 tablets [1]."))
        assertTrue(guide("Boil for one minute.").withhold("Boil for 1 hour [1]."))
        assertTrue(guide("No one should drink it. Boil for ten minutes.").withhold("Add 1 cup of cement [1]."))
        assertFalse(guide("Boil for 1 minute.").withhold("Boil for 1 minute [1]."))
    }

    @Test fun clockTimesMatchWithOrWithoutDots() {
        val clinic = guide("The clinic closes at 5 pm on weekdays.")
        assertFalse(clinic.withhold("The clinic closes at 5 p.m. on weekdays [1]."))
        assertFalse(clinic.withhold("The clinic closes at 5 PM [1]."))
        assertFalse(clinic.withhold("The clinic closes at 5pm [1]."))
        assertTrue(clinic.withhold("The clinic closes at 6 p.m. [1]."))
        assertTrue(clinic.withhold("The clinic closes at noon [1]."))
    }

    @Test fun quotingTheQuestionIsNotAQuotationOfTheSource() {
        val question = "How do I splint a fracture?"
        val reply = "The passage does not answer the question \"How do I splint a fracture?\" [1]."
        assertTrue(guide(boil).withhold(reply))
        assertFalse(guide(boil).withhold(reply, question))
        assertNotNull(reviewedReply(question, reply, "local", guide(boil), ""))
        assertTrue(guide(boil).withhold("It says \"boil for an hour\" [1].", question))
        assertTrue(guide(boil).withhold("The passage says \"splint a fracture\" with a clean cloth [1].", question))
    }

    // The next four come from the independent review of this gate: each showed a value the passage does not give.
    @Test fun aSpelledNumberSupportsADigitOnlyForTheWordsItCounts() {
        val rest = guide("Rest one hour each day and drink water.")
        assertFalse(rest.withhold("Rest 1 hour each day [1]."))
        assertEquals("Number not in the passage: 1", rest.withholdReason("Rest 1 day [1]."))
        assertFalse(guide("Boil for one full minute.").withhold("Boil for 1 minute [1]."))
        assertTrue(guide("Use one cup, then wait a minute.").withhold("Wait 1 minute [1]."))
        assertFalse(guide("Boil for twenty-five minutes.").withhold("Boil for 25 minutes [1]."))
        assertFalse(guide("Walk two hundred metres north.").withhold("Walk 200 metres north [1]."))
        assertTrue(guide("Boil for twenty-five minutes.").withhold("Boil for 20 minutes [1]."))
    }

    @Test fun aNumberSpelledOutInTheAnswerIsCheckedWhenItMeasuresSomething() {
        val five = guide("Boil the water for 5 minutes, then let it cool.")
        assertEquals("Number not in the passage: ten", five.withholdReason("Boil the water for ten minutes [1]."))
        assertTrue(five.withhold("Boil the water for twenty minutes [1]."))
        assertTrue(five.withhold("Boil the water for twenty-five minutes [1]."))
        assertFalse(five.withhold("Boil the water for five minutes [1]."))
        assertFalse(guide(boil).withhold("Boil for one minute [1]."))
        assertFalse(guide("Boil for twenty-five minutes.").withhold("Boil for twenty-five minutes [1]."))
        // No number in the passage at all: a measure still needs one.
        assertTrue(guide("Boil the water, then let it cool.").withhold("Boil the water for ten minutes [1]."))
        // The passage counts something else with that word.
        assertTrue(guide("Add 3 drops per litre.").withhold("Add two drops per litre [1]."))
        // Counting words that measure nothing are not claims about the passage.
        assertFalse(five.withhold("There are two things to do: boil the water and let it cool [1]."))
        assertFalse(five.withhold("No one should skip the boil. One way is a rolling boil [1]."))
        assertFalse(five.withhold("One day you may need this: boil the water [1]."))
    }

    @Test fun morningAndEveningAreDifferentTimes() {
        val evening = guide("The clinic closes at 9:00 pm on weekdays.")
        assertEquals("Time not in the passage: 9:00 am", evening.withholdReason("The clinic closes at 9:00 am [1]."))
        assertFalse(evening.withhold("The clinic closes at 9:00 p.m. [1]."))
        assertFalse(evening.withhold("The clinic closes at 9 pm [1]."))
        assertFalse(evening.withhold("The clinic closes at 9:00 [1]."))
        assertTrue(guide("The clinic closes at 9 pm.").withhold("The clinic closes at 9 am [1]."))
        assertTrue(guide("The clinic closes at 9:00.").withhold("The clinic closes at 9:00 pm [1]."))
        assertFalse(guide("The clinic opens at 08:30.").withhold("It opens at 8:30 [1]."))
        assertTrue(guide("Mix bleach 1:10 with water.").withhold("Mix bleach 1:20 with water [1]."))
        assertFalse(guide("Mix bleach 1:10 with water.").withhold("Mix bleach 1:10 with water [1]."))
    }

    // "noon" is 12:00 pm and "midnight" is 12:00 am, so each agrees with the clock form of the same time.
    @Test fun noonAndMidnightAgreeWithTheSameClockTime() {
        assertFalse(guide("Close at 12 pm.").withhold("Close at noon [1]."))
        assertFalse(guide("Close at noon.").withhold("Close at 12 pm [1]."))
        assertFalse(guide("Open at 12 am.").withhold("Open at midnight [1]."))
        assertFalse(guide("Open at midnight.").withhold("Open at 12 am [1]."))
        assertTrue(guide("Open at 12:00 am.").withhold("Open at noon [1]."))
        assertTrue(guide("Open at 12:00 pm.").withhold("Open at midnight [1]."))
        assertFalse(guide("Close at 12:00 pm.").withhold("Close at 12:00 [1]."))
        assertFalse(guide("Close at 12:00 am.").withhold("Close at 12:00 [1]."))
    }

    @Test fun onlyTheWholeQuestionMayBeQuotedWithoutBeingInThePassage() {
        val question = "Is the spring water safe to drink?"
        val spring = guide("Never drink water from this spring.")
        assertFalse(spring.withhold("You asked \"Is the spring water safe to drink?\" The passage says never to drink it [1].", question))
        assertFalse(spring.withhold("You asked \"is the spring water safe to drink\" [1].", question))
        assertTrue(spring.withhold("The passage says \"the spring water safe to drink\" [1].", question))
        assertTrue(spring.withhold("It is \"safe to drink\" [1].", question))
    }

    @Test fun thePromptAsksForSentencesBecauseListNumbersAreNotInThePassage() {
        for (count in 1..3) assertTrue(sourcePrompt(Passage("Guide", "data", count), "How?").contains("plain sentences"))
    }

    @Test fun theReasonNamesWhatCouldNotBeMatched() {
        assertNull(guide(boil).withholdReason("Boil it for one minute [1]."))
        assertTrue(guide(boil).withholdReason("Boil it for 45 minutes [1].")!!.contains("45"))
        assertTrue(guide(boil).withholdReason("It says \"use bleach\" [1].")!!.contains("use bleach"))
        assertTrue(guide(boil).withholdReason("Boil it [3].")!!.contains("[3]"))
        assertTrue(guide(boil).withholdReason("Do it at 7:30 am [1].")!!.contains("7:30"))
        assertNotNull(guide(boil).withholdReason("x".repeat(8001)))
    }
}
