// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * NaturalOrder.kt - alphabetical order of names, with the numbers inside them compared by value
 *
 * The order of every list sorted by name: files, archives, shares and albums. Pure comparison of two strings: it
 * knows nothing of folders, dates or sizes, which the callers put before it.
 *
 * Version: 1.31.3
 */
package io.github.thamichele.smbcommander.core

/** Order of names: "9" before "10", and "1", "01", "001" worth the same; uppercase and lowercase are alike. */
object NaturalOrder : Comparator<String> {

    /**
     * compare() - which of two names comes first
     * @param a a name
     * @param b another name
     *
     * Digits are compared in place, never turned into a number: names can hold more digits than a Long, and a
     * folder of thousands of files makes tens of thousands of comparisons. Names that differ only in the zeros
     * in front of a number or in uppercase fall back to the plain order, so the list is the same every time.
     *
     * Context: pure, no allocation.
     * Return: negative when [a] comes first, positive when [b] does, 0 only for identical names.
     */
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (isDigit(a[i]) && isDigit(b[j])) {
                val endA = digitsEnd(a, i)
                val endB = digitsEnd(b, j)
                val byValue = compareNumbers(a, i, endA, b, j, endB)
                if (byValue != 0) return byValue
                i = endA
                j = endB
            } else {
                val byLetter = a[i++].lowercaseChar().compareTo(b[j++].lowercaseChar())
                if (byLetter != 0) return byLetter
            }
        }
        val byRest = (a.length - i).compareTo(b.length - j)
        return if (byRest != 0) byRest else a.compareTo(b)
    }

    /* Private: compares the digits a[startA, endA) and b[startB, endB) by value; both ranges hold only digits. */
    private fun compareNumbers(a: String, startA: Int, endA: Int, b: String, startB: Int, endB: Int): Int {
        val i = skipZeros(a, startA, endA)
        val j = skipZeros(b, startB, endB)
        // without zeros in front, the number with more digits is the bigger one
        val byLength = (endA - i).compareTo(endB - j)
        if (byLength != 0) return byLength
        for (k in 0 until endA - i) {
            val byDigit = a[i + k].compareTo(b[j + k])
            if (byDigit != 0) return byDigit
        }
        return 0
    }

    private fun skipZeros(s: String, start: Int, end: Int): Int {
        var i = start
        while (i < end && s[i] == '0') i++
        return i
    }

    private fun digitsEnd(s: String, start: Int): Int {
        var i = start
        while (i < s.length && isDigit(s[i])) i++
        return i
    }

    /* Private: only 0-9; Char.isDigit() also takes the digits of other scripts, whose codes do not compare. */
    private fun isDigit(c: Char): Boolean = c in '0'..'9'
}
