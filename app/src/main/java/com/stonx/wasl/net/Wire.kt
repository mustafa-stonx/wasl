package com.stonx.wasl.net

import computer.iroh.BiStream
import computer.iroh.Connection
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.nio.ByteBuffer

/** Small JSON messages between two phones, over one encrypted stream. */
class Wire(val conn: Connection, stream: BiStream) {
    private val out = stream.send()
    private val input = stream.recv()
    private val lock = Mutex()

    val remoteId: String = conn.remoteId().toString()

    suspend fun send(type: String, fill: JSONObject.() -> Unit = {}) {
        val body = JSONObject().put("t", type).apply(fill).toString().toByteArray()
        lock.withLock { out.writeAll(ByteBuffer.allocate(4 + body.size).putInt(body.size).put(body).array()) }
    }

    /** Throws when the line is closed. */
    suspend fun receive(): JSONObject {
        val size = ByteBuffer.wrap(input.readExact(4u)).int
        require(size in 2..MAX) { "bad message size" }
        return JSONObject(String(input.readExact(size.toUInt())))
    }

    /**
     * Waits for the other phone to close the line. The loop keeps this object in use: a stream that
     * nobody holds is cleaned up by the garbage collector, and the friend would see it as closed.
     */
    suspend fun untilClosed() { while (conn.closeReason() == null) withTimeoutOrNull(5_000) { conn.closed() } }

    fun close() { runCatching { conn.close(0, ByteArray(0)) } }

    private companion object { const val MAX = 128 * 1024 }
}
