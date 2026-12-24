package com.mangaai
import android.app.Application
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.*
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

class Studio(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    var library by mutableStateOf(store.all())
    var project by mutableStateOf<Project?>(null)
    var busy by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)

    private fun ai(): AiProvider {
        val key = store.get("key"); require(key.isNotBlank()) { "أضف مفتاح API من الإعدادات" }
        return Gemini(key, store.get("chat", "gemini-flash-latest"), store.get("image", "gemini-3.1-flash-image"))
    }
    fun update(p: Project) { project = p; store.save(p); library = store.all() }

    private fun task(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label; error = null
        viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: java.io.IOException) { error = "تعذر الاتصال. تحقق من الإنترنت ثم أعد المحاولة." }
            catch (e: Exception) { error = e.message }
            busy = null
        }
    }

    fun send(message: String) = task("يكتب…") {
        update(project!!.let { it.copy(chat = it.chat + Msg(true, message)) })
        val plan = withContext(Dispatchers.IO) { ai().plan(project!!) }
        val p = project!!
        val chars = p.characters.associateBy { it.name }.toMutableMap()
        plan.characters.forEach { c -> chars[c.name] = c.copy(ref = chars[c.name]?.takeIf { it.look == c.look }?.ref) }
        val pages = p.pages.toMutableList()
        plan.edits.forEach { if (it.number - 1 in pages.indices) pages[it.number - 1] = it.page.copy(image = null) }
        update(p.copy(title = plan.title?.ifBlank { null } ?: p.title, genre = plan.genre?.ifBlank { null } ?: p.genre,
            description = plan.description?.ifBlank { null } ?: p.description,
            characters = chars.values.toList(), pages = pages + plan.newPages.map { it.copy(image = null) },
            chat = p.chat + Msg(false, plan.reply)))
    }

    private suspend fun generate(prompt: String, refs: List<Pair<String, File>>): String = withContext(Dispatchers.IO) {
        File(store.images, "${UUID.randomUUID()}.png").also { it.writeBytes(ai().image(prompt, refs)) }.path
    }

    private suspend fun draw(index: Int) {
        val refs = project!!.pages[index].characters.mapNotNull { name ->
            var c = project!!.characters.find { it.name == name } ?: return@mapNotNull null
            if (c.ref == null) {
                c = c.copy(ref = generate("Character reference sheet, full body and face, plain background: ${c.look}", emptyList()))
                update(project!!.let { p -> p.copy(characters = p.characters.map { if (it.name == name) c else it }) })
            }
            name to File(c.ref!!)
        }
        val path = generate(project!!.pages[index].scene, refs)
        update(project!!.let { p -> p.copy(pages = p.pages.mapIndexed { i, x -> if (i == index) x.copy(image = path) else x }) })
    }
    fun redraw(i: Int) = task("يرسم الصفحة ${i + 1}…") { draw(i) }
    fun drawMissing() = task("يرسم…") {
        project!!.pages.indices.filter { project!!.pages[it].image == null }.forEach { busy = "يرسم الصفحة ${it + 1}…"; draw(it) }
    }

    fun exportPdf(uri: Uri) = task("يصدّر PDF…") {
        val pages = project!!.pages.filter { it.image != null }
        withContext(Dispatchers.IO) {
            val pdf = PdfDocument()
            pages.forEachIndexed { i, page ->
                val b = render(page)
                val out = pdf.startPage(PdfDocument.PageInfo.Builder(b.width, b.height, i + 1).create())
                out.canvas.drawBitmap(b, 0f, 0f, null); pdf.finishPage(out)
            }
            getApplication<Application>().contentResolver.openOutputStream(uri)!!.use { pdf.writeTo(it) }
            pdf.close()
        }
    }
}

/** الصورة مع فقاعات الحوار العربية فوقها، فلا تغطي الوجوه. */
fun render(page: Page): Bitmap {
    val art = BitmapFactory.decodeFile(page.image)
    val w = 900
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 36f; color = Color.BLACK }
    val texts = page.dialogue.map { StaticLayout.Builder.obtain(it.text, 0, it.text.length, paint, 520)
        .setAlignment(Layout.Alignment.ALIGN_CENTER).build() }
    val top = texts.sumOf { it.height + 110 }
    val artH = art.height * w / art.width
    val result = Bitmap.createBitmap(w, top + artH + 60, Bitmap.Config.ARGB_8888)
    val c = Canvas(result); c.drawColor(Color.WHITE)
    var y = 30f
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
    texts.forEachIndexed { i, t ->
        val x = if (i % 2 == 0) 300f else 40f
        c.drawRoundRect(x, y, x + 560, y + t.height + 70, 70f, 70f, line)
        c.save(); c.translate(x + 20, y + 35); t.draw(c); c.restore()
        y += t.height + 110
    }
    c.drawBitmap(art, null, Rect(0, top, w, top + artH), Paint(Paint.FILTER_BITMAP_FLAG))
    return result
}
