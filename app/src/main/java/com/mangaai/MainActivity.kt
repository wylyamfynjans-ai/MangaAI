package com.mangaai
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.*
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFFB9A2FF), background = Color(0xFF17132A), surface = Color(0xFF221C3B))) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize()) { App(viewModel()) }
                }
            }
        }
    }
}

@Composable fun App(s: Studio) {
    var settings by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    BackHandler(s.project != null || settings) { if (settings) settings = false else s.project = null }
    Column(Modifier.safeDrawingPadding().padding(12.dp)) {
        Row {
            Text(s.project?.title ?: "مكتبة أعمالي", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            TextButton({ settings = !settings }) { Text(if (settings) "رجوع" else "الإعدادات") }
        }
        s.busy?.let { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(it) }
        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val p = s.project
        if (settings) Settings(s)
        else if (p == null) {
            Button({ s.update(Project()); tab = 0 }, enabled = s.busy == null) { Text("إنشاء مانهو جديدة") }
            LazyColumn { items(s.library) { item ->
                Card({ if (s.busy == null) { s.project = item; tab = 0 } }, Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    item.pages.firstNotNullOfOrNull { it.image }?.let { Art(Page(scene = "", image = it), Modifier.fillMaxWidth().height(180.dp), ContentScale.Crop) }
                    Text("${item.title}\n${item.genre}  ${item.description}", Modifier.padding(12.dp))
                }
            } }
        } else {
            TabRow(tab) { listOf("المحادثة", "القراءة", "الشخصيات").forEachIndexed { i, n -> Tab(tab == i, { tab = i }, text = { Text(n) }) } }
            when (tab) { 0 -> Chat(s, p); 1 -> Reader(s, p); else -> LazyColumn { items(p.characters) { c ->
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium); Text(c.look)
                    c.ref?.let { Art(Page(scene = "", image = it), Modifier.fillMaxWidth()) }
                }
            } } }
        }
    }
}

@Composable fun Art(page: Page, modifier: Modifier, scale: ContentScale = ContentScale.FillWidth) {
    val bitmap = remember(page) { runCatching { render(page).asImageBitmap() }.getOrNull() }
    bitmap?.let { Image(it, page.scene, modifier, contentScale = scale) }
}

@Composable fun Chat(s: Studio, p: Project) {
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f), reverseLayout = true) {
            items(p.chat.asReversed()) { m ->
                Card(Modifier.fillMaxWidth().padding(start = if (m.user) 40.dp else 0.dp, end = if (m.user) 0.dp else 40.dp, top = 8.dp)) {
                    Text(m.text, Modifier.padding(12.dp))
                }
            }
        }
        OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), placeholder = { Text("احكِ لي قصتك…") })
        Button({ s.send(input); input = "" }, enabled = input.isNotBlank() && s.busy == null) { Text("إرسال") }
    }
}

@Composable fun Reader(s: Studio, p: Project) {
    val save = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri -> uri?.let { s.exportPdf(it) } }
    var editing by remember { mutableStateOf<Int?>(null) }
    fun pages(list: List<Page>) = s.update(p.copy(pages = list))
    val idle = s.busy == null
    LazyColumn {
        item { Row {
            Button({ s.drawMissing() }, enabled = idle) { Text("ارسم الصفحات") }
            TextButton({ save.launch("${p.title}.pdf") }, enabled = idle) { Text("تصدير PDF") }
        } }
        itemsIndexed(p.pages) { i, page ->
            Text("الفصل ${page.chapter}، صفحة ${i + 1}")
            if (page.image == null) Text(page.dialogue.joinToString("\n") { it.text }) else Art(page, Modifier.fillMaxWidth())
            Row {
                TextButton({ s.redraw(i) }, enabled = idle) { Text("إعادة رسم") }
                TextButton({ editing = i }, enabled = idle) { Text("الحوار") }
                TextButton({ pages(p.pages.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = idle && i > 0) { Text("للأعلى") }
                TextButton({ pages(p.pages.filterIndexed { j, _ -> j != i }) }, enabled = idle) { Text("حذف") }
            }
        }
    }
    editing?.let { i ->
        var text by remember(i) { mutableStateOf(p.pages[i].dialogue.joinToString("\n") { it.text }) }
        AlertDialog({ editing = null }, text = { OutlinedTextField(text, { text = it }, label = { Text("كل سطر فقاعة") }) },
            confirmButton = { TextButton({
                pages(p.pages.mapIndexed { j, x -> if (j == i) x.copy(dialogue = text.lines().filter { it.isNotBlank() }.map { Line(text = it) }) else x })
                editing = null
            }) { Text("حفظ الحوار") } })
    }
}

@Composable fun Settings(s: Studio) {
    var key by remember { mutableStateOf(s.store.get("key")) }
    var chat by remember { mutableStateOf(s.store.get("chat", "gemini-flash-latest")) }
    var image by remember { mutableStateOf(s.store.get("image", "gemini-3.1-flash-image")) }
    var saved by remember { mutableStateOf(false) }
    OutlinedTextField(key, { key = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("مفتاح Gemini API") }, visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(chat, { chat = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("نموذج المحادثة") })
    OutlinedTextField(image, { image = it; saved = false }, Modifier.fillMaxWidth(), label = { Text("نموذج الصور") })
    Button({ s.store.set("key", key); s.store.set("chat", chat); s.store.set("image", image); saved = true }) { Text(if (saved) "تم الحفظ" else "حفظ") }
}
