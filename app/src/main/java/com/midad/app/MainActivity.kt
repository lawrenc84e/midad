package com.midad.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF20232B)
private val Paper = Color(0xFFF5F1E9)
private val Muted = Color(0xFF77736D)
private val Accent = Color(0xFF9B6B4A)
private val CardColor = Color(0xFFFFFCF7)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MidadApp() }
    }
}

@Composable
private fun MidadApp() {
    var selected by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf("") }
    val tabs = listOf("رسائل", "أسلوبي", "مسودات", "الإعدادات")
    MaterialTheme(colorScheme = lightColorScheme(
        primary = Accent, onPrimary = Color.White,
        background = Paper, surface = CardColor, onSurface = Ink
    )) {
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
                Spacer(Modifier.height(26.dp))
                when (selected) {
                    0 -> MessagesScreen()
                    1 -> StyleScreen()
                    2 -> DraftsScreen(draft) { draft = it }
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
    Text(subtitle, fontSize = 13.sp, color = Muted, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
    Spacer(Modifier.height(18.dp))
}

@Composable
private fun SurfaceCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = CardColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) { Column(Modifier.padding(18.dp), content = content) }
}

@Composable
private fun MessagesScreen() {
    SectionTitle("رسائلك", "ابدأ من الرسالة، ودع مِداد يساعدك في العثور على نبرتك.")
    SurfaceCard {
        Text("لا توجد رسائل مستوردة بعد", fontWeight = FontWeight.SemiBold, color = Ink)
        Spacer(Modifier.height(8.dp))
        Text(
            "ستظهر هنا الرسائل التي تختار مشاركتها مع مِداد من Slowly. لن تُعتمد أي رسالة ضمن أرشيف أسلوبك تلقائياً.",
            color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp)
        )
        Spacer(Modifier.height(14.dp))
        OutlinedButton(onClick = { }) { Text("استيراد رسالة — قيد التطوير") }
    }
    Spacer(Modifier.height(16.dp))
    SurfaceCard {
        Text("مبدأ الخصوصية", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("رسائلك الواردة منفصلة عن كتاباتك. لا تدخل رسالة إلى أرشيف أسلوبك إلا بعد تأكيدك.", color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
    }
}

@Composable
private fun StyleScreen() {
    SectionTitle("أرشيف أسلوبك", "نبني صورة لصوتك من النصوص التي تؤكد أنها من كتابتك.")
    SurfaceCard {
        Text("الأرشيف فارغ", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text("سيحلل مِداد لاحقاً مفرداتك، طول جملك، صورك واستعاراتك، وإيقاعك دون أن يخلطها برسائل الآخرين.", color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
    }
}

@Composable
private fun DraftsScreen(value: String, onValue: (String) -> Unit) {
    SectionTitle("مسوداتك", "اكتب فكرة أولى، واحتفظ بها قبل إرسالها.")
    OutlinedTextField(
        value = value, onValueChange = onValue,
        modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp),
        placeholder = { Text("ابدأ من حيث توقفت الكلمات…") },
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent, unfocusedBorderColor = Color(0xFFD8D0C5)
        )
    )
    Spacer(Modifier.height(10.dp))
    Text("تُحفظ المسودة مؤقتاً داخل الشاشة في هذه النسخة الأولية.", color = Muted, fontSize = 12.sp)
}

@Composable
private fun SettingsScreen() {
    SectionTitle("الإعدادات", "التحكم في طريقة عمل مِداد وخصوصية بياناتك.")
    SurfaceCard {
        Text("الربط مع Slowly", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("لم يُفعّل الربط بعد. سنختبر أولاً طرق المشاركة والاستيراد المدعومة، قبل إضافة أي خدمة إمكانية وصول.", color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Color(0xFFE8E0D5))
        Spacer(Modifier.height(14.dp))
        Text("التخزين", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("التوجه التصميمي: تخزين محلي افتراضياً، مع تحكم واضح في التصدير والحذف.", color = Muted, fontSize = 13.sp, style = androidx.compose.ui.text.TextStyle(lineHeight = 20.sp))
    }
}