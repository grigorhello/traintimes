// TT-320 measurement: the test JVM's heap from TT_TEST_HEAP, its output shown.
allprojects {
    tasks.withType<Test>().configureEach {
        System.getenv("TT_TEST_HEAP")?.let { maxHeapSize = it }
        testLogging { showStandardStreams = true; events("passed", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT }
        outputs.upToDateWhen { false }
    }
}
