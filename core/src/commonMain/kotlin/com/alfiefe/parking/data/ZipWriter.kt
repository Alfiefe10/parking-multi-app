package com.alfiefe.parking.data

import okio.Buffer
import okio.BufferedSink
import okio.ByteString.Companion.encodeUtf8

/**
 * Zip sin comprimir: Okio los lee, pero no los escribe. Basta para la copia,
 * que es casi toda fotos JPEG, ya comprimidas.
 */
internal class ZipWriter(private val sink: BufferedSink) {
    private val directory = Buffer()
    private var offset = 0L
    private var entries = 0

    fun add(name: String, content: ByteArray) {
        val path = name.encodeUtf8()
        val crc = crc32(content)
        val start = offset

        val header = Buffer()
            .writeIntLe(0x04034b50)
            .writeCommon(crc, content.size, path.size)
            .write(path)
        offset += header.size + content.size
        sink.write(header, header.size)
        sink.write(content)

        directory
            .writeIntLe(0x02014b50)
            .writeShortLe(VERSION)
            .writeCommon(crc, content.size, path.size)
            .writeShortLe(0) // comentario
            .writeShortLe(0) // disco
            .writeShortLe(0) // atributos internos
            .writeIntLe(0) // atributos externos
            .writeIntLe(start.toInt())
            .write(path)
        entries++
    }

    fun finish() {
        val size = directory.size
        sink.write(directory, size)
        sink.writeIntLe(0x06054b50)
            .writeShortLe(0)
            .writeShortLe(0)
            .writeShortLe(entries)
            .writeShortLe(entries)
            .writeIntLe(size.toInt())
            .writeIntLe(offset.toInt())
            .writeShortLe(0)
        sink.flush()
    }

    private fun Buffer.writeCommon(crc: Int, size: Int, nameSize: Int): Buffer = this
        .writeShortLe(VERSION)
        .writeShortLe(UTF8_NAMES)
        .writeShortLe(0) // sin comprimir
        .writeShortLe(0) // hora
        .writeShortLe(JANUARY_1980)
        .writeIntLe(crc)
        .writeIntLe(size)
        .writeIntLe(size)
        .writeShortLe(nameSize)
        .writeShortLe(0) // extra

    private companion object {
        const val VERSION = 20
        const val UTF8_NAMES = 0x0800
        const val JANUARY_1980 = 0x21
    }
}

private val crcTable = IntArray(256) { index ->
    var value = index
    repeat(8) { value = if (value and 1 != 0) (value ushr 1) xor 0xEDB88320.toInt() else value ushr 1 }
    value
}

internal fun crc32(bytes: ByteArray): Int {
    var crc = -1
    for (byte in bytes) crc = crcTable[(crc xor byte.toInt()) and 0xFF] xor (crc ushr 8)
    return crc.inv()
}
