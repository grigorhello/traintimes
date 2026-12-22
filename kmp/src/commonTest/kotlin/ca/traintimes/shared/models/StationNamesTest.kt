package ca.traintimes.shared.models

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StationNamesTest {
    @Test
    fun matchesTheStartOfAnyWord() {
        assertTrue(StationNames.matches("Oakville GO", "oak"))
        assertTrue(StationNames.matches("Oakville GO", "  OAK ".trim()))
        assertTrue(StationNames.matches("Union Station GO", "sta"))
        assertTrue(StationNames.matches("Durham College Oshawa GO", "osh"))
        assertFalse(StationNames.matches("Oakville GO", "ville"))
        assertFalse(StationNames.matches("Oakville GO", "zzz"))
        assertTrue(StationNames.matches("Oakville GO", ""))
    }

    @Test
    fun foldsAccentsAndHyphens() {
        assertTrue(StationNames.matches("Montréal-Est", "montre"))
        assertTrue(StationNames.matches("Montréal-Est", "est"))
        assertTrue(StationNames.matches("St. Catharines GO", "st. cat"))
    }

    @Test
    fun shortDropsGoAndStation() {
        assertEquals("Oakville", StationNames.short("Oakville GO"))
        assertEquals("Union", StationNames.short("Union Station GO"))
        assertEquals("Hamilton GO Centre", StationNames.short("Hamilton GO Centre"))
    }
}
