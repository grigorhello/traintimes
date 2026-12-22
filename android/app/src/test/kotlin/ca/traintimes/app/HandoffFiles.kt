package ca.traintimes.app

import java.io.File

/**
 * The iPhone's files the Android tests read where they are (TT-298), so both apps are tested against one copy: the
 * repo root comes from the build (`traintimes.repo`).
 */
object HandoffFiles {
    val repo = File(checkNotNull(System.getProperty("traintimes.repo")) { "Run the tests through Gradle." })
    val colors = File(repo, "Resources/Colors.xcassets")
    val designTokens = File(repo, "Shared/DesignTokens.swift")
    val fixtures = File(repo, "design/handoff/Fixtures.json")
    val gtfsSample = File(repo, "Tests/UnitTests/Core/GTFS/go-gtfs-sample.zip")

    /** A GTFS-realtime sample by name, "tripupdates-0700.pb". */
    fun realtime(name: String) = File(repo, "Tests/UnitTests/Core/Realtime/$name")
}
