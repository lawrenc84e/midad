package com.midad.app

import android.content.Context
import android.content.Intent
import android.content.ClipboardManager
import android.content.ClipData
import java.net.HttpURLConnection
import java.net.URL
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private const val PREFS = "midad_local"
private const val INBOX = "inbox"
private const val STYLE = "style"
private const val DRAFT = "draft"
private const val REPLY_CONTEXT = "reply_context"
private const val REPLY_DRAFT = "reply_draft"
private const val API_KEY = "openai_api_key"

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


private fun securePreferences(context: Context) =
    androidx.security.crypto.EncryptedSharedPreferences.create(
        context, "midad_secure",
        androidx.security.crypto.MasterKey.Builder(context)
            .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM).build(),
        androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

private suspend fun rewriteInUserStyle(apiKey: String, text: String, incoming: String, samples: List<Entry>): String =
    withContext(Dispatchers.IO) {
        val examples = samples.take(12).joinToString("\n\n") { it.text }
        val systemPrompt = "أنت محرر أدبي يعيد الصياغة بصوت صاحب العينات، لا بصوتك. استخلص إيقاع الجمل وكثافة اللغة والمفردات والاستعارات ومقدار الغموض وطريقة الانتقال بين الأفكار. حافظ على الفكرة الأصلية ولا تضف وقائع أو مشاعر لم يذكرها الكاتب. تجنب الحشو والشرح والعناوين والتعداد. أعد النص وحده. لا تنسخ جملاً كاملة من العينات ولا تخلط رسائل الآخرين بكتابات الكاتب."
        val userPrompt = buildString {
            append("عينات مؤكدة من كتابات المستخدم:\n")
            append(if (examples.isBlank()) "لا توجد عينات؛ أعد الصياغة بتحرير أدبي متزن دون ادعاء محاكاة دقيقة." else examples)
            if (incoming.isNotBlank()) append("\n\nسياق الرسالة الواردة (للفهم فقط):\n$incoming")
            append("\n\nالنص المطلوب إعادة صياغته:\n$text")
        }
        val payload = JSONObject().put("model", "gpt-4o-mini").put("temperature", 0.85)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", systemPrompt))
                .put(JSONObject().put("role", "user").put("content", userPrompt)))
        val connection = URL("https://api.openai.com/v1/chat/completions").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (code !in 200..299) {
                val message = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull()
                throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "تعذر الاتصال بالخدمة (HTTP $code).")
            }
            JSONObject(response).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                ?.optString("content")?.trim()?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("لم تصل صياغة من النموذج.")
        } finally { connection.disconnect() }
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
    val securePrefs = remember { securePreferences(context) }
    var apiKey by remember { mutableStateOf(securePrefs.getString(API_KEY, "") ?: "") }
    var rewriteResult by remember { mutableStateOf("") }
    var rewriteError by remember { mutableStateOf("") }
    var isRewriting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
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
                        apiKey = apiKey,
                        result = rewriteResult,
                        error = rewriteError,
                        loading = isRewriting,
                        onRewrite = { text ->
                            rewriteError = ""
                            rewriteResult = ""
                            if (apiKey.isBlank()) rewriteError = "أضف مفتاح OpenAI API في الإعدادات أولاً."
                            else scope.launch {
                                isRewriting = true
                                try { rewriteResult = rewriteInUserStyle(apiKey.trim(), text, replyContext, archive) }
                                catch (e: Exception) { rewriteError = e.message ?: "حدث خطأ أثناء إعادة الصياغة." }
                                finally { isRewriting = false }
                            }
                        },
                        onResultChange = { rewriteResult = it },
                        onCopy = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("مِداد", rewriteResult))
                        }
                    )
                    3 -> DraftScreen(generalDraft) {
                        generalDraft = it
                        prefs.edit().putString(DRAFT, it).apply()
                    }
                    else -> SettingsScreen(
                        apiKey = apiKey,
                        onApiKeyChange = { apiKey = it; securePrefs.edit().putString(API_KEY, it).apply() },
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
    incoming: String, samples: List<Entry>, value: String, onValueChange: (String) -> Unit,
    apiKey: String, result: String, error: String, loading: Boolean,
    onRewrite: (String) -> Unit, onResultChange: (String) -> Unit, onCopy: () -> Unit
) {
    var sourceText by remember { mutableStateOf("") }
    SectionTitle("الصياغة بأسلوبك", "اكتب فكرتك كما هي؛ وسيعيد الذكاء الاصطناعي تحريرها مستلهماً أرشيفك المؤكد.")
    SurfaceCard {
        if (incoming.isNotBlank()) {
            Text("سياق الرسالة الواردة", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(5.dp))
            Text(incoming, color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
            Spacer(Modifier.height(10.dp))
        }
        Text("نصك", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = sourceText, onValueChange = { sourceText = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp, max = 220.dp),
            placeholder = { Text("اكتب رسالتك أو فكرتك الأولية هنا…") }, shape = RoundedCornerShape(16.dp))
        Spacer(Modifier.height(8.dp))
        Text("عينات الأسلوب المؤكدة المتاحة: ${samples.size} (يُستخدم حتى 12 نصاً)", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        Button(onClick = { onRewrite(sourceText) }, enabled = sourceText.isNotBlank() && !loading && apiKey.isNotBlank(),
            modifier = Modifier.fillMaxWidth()) {
            if (loading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
            else Text("أعد الصياغة بأسلوبي")
        }
        if (apiKey.isBlank()) Text("أضف مفتاح OpenAI API من الإعدادات لتفعيل الصياغة المباشرة.", color = Accent, fontSize = 12.sp)
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
    }
    if (result.isNotBlank()) {
        Spacer(Modifier.height(12.dp))
        Text("الصياغة المقترحة", fontWeight = FontWeight.SemiBold, color = Ink)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = result, onValueChange = onResultChange,
            modifier = Modifier.fillMaxWidth().heightIn(min = 170.dp, max = 320.dp), shape = RoundedCornerShape(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCopy, modifier = Modifier.weight(1f)) { Text("نسخ النص") }
            OutlinedButton(onClick = { onRewrite(sourceText) }, enabled = !loading, modifier = Modifier.weight(1f)) { Text("صياغة أخرى") }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("لا تُرسل عينات الأرشيف إلى الخدمة إلا عند طلب الصياغة.", color = Muted, fontSize = 11.sp)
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
private fun SettingsScreen(apiKey: String, onApiKeyChange: (String) -> Unit, onOpenAccessibility: () -> Unit) {
    SectionTitle("الإعدادات", "الخصوصية وطريقة الاستيراد.")
    SurfaceCard {
        Text("الذكاء الاصطناعي والصياغة", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("أدخل مفتاح OpenAI API لتفعيل إعادة الصياغة داخل التطبيق. يُحفظ المفتاح مشفراً على الجهاز، ولا تُرسل عينات الأرشيف والنص إلا عند الضغط على زر الصياغة. استخدام API يُحاسب بصورة منفصلة عن اشتراك ChatGPT.",
            color = Muted, fontSize = 12.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 19.sp))
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = apiKey, onValueChange = onApiKeyChange, modifier = Modifier.fillMaxWidth(),
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            label = { Text("مفتاح OpenAI API") }, placeholder = { Text("sk-…") }, shape = RoundedCornerShape(14.dp))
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
            "تُحفظ الرسائل والأرشيف والمسودات محلياً في بيانات التطبيق، ولا تُرسل إلى خادم من داخل مِداد.",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
    }
}
