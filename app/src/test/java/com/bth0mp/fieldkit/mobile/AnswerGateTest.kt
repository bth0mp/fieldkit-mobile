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

    @Test fun aLeadingNumberIsOnlyListNumberingWhenTheLinesCountFromOne() {
        val gate = guide("North gate 9.")
        assertTrue(gate.withhold("7. North gate [1]."))
        assertTrue(gate.withhold("2. North gate [1].\n3. South gate [1]."))
        assertTrue(gate.withhold("1. North gate [1]."))
        assertTrue(gate.withhold("1. North gate 7 [1].\n2. It is open [1]."))
        assertFalse(gate.withhold("1. North gate 9 [1].\n2. It is open [1]."))
        assertFalse(gate.withhold("What to do:\n1. Go to gate 9 [1].\n2. Wait [1].\n\nWhat to bring:\n1. Water [1].\n2. A map [1]."))
        assertTrue(guide(boil).withhold("1. Boil for 3 minutes [1].\n2. Let it cool [1]."))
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
