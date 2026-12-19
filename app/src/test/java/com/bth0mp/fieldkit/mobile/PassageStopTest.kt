package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

// The checks that run before a model is asked. A stop disables "Explain with model", so a false one is a dead end.
class PassageStopTest {
    private fun passage(name: String, text: String) = ShelfSource(name, text = { text }).document(name, text)
    private fun stop(question: String, vararg bodies: String): String? {
        val parts = bodies.mapIndexed { i, body -> passage("Guide ${i + 1}", body) }
        return (if (parts.size == 1) parts.single() else numberedSources(parts)).snapshot(question, "").review().stop
    }
    private val clockStop = "Clock time not found in the selected material. Check for other wording."
    private val conflictStop = "Possible conflict. Compare editions or select one."

    @Test fun closingAValveOrAWoundIsNotAQuestionAboutTheClock() {
        assertNull(stop("How do I close a gas valve?", "To close a gas valve, turn the handle a quarter turn until it is crosswise to the pipe."))
        assertNull(stop("How do I close a wound?", "Close a wound with clean adhesive strips after washing it."))
        assertNull(stop("How should a closed fracture be splinted?", "A closed fracture should be splinted above and below the break."))
        assertNull(stop("What time of year should I plant potatoes?", "Plant potatoes in early spring, the time of year when the soil can be worked."))
        assertNull(stop("What time of day is best to harvest?", "The best time of day to harvest is early morning."))
        assertNull(stop("When did the mine close?", "The mine closed in 1985 and did not open again."))
    }

    @Test fun aQuestionAboutHoursStillNeedsAClockTimeInThePassage() {
        val silent = "The clinic is next to the north gate."
        for (question in listOf("What time does the clinic open?", "What time is the clinic open?", "When does the clinic close?",
            "When is the clinic closed?", "What are the opening hours?", "Closing time?", "Clinic hours of operation?")) {
            assertEquals(question, clockStop, stop(question, silent))
        }
        assertNull(stop("When does the clinic close?", "The clinic closes at 5 pm."))
        assertNull(stop("What time does the clinic open?", "The clinic opens at 08:30."))
    }

    @Test fun differentNumbersAfterAConnectingWordAreNotAConflict() {
        assertNull(stop("Safe water?", "To make water safe, boil for 1 minute.", "With tablets, wait for 30 minutes before drinking the water."))
        assertNull(stop("Water?", "Water boils at 100 °C.", "Ice melts at 0 °C to give water."))
        assertNull(stop("Bread?", "Use 2 cups of 3 flours for bread.", "A loaf of 12 slices of bread."))
        assertNull(stop("Mill?", "The mill was built in 1850.", "The mill dam was rebuilt in 1900."))
        assertNull(stop("Fire?", "Step 1: gather dry wood for the fire.", "Step 3: light the fire from below."))
    }

    // From the independent review: after a connecting word, the action before it and the unit after the number say what is measured.
    @Test fun theSameActionAndUnitWithAnotherValueStillStops() {
        assertEquals(conflictStop, stop("boil", "Boil for 1 minute.", "Boil for 10 minutes."))
        assertEquals(conflictStop, stop("boil", "Boil the water for 1 minute.", "Boil the water for 10 minutes."))
        assertEquals(conflictStop, stop("store", "Store it below 5 °C.", "Store it below 25 °C."))
        assertEquals(conflictStop, stop("wait", "Wait for 2 days.", "Wait for 1 day."))
        assertNull(stop("boil", "Boil for 1 minute.", "Boil for 1 minute at sea level."))
        assertNull(stop("soak", "Soak the beans for 8 hours.", "Soak the rice for 10 hours."))
        assertNull(stop("store", "Store it below 5 °C.", "Heat it above 60 °C."))
        assertNull(stop("soak", "Soak for 8 hours.", "Soak for 10 minutes in hot water."))
        val review = numberedSources(listOf(passage("A", "Boil for 1 minute."), passage("B", "Boil for 10 minutes."))).snapshot("boil", "").review()
        assertEquals(listOf("boil for … minute: [1] 1 · [2] 10"), review.conflicts)
    }

    @Test fun aQuestionAboutWhenToDoSomethingIsNotAQuestionAboutTheClock() {
        assertNull(stop("When do I close the gas valve?", "Close the gas valve before you leave the cabin."))
        assertNull(stop("When can we open the vent?", "Open the vent once the stove is lit."))
        assertEquals(clockStop, stop("When does the valve shop close?", "The valve shop is next to the north gate."))
    }

    @Test fun differentNumbersAfterTheSameNameStillStop() {
        assertEquals(conflictStop, stop("gate", "North gate 7.", "North gate 9."))
        assertEquals(conflictStop, stop("dose", "Dose: 2 tablets.", "Dose: 4 tablets."))
        assertEquals(conflictStop, stop("gate", "Cedar Ferry: gate 7.", "North gate 9."))
        assertNull(stop("gate", "North gate 7.", "The north gate 7 is closed."))
    }
}
