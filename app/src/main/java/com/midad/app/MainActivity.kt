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


private const val STYLE_PROMPT = """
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
    appendLine("عدد النصوص: \${entries.size}")
    appendLine()
    appendLine("## النصوص المرجعية الكاملة")
    entries.forEachIndexed { index, entry ->
        appendLine()
        appendLine("### النص \${index + 1}")
        appendLine(entry.text)
    }
    appendLine()
    appendLine("## تعليمات اعتماد الأسلوب")
    appendLine(STYLE_PROMPT)
}

class MainActivity : ComponentActivity() {
    private var sharedText by mutableStateOf<String?>(null)
    private var resumeCounter by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sharedText = extractSharedText(intent)
        setContent { MidadApp(sharedText, resumeCounter) { sharedText = null } }
    }

    override fun onResume() {
        super.onResume()
        resumeCounter++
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
private fun MidadApp(sharedText: String?, resumeCounter: Int, onSharedTextConsumed: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var selected by remember { mutableIntStateOf(0) }
    val inbox = remember { mutableStateListOf<Entry>().apply { addAll(readEntries(context, INBOX)) } }
    val archive = remember { mutableStateListOf<Entry>().apply { addAll(readEntries(context, STYLE)) } }
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var generalDraft by remember { mutableStateOf(prefs.getString(DRAFT, "") ?: "") }
    var replyContext by remember { mutableStateOf(prefs.getString(REPLY_CONTEXT, "") ?: "") }
    var replyDraft by remember { mutableStateOf(prefs.getString(REPLY_DRAFT, "") ?: "") }

    LaunchedEffect(resumeCounter) {
        if (resumeCounter > 1 && sharedText == null) {
            val latest = readEntries(context, INBOX)
            inbox.clear()
            inbox.addAll(latest)
        }
    }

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
                    1 -> StyleScreen(
                        entries = archive,
                        onDelete = { entry ->
                            archive.removeAll { it.id == entry.id }
                            writeEntries(context, STYLE, archive)
                        },
                        onExport = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "أرشيف أسلوبي — مِداد")
                                putExtra(Intent.EXTRA_TEXT, buildStyleExport(archive.toList()))
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "تصدير أرشيف أسلوبي"))
                        }
                    )
                    2 -> ReplyScreen(
                        incoming = replyContext,
                        value = replyDraft,
                        onValueChange = {
                            replyDraft = it
                            prefs.edit().putString(REPLY_DRAFT, it).apply()
                        },
                        onShare = { text ->
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(intent, "إرسال النص إلى"))
                        }
                    )
                    3 -> DraftScreen(generalDraft) {
                        generalDraft = it
                        prefs.edit().putString(DRAFT, it).apply()
                    }
                    else -> SettingsScreen(
                        onOpenAccessibility = { context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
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
private fun StyleScreen(entries: List<Entry>, onDelete: (Entry) -> Unit, onExport: () -> Unit) {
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
    SurfaceCard {
        Text("خذ أسلوبك إلى أي ذكاء اصطناعي", fontWeight = FontWeight.SemiBold, color = Ink)
        Spacer(Modifier.height(6.dp))
        Text("سيُصدّر مِداد جميع النصوص المحفوظة هنا، دون حد أقصى، ثم يُلحق بها تعليمات تفصيلية ليعتمد الذكاء الاصطناعي أسلوبك في طلباتك اللاحقة.", color = Muted, fontSize = 12.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 19.sp))
        Spacer(Modifier.height(10.dp))
        Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Archive, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("تصدير أرشيف أسلوبي كاملاً")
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
    incoming: String, value: String, onValueChange: (String) -> Unit, onShare: (String) -> Unit
) {
    SectionTitle("إرسال نص إلى الذكاء الاصطناعي", "اكتب النص هنا، ثم أرسله إلى التطبيق الذي تختاره. لتفعيل أسلوبك أولاً، صدّر الأرشيف من قسم «أسلوبي» وأرسله في المحادثة نفسها.")
    SurfaceCard {
        if (incoming.isNotBlank()) {
            Text("سياق الرسالة الواردة", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(5.dp))
            Text(incoming, color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
            Spacer(Modifier.height(10.dp))
        }
        Text("النص المطلوب", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = value, onValueChange = onValueChange, modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp, max = 300.dp), placeholder = { Text("اكتب النص الذي تريد تعديله أو الرد عليه…") }, shape = RoundedCornerShape(16.dp))
        Spacer(Modifier.height(10.dp))
        Button(onClick = { onShare(buildString {
            if (incoming.isNotBlank()) append("سياق الرسالة:\n$incoming\n\n")
            append("النص المطلوب تعديله أو الرد عليه:\n$value")
        }) }, enabled = value.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("مشاركة النص مع الذكاء الاصطناعي")
        }
    }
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
        Text("تصدير أسلوبك", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("لا يحتاج مِداد إلى مفتاح API أو اشتراك مدفوع. من قسم «أسلوبي» صدّر أرشيفك كاملاً وشاركه مع تطبيق الذكاء الاصطناعي الذي تستخدمه. لا يغادر الأرشيف الجهاز إلا عندما تختار تصديره ومشاركته.", color = Muted, fontSize = 12.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 19.sp))
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Color(0xFFE8E0D5))
        Spacer(Modifier.height(14.dp))
        Text("الاستيراد من Slowly", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "تستقبل مِداد النصوص عبر المشاركة، ويمكنها أيضاً التقاط النصوص الظاهرة من Slowly بعد تفعيل خدمة إمكانية الوصول.",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Color(0xFFE8E0D5))
        Spacer(Modifier.height(14.dp))
        Text("الالتقاط من Slowly", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "الخدمة اختيارية ومقيّدة بتطبيق Slowly فقط. افتح إعدادات إمكانية الوصول وفعّل «قارئ Slowly في مِداد». تصفّح الرسائل ومرّر يدوياً لتحميل الأقدم. تُحفظ النصوص في الوارد ولا تُضاف إلى أرشيفك إلا بتأكيدك.",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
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
            "تُحفظ الرسائل والأرشيف والمسودات محلياً. لا يرسل مِداد أرشيفك تلقائياً؛ لا يغادر الجهاز إلا عندما تختار تصديره ومشاركته مع تطبيق آخر.",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
    }
}
