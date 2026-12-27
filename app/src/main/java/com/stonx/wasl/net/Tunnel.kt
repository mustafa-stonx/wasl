package com.stonx.wasl.net

import computer.iroh.Connection
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketAddress
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Carries the voice and video packets of WebRTC over the direct line.
 * WebRTC believes the other phone is at 127.0.0.1:[port]; what it sends there comes out on the
 * other phone. So WebRTC never needs a STUN or TURN server, and never sees anyone's IP.
 */
class Tunnel(private val conn: Connection, scope: CoroutineScope) {
    private val home = InetAddress.getByName("127.0.0.1")
    private val socket = DatagramSocket(0, home)
    @Volatile private var webrtc: SocketAddress? = null

    val port: Int get() = socket.localPort

    private val outgoing = thread(name = "tunnel-out") {
        val pieces = Pieces()
        val packet = DatagramPacket(ByteArray(4096), 4096)
        val emptyBuffer = conn.datagramSendBufferSpace().toLong()
        while (!socket.isClosed) {
            try {
                packet.length = 4096
                socket.receive(packet)
                if (packet.address != home) continue // WebRTC also tries its other interfaces; one path is enough
                webrtc = packet.socketAddress
                // Late voice is worse than lost voice: never let a queue build up.
                if (emptyBuffer - conn.datagramSendBufferSpace().toLong() > MAX_QUEUE) continue
                val limit = conn.maxDatagramSize()?.toInt() ?: continue
                pieces.split(packet.data.copyOf(packet.length), limit).forEach(conn::sendDatagram)
            } catch (e: Exception) {
                if (conn.closeReason() != null) break
            }
        }
    }

    private val incoming = scope.launch(Dispatchers.IO) {
        val pieces = Pieces()
        while (true) {
            val piece = try { conn.readDatagram() } catch (e: computer.iroh.IrohException) { break }
            val packet = pieces.join(piece) ?: continue
            val to = webrtc ?: continue
            runCatching { socket.send(DatagramPacket(packet, packet.size, to)) }
        }
    }

    fun close() {
        incoming.cancel()
        socket.close()
    }

    private companion object { const val MAX_QUEUE = 48_000L }
}
