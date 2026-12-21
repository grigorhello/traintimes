package ca.traintimes.shared

/**
 * Train Times' shared Kotlin module (D161). The Android app uses it from the start; the iPhone app moves a rule
 * here when that rule next changes, and until then both copies run the same sample files.
 */
object SharedModule {
    /** The module's packages, in the order they fill in (TT-299, then TT-313). */
    val packages: List<String> = listOf("models", "schedule", "realtime", "rules", "formatter")
}
