package com.harringa.mytime.transfer

import java.io.InputStream

/**
 * Passes on what [input] gives, and notes whether that is [written]: for an export to tell,
 * when it reads its document back, what it wrote itself from what else the document may give.
 */
internal class ReadBack(private val written: ByteArray, private val input: InputStream) :
    InputStream() {

    private var count = 0L
    private var differs = false
    private var ended = false

    override fun read(): Int = input.read().also { byte ->
        if (byte == -1) ended = true else note(byte.toByte())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        input.read(buffer, offset, length).also { read ->
            if (read == -1) ended = true else repeat(read) { note(buffer[offset + it]) }
        }

    private fun note(byte: Byte) {
        if (count < written.size && written[count.toInt()] != byte) {
            differs = true
        }
        count++
    }

    /**
     * Whether all that was read so far is what was written, with nothing missing: it did not
     * end before the whole of [written], though the reader may have stopped before that. More
     * may come after it, such as the end of an older, longer file.
     */
    fun isWhatWasWritten(): Boolean = !differs && !(ended && count < written.size)

    override fun close() = input.close()
}
