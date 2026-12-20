package com.midad.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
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
private const val INBOX = "inbox"
private const val STYLE = "style"
private const val DRAFT = "draft"
private const val REPLY_CONTEXT = "reply_context"
private const val REPLY_DRAFT = "reply_draft"

private val Ink = Color(0xFF20232B)
private val Paper = Color(0xFFF5F1E9)
private val Muted = Color(0xFF77736D)
private val Accent = Color(0xFF9B6B4A)
private val CardColor = Color(0xFFFFFCF7)

private data class Entry(val id: Long, val text: String)

private fun readEntries(context: Context, key: String): List<Entry> {
    val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, "[]") ?: "[]"
    val array = JSONArray(raw)
    return (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        Entry(item.optLong("id"), item.optString("text"))
    }
}

private fun writeEntries(context: Context, key: String, entries: List<Entry>) {
    val array = JSONArray()
    entries.forEach { array.put(JSONObject().put("id", it.id).put("text", it.text)) }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, array.toString()).apply()
}

class MainActivity : ComponentActivity() {
    private var sharedText by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sharedText = extractSharedText(intent)
        setContent { MidadApp(sharedText) { sharedText = null } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedText = extractSharedText(intent)
    }

    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEND) return null
        return intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }
}

@Composable
private fun MidadApp(sharedText: String?, onSharedTextConsumed: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var selected by remember { mutableIntStateOf(0) }
    val inbox = remember { mutableStateListOf<Entry>().apply { addAll(readEntries(context, INBOX)) } }
    val archive = remember { mutableStateListOf<Entry>().apply { addAll(readEntries(context, STYLE)) } }
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var generalDraft by remember { mutableStateOf(prefs.getString(DRAFT, "") ?: "") }
    var replyContext by remember { mutableStateOf(prefs.getString(REPLY_CONTEXT, "") ?: "") }
    var replyDraft by remember { mutableStateOf(prefs.getString(REPLY_DRAFT, "") ?: "") }

    LaunchedEffect(sharedText) {
        val text = sharedText?.trim()
        if (!text.isNullOrEmpty()) {
            inbox.add(0, Entry(System.currentTimeMillis(), text))
            writeEntries(context, INBOX, inbox)
            selected = 0
            onSharedTextConsumed()
        }
    }

    MaterialTheme(colorScheme = lightColorScheme(
        primary = Accent, onPrimary = Color.White, background = Paper,
        surface = CardColor, onSurface = Ink
    )) {
        val labels = listOf("الوارد", "أسلوبي", "صياغة", "مسودات", "الإعدادات")
        val icons = listOf(
            Icons.Rounded.AutoAwesome, Icons.Rounded.Archive, Icons.Rounded.Chat,
            Icons.Rounded.EditNote, Icons.Rounded.Settings
        )
        Scaffold(
            containerColor = Paper,
            bottomBar = {
                NavigationBar(containerColor = CardColor) {
                    labels.forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = selected == index,
                            onClick = { selected = index },
                            icon = { Icon(icons[index], contentDescription = label) },
                            label = { Text(label, fontSize = 10.sp) }
                        )
                    }
                }
            }
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(22.dp))
                Text("مِداد", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("مساحة تحفظ صوتك، لا رسائلك فحسب", fontSize = 12.sp, color = Muted)
                Spacer(Modifier.height(20.dp))
                when (selected) {
                    0 -> InboxScreen(
                        entries = inbox,
                        archiveCount = archive.size,
                        onDelete = { entry ->
                            inbox.removeAll { it.id == entry.id }
                            writeEntries(context, INBOX, inbox)
                        },
                        onConfirm = { entry ->
                            if (archive.none { it.id == entry.id }) archive.add(0, entry)
                            inbox.removeAll { it.id == entry.id }
                            writeEntries(context, STYLE, archive)
                            writeEntries(context, INBOX, inbox)
                        },
                        onReply = { entry ->
                            replyContext = entry.text
                            prefs.edit().putString(REPLY_CONTEXT, replyContext).apply()
                            selected = 2
                        }
                    )
                    1 -> StyleScreen(archive) { entry ->
                        archive.removeAll { it.id == entry.id }
                        writeEntries(context, STYLE, archive)
                    }
                    2 -> ReplyScreen(
                        incoming = replyContext,
                        samples = archive,
                        value = replyDraft,
                        onValueChange = {
                            replyDraft = it
                            prefs.edit().putString(REPLY_DRAFT, it).apply()
                        },
                        onSendPrompt = {
                            val examples = archive.take(8).joinToString("\n\n") { it.text }
                            val prompt = buildString {
                                append("اكتب رداً على الرسالة الواردة التالية، مستلهماً أسلوبي من عينات كتاباتي المؤكدة دون نسخها حرفياً. ")
                                append("اكتب بالعربية الأدبية المكثفة، بإيقاع قوي وعمق وغموض غير متكلف، وتجنب الشرح والحشو والعناوين.\n\n")
                                append("عينات من كتاباتي:\n")
                                append(if (examples.isBlank()) "لا توجد عينات بعد." else examples)
                                append("\n\nالرسالة الواردة:\n")
                                append(replyContext)
                            }
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, prompt)
                            }
                            context.startActivity(Intent.createChooser(send, "إرسال إلى مساعد ذكي"))
                        }
                    )
                    3 -> DraftScreen(generalDraft) {
                        generalDraft = it
                        prefs.edit().putString(DRAFT, it).apply()
                    }
                    else -> SettingsScreen(onOpenAccessibility = {\n                        context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))\n                    })
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    Spacer(Modifier.height(5.dp))
    Text(subtitle, fontSize = 13.sp, color = Muted, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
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
private fun InboxScreen(
    entries: List<Entry>,
    archiveCount: Int,
    onDelete: (Entry) -> Unit,
    onConfirm: (Entry) -> Unit,
    onReply: (Entry) -> Unit
) {
    SectionTitle("الوارد", "شارك نصاً من Slowly مع مِداد ليُحفظ على جهازك.")
    SurfaceCard {
        Text("استيراد رسالة", fontWeight = FontWeight.SemiBold, color = Ink)
        Spacer(Modifier.height(5.dp))
        Text(
            "افتح الرسالة في Slowly، اختر مشاركة، ثم اختر مِداد. تبقى الرسائل الواردة منفصلة عن أرشيف كتاباتك.",
            color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
        Spacer(Modifier.height(8.dp))
        Text("الوارد: ${entries.size}   •   أرشيفك: $archiveCount", color = Accent, fontSize = 12.sp)
    }
    Spacer(Modifier.height(12.dp))
    if (entries.isEmpty()) {
        SurfaceCard { Text("لا توجد رسائل بعد.", color = Muted) }
    } else {
        LazyColumn(
            modifier = Modifier.heightIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            items(entries, key = { it.id }) { entry ->
                SurfaceCard {
                    Text(entry.text, color = Ink, fontSize = 14.sp,
                        style = androidx.compose.ui.text.TextStyle(lineHeight = 22.sp))
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(onClick = { onReply(entry) }) { Text("صياغة رد") }
                        TextButton(onClick = { onConfirm(entry) }) { Text("هذا من كتابتي") }
                        Spacer(Modifier.weight(1f))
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
private fun StyleScreen(entries: List<Entry>, onDelete: (Entry) -> Unit) {
    SectionTitle("أرشيف أسلوبك", "لا يدخل إليه أي نص إلا بعد تأكيدك أنه من كتابتك.")
    if (entries.isEmpty()) {
        SurfaceCard {
            Text("الأرشيف فارغ", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "أضف رسائلك وكتاباتك المؤكدة لتكوين مرجع لغوي تستند إليه صياغة الردود.",
                color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
            )
        }
        return
    }
    val words = entries.flatMap { entry ->
        Regex("[\\p{L}]{3,}").findAll(entry.text.lowercase()).map { it.value }.toList()
    }
    val frequent = words.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(12)
    val averageLength = entries.sumOf { it.text.length } / entries.size
    SurfaceCard {
        Text("ملامح كتابتك", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(7.dp))
        Text("النصوص: ${entries.size}   •   متوسط الطول: $averageLength حرفاً", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Text("المفردات الأكثر تكراراً", color = Ink, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(5.dp))
        Text(frequent.joinToString("  ·  ") { "${it.key} (${it.value})" }.ifBlank { "—" },
            color = Accent, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 22.sp))
    }
    Spacer(Modifier.height(10.dp))
    LazyColumn(
        modifier = Modifier.heightIn(max = 420.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        contentPadding = PaddingValues(bottom = 12.dp)
    ) {
        items(entries, key = { it.id }) { entry ->
            SurfaceCard {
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

@Composable
private fun ReplyScreen(
    incoming: String,
    samples: List<Entry>,
    value: String,
    onValueChange: (String) -> Unit,
    onSendPrompt: () -> Unit
) {
    SectionTitle("صياغة الرد", "استخدم كتاباتك المؤكدة لتوجيه مساعد الكتابة.")
    SurfaceCard {
        Text("الرسالة الواردة", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            incoming.ifBlank { "اختر «صياغة رد» من إحدى الرسائل الواردة أولاً." },
            color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
        Spacer(Modifier.height(8.dp))
        Text("عينات أسلوبك المرفقة: ${samples.size.coerceAtMost(8)}", color = Accent, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onSendPrompt,
            enabled = incoming.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("إرسال السياق إلى مساعد ذكي") }
        Text("يفتح قائمة المشاركة في Android؛ اختر ChatGPT أو أي مساعد تستخدمه.", color = Muted, fontSize = 11.sp)
    }
    Spacer(Modifier.height(12.dp))
    Text("مسودة الرد", fontWeight = FontWeight.SemiBold, color = Ink)
    Spacer(Modifier.height(6.dp))
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().height(230.dp),
        placeholder = { Text("الصق الرد هنا ثم نقّحه…") },
        shape = RoundedCornerShape(18.dp)
    )
    Text("تُحفظ المسودة تلقائياً على الجهاز.", color = Muted, fontSize = 12.sp)
}

@Composable
private fun DraftScreen(value: String, onValueChange: (String) -> Unit) {
    SectionTitle("مسوداتك", "مساحة كتابة تحفظ ما تكتبه تلقائياً.")
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().height(420.dp),
        placeholder = { Text("ابدأ من حيث توقفت الكلمات…") },
        shape = RoundedCornerShape(18.dp)
    )
    Spacer(Modifier.height(8.dp))
    Text("حفظ محلي تلقائي", color = Muted, fontSize = 12.sp)
}

@Composable
private fun SettingsScreen(onOpenAccessibility: () -> Unit) {
    SectionTitle("الإعدادات", "الخصوصية وطريقة الاستيراد.")
    SurfaceCard {
        Text("الاستيراد من Slowly", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "تستقبل هذه النسخة النصوص عبر مشاركة Android. لا يوجد اتصال مباشر أو API رسمي متحقق منه لـ Slowly.",
            color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Color(0xFFE8E0D5))
        Spacer(Modifier.height(14.dp))
        Text("الالتقاط من Slowly", fontWeight = FontWeight.SemiBold)\n        Spacer(Modifier.height(6.dp))\n        Text("يمكن تفعيل خدمة إمكانية الوصول اختيارياً لالتقاط النصوص الظاهرة أثناء تصفح Slowly. مرّر الرسائل يدوياً لتحميل الأقدم. تُحفظ النصوص في الوارد فقط، ولا يُفترض أنها صادرة منك.", color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))\n        Spacer(Modifier.height(8.dp))\n        Button(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) { Text("فتح إعدادات إمكانية الوصول") }\n        Spacer(Modifier.height(14.dp))\n        HorizontalDivider(color = Color(0xFFE8E0D5))\n        Spacer(Modifier.height(14.dp))\n        Text("الالتقاط من Slowly", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "يمكن تفعيل خدمة إمكانية الوصول اختيارياً لالتقاط النصوص الظاهرة أثناء تصفح Slowly. مرّر الرسائل يدوياً لتحميل الأقدم. تُحفظ النصوص في الوارد فقط، ولا يُفترض أنها صادرة منك.",
            color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) {
            Text("فتح إعدادات إمكانية الوصول")
        }
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Color(0xFFE8E0D5))
        Spacer(Modifier.height(14.dp))
        Text("الخصوصية والتخزين", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "تُحفظ الرسائل والأرشيف والمسودات محلياً في بيانات التطبيق، ولا تُرسل إلى خادم من داخل مِداد.",
            color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
    }
}
