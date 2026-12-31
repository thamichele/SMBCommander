// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * NaturalOrderTest.kt - tests of the order of names with numbers
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {

    /* Private: checks that names given in the expected order are put back in it from the opposite one. */
    private fun assertOrder(vararg names: String) =
        assertEquals(names.toList(), names.reversed().sortedWith(NaturalOrder))

    @Test
    fun tenComesAfterNine() {
        assertOrder("1", "2", "9", "10", "11", "20", "100")
        assertOrder("Foto 1.jpg", "Foto 2.jpg", "Foto 10.jpg")
    }

    @Test
    fun zerosInFrontDoNotCount() {
        assertOrder("001", "01", "1", "002", "02", "2", "010", "10")
        // same number: what follows decides, not the zeros
        assertOrder("1 a", "01 b", "001 c")
    }

    @Test
    fun zeroComesBeforeOne() {
        assertOrder("000", "0", "1")
    }

    @Test
    fun everyNumberOfTheNameCounts() {
        assertOrder("S1E2", "S01E10", "S2E1", "S10E1")
    }

    @Test
    fun numbersLongerThanALongAreCompared() {
        assertOrder("99999999999999999998", "99999999999999999999", "100000000000000000000")
    }

    @Test
    fun uppercaseAndLowercaseAreAlike() {
        assertOrder("Amici", "barca", "Casa", "zoo")
        assertOrder("img9", "IMG10", "img11")
    }

    @Test
    fun shorterNameComesFirst() {
        assertOrder("", "a", "a1", "a1b", "ab")
    }

    @Test
    fun orderIsConsistentAcrossMixedNames() {
        val names = listOf("", "0", "00", "1", "01", "1a", "01A", "a", "A", "a1", "a01", "a10", "a-1", "a_1", "é1", "٣", "10", ".x", "1.5", "1.10")
        for (a in names) for (b in names) {
            assertEquals(Integer.signum(NaturalOrder.compare(a, b)), -Integer.signum(NaturalOrder.compare(b, a)))
            assertEquals(a == b, NaturalOrder.compare(a, b) == 0)
            for (c in names) if (NaturalOrder.compare(a, b) < 0 && NaturalOrder.compare(b, c) < 0) {
                assertTrue("$a < $b < $c", NaturalOrder.compare(a, c) < 0)
            }
        }
    }
}
