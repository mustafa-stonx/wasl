package com.stonx.wasl.net

import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointId
import computer.iroh.EndpointOptions
import computer.iroh.presetN0
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Where a friend was last reachable. Only a hint: the key is what identifies them. */
data class Whereabouts(val relay: String?, val direct: List<String>)

/**
 * This phone on the network. A phone's address is its public key; iroh finds the other phone,
 * opens a direct path through both routers, and moves between Wi-Fi and mobile data by itself.
 */
class Node private constructor(private val endpoint: Endpoint) {
    val id: String = endpoint.id().toString()

    fun whereabouts(): Whereabouts = endpoint.addr().let { Whereabouts(it.relayUrl(), it.directAddresses()) }

    fun isOnline() = endpoint.homeRelayStatus().any { it.isConnected }

    /** Android does not tell native code about network changes. */
    suspend fun networkChanged() = endpoint.networkChange()

    suspend fun call(id: String, hint: Whereabouts): Wire = withTimeout(CONNECT_MS) {
        val conn = endpoint.connect(EndpointAddr(EndpointId.fromString(id), hint.relay, hint.direct), ALPN)
        Wire(conn, conn.openBi())
    }

    /** Runs until the node is closed. Every connection gets its own coroutine. */
    suspend fun acceptAll(scope: CoroutineScope, handle: suspend (Wire) -> Unit) {
        while (true) {
            val incoming = endpoint.acceptNext() ?: return
            scope.launch {
                var conn: Connection? = null
                try {
                    val wire = withTimeout(CONNECT_MS) {
                        val c = incoming.accept().connect().also { conn = it }
                        Wire(c, c.acceptBi())
                    }
                    handle(wire)
                } catch (e: Exception) {
                    android.util.Log.i("wasl", "incoming line dropped: ${e.message}")
                } finally {
                    runCatching { conn?.close(0, ByteArray(0)) }
                }
            }
        }
    }

    suspend fun close() = endpoint.shutdown()

    companion object {
        private val ALPN = "wasl/1".toByteArray()
        private const val CONNECT_MS = 20_000L

        suspend fun open(secret: ByteArray) =
            Node(Endpoint.bind(EndpointOptions(preset = presetN0(), secretKey = secret, alpns = listOf(ALPN))))
    }
}
