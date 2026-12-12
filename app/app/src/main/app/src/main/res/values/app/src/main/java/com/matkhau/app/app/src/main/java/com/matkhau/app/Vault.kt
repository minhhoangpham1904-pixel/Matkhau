package com.matkhau.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Entry(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val username: String,
    val password: String,
    val note: String
)

class Vault(context: Context) {
    private val file = File(context.filesDir, "vault.dat")
    private val tmp = File(context.filesDir, "vault.tmp")
    val entries = mutableListOf<Entry>()

    fun load() {
        entries.clear()
        if (!file.exists()) return
        val json = String(Crypto.decrypt(file.readBytes()), Charsets.UTF_8)
        entries.addAll(fromJson(json))
    }

    private fun save() {
        tmp.writeBytes(Crypto.encrypt(toJson().toByteArray(Charsets.UTF_8)))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    fun upsert(entry: Entry) {
        val i = entries.indexOfFirst { it.id == entry.id }
        if (i >= 0) entries[i] = entry else entries.add(entry)
        save()
    }

    fun delete(id: String) {
        entries.removeAll { it.id == id }
        save()
    }

    fun exportBackup(password: CharArray): ByteArray =
        Crypto.encryptWithPassword(toJson().toByteArray(Charsets.UTF_8), password)

    // Trả về số mục đã nhập. Sai mật khẩu chủ sẽ ném lỗi.
    fun importBackup(data: ByteArray, password: CharArray): Int {
        val json = String(Crypto.decryptWithPassword(data, password), Charsets.UTF_8)
        val list = fromJson(json)
        for (imp in list) {
            val i = entries.indexOfFirst { it.id == imp.id }
            if (i >= 0) entries[i] = imp else entries.add(imp)
        }
        save()
        return list.size
    }

    private fun toJson(): String {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("name", e.name)
                    put("username", e.username)
                    put("password", e.password)
                    put("note", e.note)
                }
            )
        }
        return arr.toString()
    }

    private fun fromJson(json: String): List<Entry> {
        val arr = JSONArray(json)
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Entry(
                o.getString("id"),
                o.getString("name"),
                o.optString("username"),
                o.optString("password"),
                o.optString("note")
            )
        }
    }
}
