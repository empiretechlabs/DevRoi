package com.empiretechlabs.mongopli

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

data class SavedConnection(val id: String, val name: String, val uri: String)

private val Context.dataStore by preferencesDataStore("mongopli")

class ConnectionStore(private val context: Context) {
    private val key = stringPreferencesKey("connections")

    val connections: Flow<List<SavedConnection>> = context.dataStore.data.map { prefs ->
        parse(prefs[key].orEmpty())
    }

    suspend fun save(name: String, uri: String) {
        val id = System.currentTimeMillis().toString(36)
        val label = name.trim().ifEmpty { hostLabel(uri) }
        context.dataStore.edit { prefs ->
            val list = parse(prefs[key].orEmpty()).toMutableList()
            list.removeAll { it.uri == uri.trim() }
            list.add(0, SavedConnection(id, label, uri.trim()))
            prefs[key] = write(list)
        }
    }

    suspend fun forget(id: String) {
        context.dataStore.edit { prefs ->
            prefs[key] = write(parse(prefs[key].orEmpty()).filterNot { it.id == id })
        }
    }

    private fun hostLabel(uri: String): String = try {
        val after = uri.substringAfter("://").substringBefore("/").substringBefore("@").let { auth ->
            if ("@" in uri.substringAfter("://").substringBefore("/")) {
                uri.substringAfter("://").substringAfter("@").substringBefore("/")
            } else auth
        }
        after.substringBefore(",").substringBefore(":").ifEmpty { "MongoDB" }
    } catch (_: Exception) {
        "MongoDB"
    }

    private fun parse(raw: String): List<SavedConnection> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SavedConnection(o.getString("id"), o.getString("name"), o.getString("uri"))
            }
        }.getOrDefault(emptyList())
    }

    private fun write(list: List<SavedConnection>): String {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().put("id", c.id).put("name", c.name).put("uri", c.uri))
        }
        return arr.toString()
    }
}
