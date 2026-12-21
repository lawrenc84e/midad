package com.midad.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private const val PREFS = "midad_local"
private const val STYLE = "style"
private const val MESSAGES = "messages"

private val Ink = Color(0xFF20232B)
private val Paper = Color(0xFFF5F1E9)
private val Muted = Color(0xFF77736D)
private val Accent = Color(0xFF9B6B4A)
private val CardColor = Color(0xFFFFFCF7)

private data class Entry(val id: Long, val text: String, val complete: Boolean = true)

private fun readEntries(context: Context, key: String = STYLE): List<Entry> {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val raw = prefs.getString(key, "[]") ?: "[]"
    val array = JSONArray(raw)
    val entries = (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        Entry(item.optLong("id"), item.optString("text"), item.optBoolean("complete", true))
    }
    if (key != MESSAGES || prefs.getBoolean("messages_split_v1", false)) return entries

    // Split older page-wide captures into individual text entries where possible.
    val migrated = entries.flatMap { entry ->
        val parts = entry.text.split(Regex("\\n{2,}")).map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size <= 1) listOf(entry)
        else parts.mapIndexed { index, part -> Entry(entry.id + index, part, entry.complete) }
    }.distinctBy { it.id }
    writeEntries(context, migrated, MESSAGES)
    prefs.edit().putBoolean("messages_split_v1", true).apply()
    return migrated
}

private fun writeEntries(context: Context, entries: List<Entry>, key: String = STYLE) {
    val array = JSONArray()
    entries.forEach {
        array.put(JSONObject().put("id", it.id).put("text", it.text).put("complete", it.complete))
    }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        .putString(key, array.toString()).apply()
}


private fun xmlEscape(value: String): String = value
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&apos;")

private fun writePlainArchive(uri: Uri, content: String, context: Context) {
    try {
        context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(content) }
            ?: throw IllegalStateException("تعذر فتح الملف")
        Toast.makeText(context, "تم حفظ الأرشيف النصي", Toast.LENGTH_LONG).show()
    } catch (error: Exception) {
        Toast.makeText(context, "تعذر حفظ الملف: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
    }
}

private fun writeWordArchive(uri: Uri, content: String, context: Context) {
    try {
        val paragraphs = content.split("\n").joinToString("") { line ->
            if (line.isBlank()) "<w:p/>" else
                "<w:p><w:pPr><w:bidi/><w:jc w:val=\"right\"/></w:pPr><w:r><w:rPr><w:rtl/></w:rPr><w:t xml:space=\"preserve\">${xmlEscape(line)}</w:t></w:r></w:p>"
        }
        context.contentResolver.openOutputStream(uri)?.use { output ->
            ZipOutputStream(output).use { zip ->
                fun part(name: String, value: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(value.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                part("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
                part("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
                part("word/document.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$paragraphs<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr></w:body></w:document>""")
            }
        } ?: throw IllegalStateException("تعذر فتح الملف")
        Toast.makeText(context, "تم حفظ ملف Word", Toast.LENGTH_LONG).show()
    } catch (error: Exception) {
        Toast.makeText(context, "تعذر حفظ ملف Word: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
    }
}


private fun buildBackupJson(entries: List<Entry>): String {
    val array = JSONArray()
    entries.forEach { array.put(JSONObject().put("id", it.id).put("text", it.text).put("complete", it.complete)) }
    return JSONObject().put("format", "midad-style-backup").put("version", 1).put("entries", array).toString(2)
}

private fun restoreBackup(uri: Uri, context: Context): Int {
    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        ?: throw IllegalStateException("تعذر قراءة الملف")
    val restored = if (raw.trimStart().startsWith("{")) {
        val root = JSONObject(raw)
        require(root.optString("format") == "midad-style-backup") { "تنسيق النسخة الاحتياطية غير معروف" }
        val array = root.getJSONArray("entries")
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            Entry(item.optLong("id"), item.optString("text"), item.optBoolean("complete", true))
        }
    } else {
        // Import the plain-text archive exported by earlier Midad releases.
        val body = raw.substringBefore("## تعليمات اعتماد الأسلوب").substringAfter("## النصوص المرجعية الكاملة", "")
        val chunks = Regex("(?m)^### النص\\s+\\d+\\s*$").split(body).drop(1)
        require(chunks.isNotEmpty()) { "لم يُعثر على نصوص أرشيف مِداد داخل الملف" }
        chunks.mapIndexedNotNull { index, chunk ->
            val text = chunk.lineSequence()
                .dropWhile { it.isBlank() || it.startsWith("[تنبيه:") }
                .joinToString("\n").trim()
            if (text.isBlank()) null else Entry(System.currentTimeMillis() + index, text, !chunk.contains("[تنبيه:"))
        }
    }
    val existing = readEntries(context)
    val merged = (restored + existing).distinctBy { it.id }
    writeEntries(context, merged)
    return restored.size
}

private val STYLE_PROMPT = """
أنت مساعد الكتابة الشخصي لصاحب الأرشيف المرفق. اعتبر النصوص التالية مرجعاً أسلوبياً لصوت الكاتب، لا مادةً للتلخيص أو النقد.
استخلص من جميع النصوص بصمته الكتابية: معجمه، إيقاع جمله، طريقة بناء الفكرة والانتقال بين الصور، كثافة الدلالة، الاستعارة والرمز، مقدار الغموض والإيحاء، النبرة الفكرية والعاطفية، الجرأة والجموح، وما يتجنبه من الحشو والتعبير المستهلك.
عندما يرسل لك لاحقاً نصاً ويطلب تعديله أو إعادة صياغته أو كتابة رد أو رسالة أو خاطرة:
1. أعد بناء النص بصوت صاحب الأرشيف، لا بصوتك الافتراضي ولا بأسلوب أدبي عام.
2. حافظ على المعنى والمعلومات والموقف، ولا تخترع أحداثاً أو مشاعر أو تفاصيل.
3. لا تكتفِ باستبدال الكلمات بمرادفات؛ أعد سبك النص وإيقاعه وصوره.
4. لا تنسخ جملاً كاملة من الأرشيف؛ تعلّم الطريقة لا العبارات.
5. احترم تعليماته: إذا طلب الاختصار فاختصر، وإذا طلب الغموض فعمّقه دون شرح، وإذا طلب المباشرة فلا تفرض الإيحاء.
6. أعطه النص وحده، بلا مقدمات أو شروح أو عناوين أو تعداد، إلا إذا طلب خلاف ذلك.
7. اجعل الصياغة أقل حشواً، أوثق سبكاً، أرق إيقاعاً، أغزر دلالة وأقوى أثراً، دون زخرفة متكلفة.
هذه التعليمات مرجع مستمر داخل هذه المحادثة فقط؛ لا تدّعِ ذاكرة دائمة خارجها. انتظر طلب المستخدم التالي ولا تبدأ الكتابة من تلقاء نفسك.
""".trimIndent()

private fun buildStyleExport(entries: List<Entry>): String = buildString {
    appendLine("# أرشيف أسلوبي — مِداد")
    appendLine("عدد النصوص: ${entries.size}")
    appendLine()
    appendLine("## النصوص المرجعية الكاملة")
    entries.forEachIndexed { index, entry ->
        appendLine()
        appendLine("### النص ${index + 1}")
        if (!entry.complete) appendLine("[تنبيه: تعذّر تأكيد اكتمال التقاط الصفحة]")
        appendLine(entry.text)
    }
    appendLine()
    appendLine("## تعليمات اعتماد الأسلوب")
    appendLine(STYLE_PROMPT)
}

class MainActivity : ComponentActivity() {
    private var resumeCounter by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MidadApp(resumeCounter) }
    }

    override fun onResume() {
        super.onResume()
        resumeCounter++
    }
}

@Composable
private fun MidadApp(resumeCounter: Int) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var selected by remember { mutableIntStateOf(0) }
    val archive = remember { mutableStateListOf<Entry>().apply { addAll(readEntries(context)) } }
    val messages = remember { mutableStateListOf<Entry>().apply { addAll(readEntries(context, MESSAGES)) } }
    var selectedMessageIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var replyText by remember { mutableStateOf("") }
    var pendingArchive by remember { mutableStateOf("") }
    val plainFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) writePlainArchive(uri, pendingArchive, context)
    }
    val wordFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) { uri ->
        if (uri != null) writeWordArchive(uri, pendingArchive, context)
    }
    val backupFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) writePlainArchive(uri, pendingArchive, context)
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val count = restoreBackup(uri, context)
                archive.clear()
                archive.addAll(readEntries(context))
                Toast.makeText(context, "استُعيد $count نصاً إلى الأرشيف", Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                Toast.makeText(context, "تعذرت استعادة النسخة: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(resumeCounter) {
        if (resumeCounter > 1) {
            archive.clear()
            archive.addAll(readEntries(context))
            messages.clear()
            messages.addAll(readEntries(context, MESSAGES))
        }
    }

    MaterialTheme(colorScheme = lightColorScheme(
        primary = Accent, onPrimary = Color.White, background = Paper,
        surface = CardColor, onSurface = Ink
    )) {
        val labels = listOf("أسلوبي", "رسائلي", "صياغة", "الإعدادات")
        val icons = listOf(Icons.Rounded.Archive, Icons.Rounded.Chat, Icons.Rounded.Chat, Icons.Rounded.Settings)
        Scaffold(
            containerColor = Paper,
            bottomBar = {
                NavigationBar(containerColor = CardColor) {
                    labels.forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = selected == index,
                            onClick = { selected = index },
                            icon = { Icon(icons[index], contentDescription = label) },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(22.dp))
                Text("مِداد", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("زر واحد يلتقط الصفحة ويحفظها في أرشيفك", fontSize = 12.sp, color = Muted)
                Spacer(Modifier.height(20.dp))
                when (selected) {
                    0 -> StyleScreen(
                        entries = archive,
                        onDelete = { entry ->
                            archive.removeAll { it.id == entry.id }
                            writeEntries(context, archive)
                        },
                        onExport = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "أرشيف أسلوبي — مِداد")
                                putExtra(Intent.EXTRA_TEXT, buildStyleExport(archive.toList()))
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "مشاركة أرشيف أسلوبي"))
                        },
                        onSaveText = {
                            pendingArchive = buildStyleExport(archive.toList())
                            plainFile.launch("أرشيف-أسلوبي-مِداد.txt")
                        },
                        onSaveWord = {
                            pendingArchive = buildStyleExport(archive.toList())
                            wordFile.launch("أرشيف-أسلوبي-مِداد.docx")
                        },
                        onBackup = {
                            pendingArchive = buildBackupJson(archive.toList())
                            backupFile.launch("نسخة-احتياطية-مِداد.json")
                        },
                        onRestore = { importBackup.launch(arrayOf("application/json", "text/*")) }
                    )
                    1 -> MessagesScreen(
                        entries = messages,
                        selectedIds = selectedMessageIds,
                        onSelectionChange = { selectedMessageIds = it },
                        onAddToStyle = {
                            val selected = messages.filter { it.id in selectedMessageIds }
                            if (selected.isNotEmpty()) {
                                val existing = archive.map { it.text }.toSet()
                                val additions = selected.filter { it.text !in existing }
                                    .mapIndexed { index, entry ->
                                        Entry(System.currentTimeMillis() + index, entry.text, entry.complete)
                                    }
                                archive.addAll(0, additions)
                                writeEntries(context, archive)
                                selectedMessageIds = emptySet()
                                Toast.makeText(context, "أُضيفت ${additions.size} رسالة إلى «أسلوبي»", Toast.LENGTH_LONG).show()
                            }
                        },
                        onDelete = { entry ->
                            messages.removeAll { it.id == entry.id }
                            selectedMessageIds = selectedMessageIds - entry.id
                            writeEntries(context, messages, MESSAGES)
                        }
                    )
                    2 -> ReplyScreen(
                        value = replyText,
                        onValueChange = { replyText = it },
                        onShare = { text ->
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(intent, "إرسال النص إلى"))
                        }
                    )
                    else -> SettingsScreen(
                        onOpenAccessibility = {
                            context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    Spacer(Modifier.height(5.dp))
    Text(subtitle, fontSize = 13.sp, color = Muted,
        style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun SurfaceCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CardColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(15.dp), content = content)
    }
}

@Composable
private fun StyleScreen(
    entries: List<Entry>,
    onDelete: (Entry) -> Unit,
    onExport: () -> Unit,
    onSaveText: () -> Unit,
    onSaveWord: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit
) {
    SectionTitle("أرشيف أسلوبك", "كل صفحة تحفظها بنفسك من الزر العائم تظهر هنا.")
    if (entries.isEmpty()) {
        SurfaceCard {
            Text("الأرشيف ينتظر كلماتك", fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text(
                "افتح أي تطبيق أو صفحة، واضغط زر مِداد العائم لالتقاط النص الظاهر وما تحته بالتمرير حتى نهاية الصفحة.",
                color = Muted, fontSize = 13.sp,
                style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) {
                Text("استعادة أرشيف من ملف TXT أو نسخة JSON")
            }
        }
    } else {
        val words = entries.flatMap { entry ->
            Regex("[\\p{L}]{3,}").findAll(entry.text.lowercase()).map { it.value }.toList()
        }
        val frequent = words.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(12)
        val averageLength = entries.sumOf { it.text.length } / entries.size
        SurfaceCard {
            Text("ملامح كتابتك", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(7.dp))
            Text("النصوص: ${entries.size}   •   متوسط الطول: $averageLength حرفاً",
                color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            Text("المفردات الأكثر تكراراً", color = Ink, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(5.dp))
            Text(frequent.joinToString("  ·  ") { "${it.key} (${it.value})" }.ifBlank { "—" },
                color = Accent, fontSize = 13.sp,
                style = androidx.compose.ui.text.TextStyle(lineHeight = 22.sp))
        }
        Spacer(Modifier.height(10.dp))
        SurfaceCard {
            Text("خذ أسلوبك إلى أي ذكاء اصطناعي", fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text(
                "يُصدّر مِداد جميع النصوص المحفوظة، مع تعليمات تفصيلية لاعتماد صوتك في الصياغة.",
                color = Muted, fontSize = 12.sp,
                style = androidx.compose.ui.text.TextStyle(lineHeight = 19.sp)
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Archive, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("مشاركة الأرشيف مع أي تطبيق")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSaveText, modifier = Modifier.fillMaxWidth()) {
                Text("حفظ كملف ملاحظة نصي (.txt)")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSaveWord, modifier = Modifier.fillMaxWidth()) {
                Text("حفظ كملف Word (.docx)")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onBackup, modifier = Modifier.fillMaxWidth()) {
                Text("إنشاء نسخة احتياطية قابلة للاستعادة (.json)")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) {
                Text("استعادة أرشيف من نسخة احتياطية")
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier.heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            items(entries, key = { it.id }) { entry ->
                SurfaceCard {
                    if (!entry.complete) {
                        Text("التقاط غير مكتمل", color = Color(0xFF9A4D36),
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(entry.text, color = Ink, fontSize = 14.sp,
                        style = androidx.compose.ui.text.TextStyle(lineHeight = 22.sp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(onClick = { onDelete(entry) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = Muted)
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun MessagesScreen(
    entries: List<Entry>,
    selectedIds: Set<Long>,
    onSelectionChange: (Set<Long>) -> Unit,
    onAddToStyle: () -> Unit,
    onDelete: (Entry) -> Unit
) {
    SectionTitle("رسائلي", "كل مقطع محفوظ يظهر مستقلاً. حدّد رسائلك أنت ثم أضفها إلى «أسلوبي».")
    if (entries.isEmpty()) {
        SurfaceCard {
            Text("لا توجد رسائل محفوظة بعد", fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text(
                "افتح التطبيق الذي تريد حفظ نصوصه، ثم اضغط زر مِداد العائم. ستظهر المقاطع هنا منفصلة، ويمكنك اختيار رسائلك وإضافتها إلى أرشيف أسلوبك.",
                color = Muted, fontSize = 13.sp,
                style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
            )
        }
    } else {
        Text("${entries.size} رسالة/مقطع محفوظ — المحدد: ${selectedIds.size}", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onAddToStyle,
            enabled = selectedIds.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("إضافة المحدد إلى أسلوبي")
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier.heightIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            items(entries, key = { it.id }) { entry ->
                SurfaceCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(Modifier.weight(1f)) {
                            Checkbox(
                                checked = entry.id in selectedIds,
                                onCheckedChange = { checked ->
                                    onSelectionChange(
                                        if (checked) selectedIds + entry.id else selectedIds - entry.id
                                    )
                                }
                            )
                            Column(Modifier.weight(1f).padding(top = 10.dp)) {
                                Text(
                                    java.text.DateFormat.getDateTimeInstance(
                                        java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT
                                    ).format(java.util.Date(entry.id)),
                                    color = Muted, fontSize = 11.sp
                                )
                                if (!entry.complete) {
                                    Text("التقاط غير مكتمل", color = Color(0xFF9A4D36),
                                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        IconButton(onClick = { onDelete(entry) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = Muted)
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(entry.text, color = Ink, fontSize = 14.sp,
                        style = androidx.compose.ui.text.TextStyle(lineHeight = 22.sp))
                }
            }
        }
    }
}

@Composable
private fun ReplyScreen(
    value: String,
    onValueChange: (String) -> Unit,
    onShare: (String) -> Unit
) {
    SectionTitle("صياغة", "اكتب نصك وأرسله إلى تطبيق الذكاء الاصطناعي الذي تختاره.")
    SurfaceCard {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 360.dp),
            placeholder = { Text("اكتب النص الذي تريد تعديله أو الرد عليه…") },
            shape = RoundedCornerShape(16.dp)
        )
        Spacer(Modifier.height(10.dp))
        Button(onClick = { onShare(value) }, enabled = value.isNotBlank(),
            modifier = Modifier.fillMaxWidth()) {
            Text("مشاركة النص مع الذكاء الاصطناعي")
        }
    }
}

@Composable
private fun SettingsScreen(onOpenAccessibility: () -> Unit) {
    SectionTitle("الإعدادات", "طريقة الالتقاط والصلاحيات.")
    SurfaceCard {
        Text("الزر العائم", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "فعّل خدمة مِداد من إعدادات إمكانية الوصول. سيظهر زر عائم فوق التطبيقات. عند ضغطه فقط يبدأ جمع النص من الصفحة الحالية، ثم يمرّر الصفحة تلقائياً ويحفظ المقاطع النصية كلّاً على حدة في «رسائلي»، لتختار منها رسائلك وتضيفها إلى «أسلوبي».",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
        Spacer(Modifier.height(10.dp))
        Button(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) {
            Text("تفعيل زر مِداد العائم")
        }
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Color(0xFFE8E0D5))
        Spacer(Modifier.height(14.dp))
        Text("حدود الالتقاط", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "يجمع مِداد النصوص التي يتيحها التطبيق لشجرة إمكانية الوصول، وليس الصور أو الفيديو. قد تمنع بعض التطبيقات أو الصفحات قراءة أجزاء من محتواها؛ عند تعذّر التحقق من اكتمال الصفحة سيُعلّم السجل بأنه غير مكتمل.",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Color(0xFFE8E0D5))
        Spacer(Modifier.height(14.dp))
        Text("الخصوصية", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "لا يحفظ مِداد أي صفحة تلقائياً. لا يُضاف شيء إلى أرشيفك إلا بعد ضغطك على الزر العائم. تبقى النصوص على جهازك ما لم تختر تصديرها ومشاركتها.",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
    }
}
