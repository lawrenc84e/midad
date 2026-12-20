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
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private val Ink = Color(0xFF20232B)
private val Paper = Color(0xFFF5F1E9)
private val Muted = Color(0xFF77736D)
private val Accent = Color(0xFF9B6B4A)
private val CardColor = Color(0xFFFFFCF7)
private const val PREFS = "midad_local"
private const val INBOX = "inbox"
private const val STYLE = "style"
private const val DRAFT = "draft"
private const val REPLY_CONTEXT = "reply_context"
private const val REPLY_DRAFT = "reply_draft"

private data class Entry(val id: Long, val text: String)

private fun readEntries(context: Context, key: String): List<Entry> {
    val array = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, "[]"))
    return (0 until array.length()).mapNotNull { i ->
        val item = array.optJSONObject(i) ?: return@mapNotNull null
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
        setContent {
            MidadApp(
                sharedText = sharedText,
                onSharedTextConsumed = { sharedText = null }
            )
        }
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
    val style = remember { mutableStateListOf<Entry>().apply { addAll(readEntries(context, STYLE)) } }
    var replyContext by remember { mutableStateOf(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(REPLY_CONTEXT, "") ?: "") }
    var replyDraft by remember { mutableStateOf(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(REPLY_DRAFT, "") ?: "") }
    var draft by remember {
        mutableStateOf(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(DRAFT, "") ?: "")
    }

    LaunchedEffect(sharedText) {
        val text = sharedText?.trim()
        if (!text.isNullOrEmpty()) {
            val entry = Entry(System.currentTimeMillis(), text)
            inbox.add(0, entry)
            writeEntries(context, INBOX, inbox)
            onSharedTextConsumed()
            selected = 0
        }
    }

    MaterialTheme(colorScheme = lightColorScheme(
        primary = Accent, onPrimary = Color.White,
        background = Paper, surface = CardColor, onSurface = Ink
    )) {
        val tabs = listOf("الوارد", "أسلوبي", "صياغة", "مسودات", "الإعدادات")
        Scaffold(
            containerColor = Paper,
            bottomBar = {
                NavigationBar(containerColor = CardColor) {
                    val icons = listOf(Icons.Rounded.AutoAwesome, Icons.Rounded.Archive,
                        Icons.Rounded.EditNote, Icons.Rounded.Settings)
                    tabs.forEachIndexed { index, label ->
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
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 22.dp)) {
                Spacer(Modifier.height(26.dp))
                Text("مِداد", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("مساحةٌ تحفظ صوتك، لا رسائلك فحسب", color = Muted, fontSize = 13.sp)
                Spacer(Modifier.height(24.dp))
                when (selected) {
                    0 -> MessagesScreen(inbox, style) {
                        style.add(0, it)
                        writeEntries(context, STYLE, style)
                    }
                    1 -> StyleScreen(style)
                    2 -> DraftsScreen(draft) {
                        draft = it
                        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(DRAFT, it).apply()
                    }
                    else -> SettingsScreen()
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    Spacer(Modifier.height(6.dp))
    Text(subtitle, fontSize = 13.sp, color = Muted,
        style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun SurfaceCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = CardColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
private fun MessagesScreen(inbox: List<Entry>, onConfirmOwnWriting: (Entry) -> Unit, onDelete: (Entry) -> Unit, onReply: (Entry) -> Unit) {
    SectionTitle("رسائلك", "شارك نصاً من Slowly مع مِداد ليُحفظ هنا على جهازك.")
    SurfaceCard {
        Text("استيراد رسالة", fontWeight = FontWeight.SemiBold, color = Ink)
        Spacer(Modifier.height(6.dp))
        Text("افتح الرسالة في Slowly، اختر مشاركة، ثم اختر مِداد. تُحفظ الرسالة في الوارد ولا تُضاف إلى أرشيف أسلوبك تلقائياً.",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
        Spacer(Modifier.height(8.dp))
        Text("الوارد: ${inbox.size}   •   أرشيفك: ${style.size}", color = Accent, fontSize = 12.sp)
    }
    Spacer(Modifier.height(12.dp))
    if (inbox.isEmpty()) {
        SurfaceCard { Text("لم تصل أي نصوص بعد.", color = Muted) }
    } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(inbox, key = { it.id }) { entry ->
                SurfaceCard {
                    Text(entry.text, color = Ink, fontSize = 14.sp,
                        style = androidx.compose.ui.text.TextStyle(lineHeight = 21.sp))
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { onConfirmOwnWriting(entry) }) {
                        Text("أؤكد أن هذا النص من كتابتي — أضفه للأرشيف")
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleScreen(entries: List<Entry>, onDelete: (Entry) -> Unit) {
    SectionTitle("أرشيف أسلوبك", "لا يصل إلى هذا الأرشيف إلا نص تؤكد بنفسك أنك كتبته.")
    if (entries.isEmpty()) {
        SurfaceCard {
            Text("الأرشيف فارغ", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("بعد جمع كتاباتك المؤكدة، ستكون أساس تحليل المفردات والإيقاع والاستعارات وبناء مسودات أقرب إلى صوتك.",
                color = Muted, fontSize = 13.sp,
                style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
        }
    } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(entries, key = { it.id }) { entry ->
                SurfaceCard {
                    Text(entry.text, color = Ink, fontSize = 14.sp,
                        style = androidx.compose.ui.text.TextStyle(lineHeight = 21.sp))
                }
            }
        }
    }
}

@Composable
private fun DraftsScreen(value: String, onValue: (String) -> Unit) {
    SectionTitle("مسوداتك", "تُحفظ كتابتك تلقائياً على هذا الجهاز.")
    OutlinedTextField(
        value = value, onValueChange = onValue,
        modifier = Modifier.fillMaxWidth().heightIn(min = 210.dp),
        placeholder = { Text("ابدأ من حيث توقفت الكلمات…") },
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent, unfocusedBorderColor = Color(0xFFD8D0C5)
        )
    )
    Spacer(Modifier.height(8.dp))
    Text("حفظ محلي تلقائي", color = Muted, fontSize = 12.sp)
}

@Composable
private fun SettingsScreen() {
    SectionTitle("الإعدادات", "التحكم في طريقة عمل مِداد وخصوصية بياناتك.")
    SurfaceCard {
        Text("الاستيراد من Slowly", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("هذه المرحلة تستقبل النصوص عبر مشاركة Android. لا يوجد اتصال مباشر أو API رسمي متحقق منه لـ Slowly حتى الآن.",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Color(0xFFE8E0D5))
        Spacer(Modifier.height(14.dp))
        Text("الخصوصية والتخزين", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("الرسائل والأرشيف والمسودات تُحفظ محلياً في بيانات التطبيق، ولا تُرسل إلى خادم في هذه النسخة.",
            color = Muted, fontSize = 13.sp,
            style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
    }
}
