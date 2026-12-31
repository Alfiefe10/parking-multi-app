package com.alfiefe.parking.data

import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * Lo que ha ido pasando, para entender por qué un aparcamiento salió mal. Se
 * queda en el móvil. Guarda las últimas líneas, no crece sin fin.
 */
class EventLog(private val files: FileSystem, private val file: Path, private val now: () -> String) {

    fun add(text: String) {
        runCatching {
            file.parent?.let(files::createDirectories)
            files.appendingSink(file).buffer().use { it.writeUtf8("${now()} $text\n") }
            if ((files.metadata(file).size ?: 0) > MAX_BYTES) trim()
        }
    }

    fun read(): String = runCatching { files.read(file) { readUtf8() } }.getOrDefault("")

    private fun trim() {
        val kept = read().takeLast(MAX_BYTES / 2).substringAfter('\n')
        files.write(file) { writeUtf8(kept) }
    }

    private companion object {
        const val MAX_BYTES = 1_000_000
    }
}
