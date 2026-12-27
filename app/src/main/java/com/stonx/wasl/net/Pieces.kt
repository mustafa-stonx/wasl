package com.stonx.wasl.net

/**
 * Puts one media packet into one or two datagrams, because a path may carry less than WebRTC sends.
 * First byte: 0 whole, 1 first half, 2 second half. A half also has a packet number.
 */
class Pieces {
    private var next = 0
    private val halves = arrayOfNulls<ByteArray>(256)

    fun split(packet: ByteArray, limit: Int): List<ByteArray> {
        if (packet.size + 1 <= limit) return listOf(byteArrayOf(WHOLE) + packet)
        val middle = (packet.size + 1) / 2
        if (middle + 2 > limit) return emptyList()
        val number = next.toByte()
        next = (next + 1) and 0xff
        return listOf(
            byteArrayOf(FIRST, number) + packet.copyOfRange(0, middle),
            byteArrayOf(SECOND, number) + packet.copyOfRange(middle, packet.size),
        )
    }

    /** The packet, once it is complete. Halves may arrive in either order. */
    fun join(piece: ByteArray): ByteArray? {
        if (piece.size < 3) return null
        if (piece[0] == WHOLE) return piece.copyOfRange(1, piece.size)
        if (piece[0] != FIRST && piece[0] != SECOND) return null
        val slot = piece[1].toInt() and 0xff
        val other = halves[slot]
        if (other == null || other[0] == piece[0]) { halves[slot] = piece; return null }
        halves[slot] = null
        val (a, b) = if (piece[0] == FIRST) piece to other else other to piece
        return a.copyOfRange(2, a.size) + b.copyOfRange(2, b.size)
    }

    private companion object { const val WHOLE: Byte = 0; const val FIRST: Byte = 1; const val SECOND: Byte = 2 }
}
