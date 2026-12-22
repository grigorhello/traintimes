package ca.traintimes.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class SharedModuleTest {
    @Test
    fun listsItsPackages() {
        assertEquals(listOf("models", "schedule", "realtime", "rules", "formatter"), SharedModule.packages)
    }
}
