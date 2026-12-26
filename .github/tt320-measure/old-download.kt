package ca.traintimes.shared.schedule

import okio.FileSystem
import okio.Path.Companion.toPath

/** main's store: the zip's bytes, as the app's download returned them. */
internal fun DOWNLOAD(zip: String): suspend () -> ByteArray = { FileSystem.SYSTEM.read(zip.toPath()) { readByteArray() } }
internal val FAIL: suspend () -> ByteArray = { error("No download") }
