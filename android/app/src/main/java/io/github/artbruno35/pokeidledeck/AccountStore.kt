package io.github.artbruno35.pokeidledeck

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Account(
    val id: String,
    var name: String,
    var muted: Boolean = false,
    var enabled: Boolean = true,
) {
    companion object {
        fun create(name: String) = Account(UUID.randomUUID().toString().take(8), name)
    }
}

/** Equivalente ao deck.json da versão Windows, guardado em SharedPreferences. */
class AccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("deck", Context.MODE_PRIVATE)

    fun loadAccounts(): MutableList<Account> {
        val raw = prefs.getString("accounts", null) ?: return mutableListOf()
        return runCatching {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                Account(
                    id = o.getString("id"),
                    name = o.optString("name", "Conta ${i + 1}"),
                    muted = o.optBoolean("muted", false),
                    enabled = o.optBoolean("enabled", true),
                )
            }
        }.getOrElse { mutableListOf() }
    }

    fun saveAccounts(list: List<Account>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("muted", it.muted)
                    .put("enabled", it.enabled)
            )
        }
        prefs.edit { putString("accounts", arr.toString()) }
    }

    var currentId: String?
        get() = prefs.getString("current", null)
        set(v) = prefs.edit { putString("current", v) }

    /** Quantas contas aparecem na tela ao mesmo tempo: 1, 2 ou 4. */
    var perScreen: Int
        get() = prefs.getInt("perScreen", 1)
        set(v) = prefs.edit { putInt("perScreen", v) }

    var ultra: Boolean
        get() = prefs.getBoolean("ultra", false)
        set(v) = prefs.edit { putBoolean("ultra", v) }

    /** Zoom de todas as contas, em %. */
    var zoom: Int
        get() = prefs.getInt("zoom", 100)
        set(v) = prefs.edit { putInt("zoom", v) }

    var keepAlive: Boolean
        get() = prefs.getBoolean("keepAlive", false)
        set(v) = prefs.edit { putBoolean("keepAlive", v) }

    /** Devolve true só na primeira vez que a chave é consultada. */
    fun firstTime(key: String): Boolean {
        if (prefs.getBoolean("seen_$key", false)) return false
        prefs.edit { putBoolean("seen_$key", true) }
        return true
    }
}
