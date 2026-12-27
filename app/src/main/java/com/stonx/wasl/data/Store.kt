package com.stonx.wasl.data

import android.content.Context
import com.stonx.wasl.net.Invite
import com.stonx.wasl.net.Whereabouts
import com.stonx.wasl.net.cleanName
import com.stonx.wasl.net.hex
import com.stonx.wasl.net.hexBytes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

enum class LastCall { NONE, OUT, IN, MISSED }

data class Friend(
    val id: String,
    val name: String,
    /** Their invite secret; kept until their phone has let us in. */
    val token: String? = null,
    val at: Whereabouts = Whereabouts(null, emptyList()),
    val lastCall: LastCall = LastCall.NONE,
    val lastCallAt: Long = 0,
) {
    val waiting get() = token != null
}

/** Everything the app remembers, on this phone only. */
class Store(ctx: Context, file: String = "wasl") {
    private val prefs = ctx.getSharedPreferences(file, Context.MODE_PRIVATE)

    val secret: ByteArray = (prefs.getString("secret", null) ?: random(32).also { prefs.edit().putString("secret", it).commit() }).hexBytes()

    private val _name = MutableStateFlow(prefs.getString("name", "")!!)
    val name: StateFlow<String> = _name
    fun rename(name: String) { _name.value = cleanName(name); prefs.edit().putString("name", _name.value).apply() }

    private val _token = MutableStateFlow(prefs.getString("token", null) ?: newToken())
    val token: StateFlow<String> = _token
    private fun newToken() = random(8).also { prefs.edit().putString("token", it).apply() }

    private val _friends = MutableStateFlow(load())
    val friends: StateFlow<List<Friend>> = _friends

    fun friend(id: String) = _friends.value.find { it.id == id }

    fun add(invite: Invite) = put(Friend(invite.id, invite.name, invite.token, Whereabouts(invite.relay, emptyList())).let { new -> friend(new.id)?.copy(token = new.token) ?: new })

    @Synchronized fun put(friend: Friend) {
        val known = _friends.value.any { it.id == friend.id }
        save(if (known) _friends.value.map { if (it.id == friend.id) friend else it } else _friends.value + friend)
    }

    @Synchronized fun change(id: String, how: (Friend) -> Friend) { friend(id)?.let { put(how(it)) } }

    /** Old invites stop working too, otherwise the removed friend could walk back in. */
    @Synchronized fun remove(id: String) {
        save(_friends.value.filterNot { it.id == id })
        _token.value = newToken()
    }

    /** Is this caller a friend, or someone holding my invite? The id is already proven by the connection. */
    fun letIn(id: String, token: String?, name: String): Boolean {
        val known = friend(id)
        if (known != null) { if (known.name != name) change(id) { it.copy(name = name) }; return true }
        if (token == null || !MessageDigest.isEqual(token.toByteArray(), _token.value.toByteArray())) return false
        put(Friend(id, name))
        return true
    }

    private fun save(list: List<Friend>) {
        _friends.value = list
        val json = JSONArray(list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("token", it.token).put("relay", it.at.relay)
                .put("direct", JSONArray(it.at.direct)).put("call", it.lastCall.name).put("callAt", it.lastCallAt)
        })
        prefs.edit().putString("friends", json.toString()).apply()
    }

    private fun load(): List<Friend> = runCatching {
        val json = JSONArray(prefs.getString("friends", "[]"))
        (0 until json.length()).map { i ->
            val o = json.getJSONObject(i)
            Friend(
                o.getString("id"), o.getString("name"), o.text("token"), o.whereabouts(),
                LastCall.valueOf(o.getString("call")), o.getLong("callAt"),
            )
        }
    }.getOrDefault(emptyList())

    private fun random(bytes: Int) = ByteArray(bytes).also { SecureRandom().nextBytes(it) }.hex()
}

fun JSONObject.text(key: String): String? = if (isNull(key)) null else getString(key)

fun JSONObject.whereabouts(): Whereabouts {
    val direct = optJSONArray("direct") ?: JSONArray()
    return Whereabouts(text("relay"), (0 until minOf(direct.length(), 12)).map { direct.getString(it) })
}
