package com.mangaai
import android.content.Context
import androidx.security.crypto.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable data class Character(val name: String, val look: String, val ref: String? = null)
@Serializable data class Line(val speaker: String = "", val text: String)
@Serializable data class Page(val chapter: Int = 1, val scene: String, val characters: List<String> = emptyList(),
    val dialogue: List<Line> = emptyList(), val image: String? = null)
@Serializable data class Msg(val user: Boolean, val text: String)
@Serializable data class Project(val id: String = UUID.randomUUID().toString(), val title: String = "مانهو جديدة",
    val genre: String = "", val description: String = "", val characters: List<Character> = emptyList(),
    val pages: List<Page> = emptyList(), val chat: List<Msg> = emptyList())

val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

class Store(context: Context) {
    val images = File(context.filesDir, "images").apply { mkdirs() }
    private val dir = File(context.filesDir, "projects").apply { mkdirs() }
    private val prefs = EncryptedSharedPreferences.create(context, "secure",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    fun get(k: String, default: String = "") = prefs.getString(k, default)!!
    fun set(k: String, v: String) = prefs.edit().putString(k, v.trim()).apply()
    fun all() = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        .mapNotNull { runCatching { json.decodeFromString<Project>(it.readText()) }.getOrNull() }
    fun save(p: Project) {
        val tmp = File(dir, "${p.id}.tmp"); tmp.writeText(json.encodeToString(p)); tmp.renameTo(File(dir, p.id))
    }
}
