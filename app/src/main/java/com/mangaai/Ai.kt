package com.mangaai
import android.util.Base64
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import java.io.File
import java.net.*

@Serializable data class Edit(val number: Int, val page: Page)
@Serializable data class Plan(val reply: String, val title: String? = null, val genre: String? = null,
    val description: String? = null, val characters: List<Character> = emptyList(),
    val newPages: List<Page> = emptyList(), val edits: List<Edit> = emptyList())

/** نفّذ هذه الواجهة لإضافة مزوّد آخر. */
interface AiProvider {
    fun plan(p: Project): Plan
    fun image(prompt: String, refs: List<Pair<String, File>>): ByteArray
}

class Gemini(private val key: String, private val chatModel: String, private val imageModel: String) : AiProvider {
    private fun call(model: String, body: JsonObject): JsonArray {
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 20000; c.readTimeout = 180000
        c.setRequestProperty("x-goog-api-key", key); c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode !in 200..299) error("خطأ ${c.responseCode}: " + c.errorStream?.bufferedReader()?.readText()?.take(300))
        val root = json.parseToJsonElement(c.inputStream.bufferedReader().readText()).jsonObject
        return root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray
            ?: error("لم يُرجع النموذج نتيجة (قد يكون الطلب محظوراً)")
    }
    private fun text(t: String) = buildJsonObject { put("text", t) }
    private fun body(parts: List<JsonElement>, config: JsonObject) = buildJsonObject {
        putJsonArray("contents") { addJsonObject { put("parts", JsonArray(parts)) } }
        put("generationConfig", config)
    }

    override fun plan(p: Project): Plan {
        val state = json.encodeToString(Project.serializer(), p.copy(chat = p.chat.takeLast(30)))
        val rules = """أنت كاتب ومخرج مانهو. حاور المستخدم بالعربية، واسأل عن التفاصيل الناقصة (البطل، العالم، القوى، الأعداء) قبل الكتابة.
لا تنشئ صفحات إلا عندما يطلب أو يوافق، وبالعدد الذي يحدده. شخصيات أصلية فقط.
أعد JSON فقط: {"reply":"","title":"","genre":"","description":"","characters":[{"name":"","look":""}],
"newPages":[{"chapter":1,"scene":"","characters":[""],"dialogue":[{"speaker":"","text":""}]}],"edits":[{"number":1,"page":{}}]}
look: وصف إنجليزي دقيق وثابت (الوجه، العينان، الشعر، البنية، الملابس، الإكسسوارات). أرسل فقط الشخصيات الجديدة أو المتغيرة.
scene: وصف إنجليزي للمكان والحركة والتعابير وزاوية التصوير. الحوار بالعربية.
edits لتعديل صفحة موجودة (الترقيم من 1) وأرسل الصفحة كاملة.
المشروع الحالي والمحادثة: """
        val parts = call(chatModel, body(listOf(text(rules + state)), buildJsonObject { put("responseMimeType", "application/json") }))
        return json.decodeFromString(parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }.joinToString(""))
    }

    override fun image(prompt: String, refs: List<Pair<String, File>>): ByteArray {
        val parts = mutableListOf<JsonElement>(text(
            "Professional full-color Korean manhwa panel, anime style, fine line art, soft cel shading, painterly natural background. " +
            "No text, letters, bubbles or watermarks. Keep each character identical to their reference.\n$prompt"))
        refs.forEach { (name, file) ->
            parts += text("Reference for $name:")
            parts += buildJsonObject { putJsonObject("inlineData") {
                put("mimeType", "image/png"); put("data", Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)) } }
        }
        val out = call(imageModel, body(parts, buildJsonObject {
            putJsonArray("responseModalities") { add("IMAGE") }
            putJsonObject("imageConfig") { put("aspectRatio", "3:4") }
        }))
        val data = out.firstNotNullOfOrNull { it.jsonObject["inlineData"]?.jsonObject?.get("data") } ?: error("لم تصل صورة")
        return Base64.decode(data.jsonPrimitive.content, Base64.DEFAULT)
    }
}
