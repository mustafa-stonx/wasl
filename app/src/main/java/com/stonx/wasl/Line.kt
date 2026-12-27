package com.stonx.wasl

import android.content.Context
import android.util.Log
import com.stonx.wasl.call.Calls
import com.stonx.wasl.data.Friend
import com.stonx.wasl.data.Store
import com.stonx.wasl.data.text
import com.stonx.wasl.data.whereabouts
import com.stonx.wasl.net.Invite
import com.stonx.wasl.net.Node
import com.stonx.wasl.net.Wire
import com.stonx.wasl.net.cleanName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** My phone line: reachable friends, new friends, and calls. [scope] must be the main thread. */
class Line(ctx: Context, val store: Store, private val scope: CoroutineScope) {
    private val node = MutableStateFlow<Node?>(null)

    private val _online = MutableStateFlow(false)
    val online: StateFlow<Boolean> = _online

    /** Friends whose phone answered us in the last round. */
    private val _present = MutableStateFlow<Set<String>>(emptySet())
    val present: StateFlow<Set<String>> = _present

    val calls = Calls(
        ctx, store, scope,
        myId = { node.value?.id.orEmpty() },
        dial = { friend -> ready().call(friend.id, friend.at) },
        introduce = { friend -> introduce(friend) },
    )

    private var opening: Job? = null

    fun open() {
        if (opening != null) return
        opening = scope.launch {
            while (node.value == null) {
                try { node.value = Node.open(store.secret) } catch (e: computer.iroh.IrohException) {
                    Log.w("wasl", "cannot open the line", e)
                    delay(5_000)
                }
            }
            node.value!!.acceptAll(scope, ::answer)
        }
    }

    suspend fun close() { opening?.cancel(); node.value?.close(); node.value = null }

    private suspend fun ready(): Node = withTimeout(10_000) { node.filterNotNull().first() }

    fun invite() = Invite(node.value?.id ?: computer.iroh.SecretKey.fromBytes(store.secret).public().toString(), store.token.value, store.name.value, node.value?.whereabouts()?.relay)

    /** False when the link is not an invite, or is my own. */
    fun addFriend(text: String): Boolean {
        val invite = Invite.parse(text) ?: return false
        if (invite.id == invite().id) return false
        store.add(invite)
        // Their phone may have come online this very minute, so knock a few times.
        scope.launch {
            repeat(8) {
                greet(store.friend(invite.id)?.takeIf { it.waiting } ?: return@launch)
                delay(4_000)
            }
        }
        return true
    }

    fun networkChanged() { scope.launch { node.value?.networkChanged(); delay(3_000); refresh() } }

    fun refresh() { _online.value = node.value?.isOnline() == true }

    /** Woken every few minutes in the background: repair the line and knock for unfinished invites. */
    suspend fun checkUp() {
        val node = node.value ?: return
        if (!node.isOnline()) node.networkChanged()
        store.friends.value.filter { it.waiting }.forEach { greet(it) }
        refresh()
    }

    fun greetAll() { refresh(); store.friends.value.forEach { scope.launch { greet(it) } } }

    private suspend fun greet(friend: Friend) {
        var wire: Wire? = null
        val here = try {
            wire = ready().call(friend.id, friend.at)
            wire.send("hello") { introduce(friend) }
            val reply = withTimeout(10_000) { wire.receive() }
            if (reply.getString("t") == "hi") {
                store.change(friend.id) { it.copy(name = cleanName(reply.getString("name")), at = reply.whereabouts(), token = null) }
                true
            } else false
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            Log.i("wasl", "${friend.name} did not answer: ${e.message}")
            false
        } finally { wire?.close() }
        _present.update { if (here) it + friend.id else it - friend.id }
    }

    private fun JSONObject.introduce(friend: Friend) {
        put("name", store.name.value)
        put("token", friend.token)
        node.value?.whereabouts()?.let { put("relay", it.relay); put("direct", JSONArray(it.direct)) }
    }

    private suspend fun answer(wire: Wire) {
        val first = withTimeout(10_000) { wire.receive() }
        if (!store.letIn(wire.remoteId, first.text("token"), cleanName(first.getString("name")))) {
            wire.send("no")
            withTimeoutOrNull(2_000) { wire.conn.closed() }
            return
        }
        // They hold my invite or know me already, so if I was waiting for them, the wait is over.
        store.change(wire.remoteId) { it.copy(at = first.whereabouts()) }
        _present.update { it + wire.remoteId }
        val friend = store.friend(wire.remoteId)!!
        when (first.getString("t")) {
            "hello" -> { wire.send("hi") { introduce(friend.copy(token = null)) }; withTimeoutOrNull(5_000) { wire.conn.closed() } }
            "call" -> calls.incoming(friend, wire, first)
        }
    }
}
