package ca.traintimes.shared.schedule

import okio.BufferedSink
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.use

/** The branch's store: the zip streams from the file into the store's sink, as the app's download does. */
internal fun DOWNLOAD(zip: String): suspend (BufferedSink) -> Unit = { sink -> FileSystem.SYSTEM.source(zip.toPath()).use { sink.writeAll(it) } }
internal val FAIL: suspend (BufferedSink) -> Unit = { error("No download") }
