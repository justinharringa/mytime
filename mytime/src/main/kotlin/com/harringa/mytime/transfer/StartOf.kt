package com.harringa.mytime.transfer

import java.io.InputStream

/**
 * Passes on what [input] gives, and notes whether that is the start of [expected]: for an
 * export to tell, when it reads its document back, a file that is still on its way to where it
 * is kept from one that holds something else.
 */
internal class StartOf(private val expected: ByteArray, private val input: InputStream) :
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
        if (count < expected.size && expected[count.toInt()] != byte) {
            differs = true
        }
        count++
    }

    /**
     * Whether [input] was read to its end, and all it held was the start of [expected] and
     * less than the whole of it. Nothing at all is the start of anything.
     */
    fun wasOnlyTheStart(): Boolean = ended && !differs && count < expected.size

    override fun close() = input.close()
}
