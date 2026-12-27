package com.stonx.wasl.call

import android.content.Context
import android.util.Log
import com.stonx.wasl.data.Friend
import com.stonx.wasl.data.LastCall
import com.stonx.wasl.data.Store
import com.stonx.wasl.net.Tunnel
import com.stonx.wasl.net.Wire
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.PeerConnection.PeerConnectionState

enum class Phase { DIALING, RINGING, CONNECTING, TALKING, ENDED }
enum class End { HUNG_UP, NO_ANSWER, BUSY, DECLINED, UNREACHABLE, NOT_FRIENDS, LOST, FAILED }

data class Call(
    val friendId: String,
    val name: String,
    val incoming: Boolean,
    val video: Boolean,
    val phase: Phase,
    val micOn: Boolean = true,
    val camOn: Boolean = false,
    val frontCamera: Boolean = true,
    val friendCamOn: Boolean = false,
    /** Sound and picture stopped for a moment; the line is being repaired. */
    val shaky: Boolean = false,
    val talkingSince: Long = 0,
    /** null until known; false means through an encrypted relay. */
    val direct: Boolean? = null,
    val delayMs: Int = 0,
    val end: End? = null,
) {
    val ringingHere get() = incoming && phase == Phase.RINGING
    val live get() = phase == Phase.CONNECTING || phase == Phase.TALKING
}

/** One call at a time, from the first ring to the end. [scope] must be the main thread. */
class Calls(
    private val ctx: Context,
    private val store: Store,
    private val scope: CoroutineScope,
    private val myId: () -> String,
    private val dial: suspend (Friend) -> Wire,
    private val introduce: JSONObject.(Friend) -> Unit,
) {
    private val _call = MutableStateFlow<Call?>(null)
    val call: StateFlow<Call?> = _call

    private class Session(val friend: Friend) {
        var job: Job? = null
        var wire: Wire? = null
        var offer: String? = null
        var media: Media? = null
        var tunnel: Tunnel? = null
        var deadline: Job? = null
        var watch: Job? = null
    }

    private var session: Session? = null
    val media: Media? get() = session?.media

    private fun update(s: Session, how: (Call) -> Call) { if (session === s) _call.value = _call.value?.let(how) }

    // ---- what the user does ----

    fun start(friend: Friend, video: Boolean) {
        if (session != null) return
        val s = begin(friend, Call(friend.id, friend.name, incoming = false, video = video, phase = Phase.DIALING))
        s.job = scope.launch {
            guard(s) {
                val wire = try {
                    dial(friend)
                } catch (e: Exception) {
                    if (e is CancellationException && e !is TimeoutCancellationException) throw e
                    Log.i(TAG, "cannot reach friend: ${e.message}")
                    return@guard finish(s, End.UNREACHABLE)
                }
                s.wire = wire
                val offer = openMedia(s, wire).offer()
                wire.send("call") { introduce(friend); put("video", video); put("sdp", offer) }
                if (video) setCamera(true)
                expire(s, RING_MS, End.NO_ANSWER)
                listen(s, wire)
            }
        }
    }

    fun accept() {
        val s = session ?: return
        val wire = s.wire ?: return
        if (_call.value?.ringingHere != true) return
        update(s) { it.copy(phase = Phase.CONNECTING) }
        expire(s, CONNECT_MS, End.FAILED)
        s.job = scope.launch {
            guard(s) {
                val media = openMedia(s, wire)
                val answer = media.answer(s.offer!!, s.tunnel!!.port)
                wire.send("accept") { put("sdp", answer) }
                // The friend may have switched the camera on before we picked up; say what ours does.
                if (_call.value?.camOn == true) media.camera(true)
                wire.send("cam") { put("on", _call.value?.camOn == true) }
            }
        }
    }

    fun hangUp() {
        val s = session ?: return
        val declined = _call.value?.ringingHere == true
        finish(s, if (declined) End.DECLINED else End.HUNG_UP, tell = if (declined) "reject" else "bye")
    }

    fun setMicrophone(on: Boolean) {
        val s = session ?: return
        s.media?.microphone(on)
        update(s) { it.copy(micOn = on) }
    }

    fun setCamera(on: Boolean) {
        val s = session ?: return
        s.media?.camera(on)
        update(s) { it.copy(camOn = on) }
        scope.launch { runCatching { s.wire?.send("cam") { put("on", on) } } }
    }

    fun switchCamera() {
        val s = session ?: return
        s.media?.switchCamera { front -> scope.launch { update(s) { it.copy(frontCamera = front) } } }
    }

    // ---- what the friend does ----

    /** Returns when the call is over. */
    suspend fun incoming(friend: Friend, wire: Wire, first: JSONObject) {
        val current = _call.value
        var pickUp = false
        if (session != null) {
            val crossed = current?.friendId == friend.id && !current.incoming && !current.live
            if (!crossed) { wire.send("busy"); withTimeoutOrNull(GOODBYE_MS) { wire.conn.closed() }; return }
            // We called each other at the same moment. The smaller key is the caller, on both phones.
            if (myId() < friend.id) { wire.conn.closed(); return }
            drop(session!!)
            pickUp = true
        }
        val s = begin(friend, Call(friend.id, friend.name, incoming = true, video = first.optBoolean("video"), phase = Phase.RINGING))
        s.wire = wire
        s.offer = first.getString("sdp")
        expire(s, RING_MS + 5_000, End.NO_ANSWER)
        guard(s) {
            wire.send("ring")
            if (pickUp) accept()
            listen(s, wire)
        }
    }

    private suspend fun listen(s: Session, wire: Wire) {
        while (session === s) {
            val message = try {
                wire.receive()
            } catch (e: computer.iroh.IrohException) {
                val reason = wire.conn.closeReason().orEmpty()
                Log.i(TAG, "line closed: $reason")
                val broken = reason.contains("timed out") || reason.contains("reset")
                return finish(s, if (broken) End.LOST else End.HUNG_UP)
            }
            when (message.getString("t")) {
                "ring" -> update(s) { if (it.phase == Phase.DIALING) it.copy(phase = Phase.RINGING) else it }
                "accept" -> {
                    if (_call.value?.let { it.incoming || it.live } != false) continue
                    update(s) { it.copy(phase = Phase.CONNECTING) }
                    expire(s, CONNECT_MS, End.FAILED)
                    s.media!!.answered(message.getString("sdp"), s.tunnel!!.port)
                }
                "again" -> {
                    val answer = s.media!!.answer(message.getString("sdp"), s.tunnel!!.port)
                    wire.send("again-ok") { put("sdp", answer) }
                }
                "again-ok" -> s.media!!.answered(message.getString("sdp"), s.tunnel!!.port)
                "cam" -> update(s) { it.copy(friendCamOn = message.optBoolean("on")) }
                "busy" -> return finish(s, End.BUSY)
                "reject" -> return finish(s, End.DECLINED)
                "no" -> return finish(s, End.NOT_FRIENDS)
                "bye" -> return finish(s, End.HUNG_UP)
            }
        }
    }

    // ---- the machinery ----

    private fun begin(friend: Friend, call: Call) = Session(friend).also { session = it; _call.value = call }

    private suspend fun guard(s: Session, work: suspend () -> Unit) {
        try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.w(TAG, "call failed", e)
            finish(s, End.FAILED, tell = "bye")
        }
    }

    private fun openMedia(s: Session, wire: Wire): Media {
        val media = Media(ctx) { state -> scope.launch { mediaState(s, state) } }
        s.media = media
        s.tunnel = Tunnel(wire.conn, scope)
        _call.value?.let { media.microphone(it.micOn) }
        return media
    }

    private suspend fun mediaState(s: Session, state: PeerConnectionState) {
        if (session !== s) return
        when (state) {
            PeerConnectionState.CONNECTED -> {
                s.deadline?.cancel()
                update(s) {
                    it.copy(phase = Phase.TALKING, shaky = false, talkingSince = if (it.talkingSince == 0L) System.currentTimeMillis() else it.talkingSince)
                }
                if (s.watch == null) s.watch = scope.launch { watchPath(s) }
            }
            PeerConnectionState.DISCONNECTED -> {
                update(s) { it.copy(shaky = true) }
                expire(s, REPAIR_MS, End.LOST)
            }
            // The path changed for too long. The line itself may be back already: agree again over it.
            PeerConnectionState.FAILED -> if (_call.value?.incoming == false) guard(s) {
                val offer = s.media!!.offer(restart = true)
                s.wire!!.send("again") { put("sdp", offer) }
            }
            else -> Unit
        }
    }

    private suspend fun watchPath(s: Session) {
        var fitted: Boolean? = null
        while (session === s) {
            s.wire?.conn?.paths()?.find { it.isSelected }?.let { path ->
                update(s) { it.copy(direct = path.isIp, delayMs = path.rttMs.toInt()) }
                if (fitted != path.isIp) { fitted = path.isIp; s.media?.fitTo(path.isIp) }
            }
            delay(2_000)
        }
    }

    private fun expire(s: Session, after: Long, why: End) {
        s.deadline?.cancel()
        s.deadline = scope.launch { delay(after); finish(s, why, tell = "bye") }
    }

    /** Lets go of everything the session holds, without a word on the screen. */
    private fun drop(s: Session, tell: String? = null) {
        session = null
        s.watch?.cancel()
        s.tunnel?.close()
        s.media?.close()
        scope.launch {
            if (tell != null) withTimeoutOrNull(GOODBYE_MS) { runCatching { s.wire?.send(tell) }; s.wire?.conn?.closed() }
            s.wire?.close()
            s.job?.cancel()
        }
        s.deadline?.cancel()
    }

    private fun finish(s: Session, why: End, tell: String? = null) {
        if (session !== s) return
        val last = _call.value!!
        val answered = last.live
        store.change(s.friend.id) {
            it.copy(lastCallAt = System.currentTimeMillis(), lastCall = when {
                !last.incoming -> LastCall.OUT
                answered || why == End.DECLINED -> LastCall.IN
                else -> LastCall.MISSED
            })
        }
        val ended = last.copy(phase = Phase.ENDED, end = why, camOn = false, friendCamOn = false)
        _call.value = ended
        drop(s, tell)
        scope.launch { delay(SHOW_END_MS); if (_call.value === ended) _call.value = null }
    }

    private companion object {
        const val TAG = "wasl"
        const val RING_MS = 45_000L
        const val CONNECT_MS = 25_000L
        const val REPAIR_MS = 30_000L
        const val GOODBYE_MS = 1_500L
        const val SHOW_END_MS = 2_500L
    }
}
