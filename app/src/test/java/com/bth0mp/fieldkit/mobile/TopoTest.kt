package com.bth0mp.fieldkit.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class TopoTest {
    @Test fun allFourModesAndBothTilesFitOnARegularPhone() {
        assertEquals(HomeLayout(4, 2), homeLayout(364f, 1f))
        assertEquals(HomeLayout(4, 2), homeLayout(312f, 1f))
    }

    @Test fun narrowWindowsAndLargerTypeReflowWithoutDroppingControls() {
        assertEquals(HomeLayout(2, 1), homeLayout(272f, 1f))
        assertEquals(HomeLayout(2, 1), homeLayout(364f, 1.35f))
        assertEquals(HomeLayout(2, 1, stackLabels = true), homeLayout(286f, 2f))
    }

    @Test fun aWideWindowCanAccommodateLargerTypeWithoutStacking() {
        assertEquals(HomeLayout(4, 2), homeLayout(648f, 2f))
    }

    @Test fun aNarrowPhoneAtDoubleSizeGivesLongLabelsTheirOwnLine() {
        assertEquals(true, homeLayout(288f, 2f).stackLabels)
        assertEquals(true, homeLayout(350f, 1.75f).stackLabels)
        assertEquals(false, homeLayout(364f, 1.5f).stackLabels)
    }
}
