package com.ukrainelaw.ai

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF0A1226)
private val Panel = Color(0xFF101C3A)
private val Blue = Color(0xFF0057B8)
private val Sky = Color(0xFF3D8BFF)
private val Gold = Color(0xFFFFD500)
private val Muted = Color(0xFF9FB0D3)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Gold, onPrimary = Ink, secondary = Sky,
        background = Ink, surface = Panel, onSurface = Color.White, onBackground = Color.White), content = content)
}

@Composable
fun App(vm: ChatViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("💬" to "Чат", "📚" to "Закони", "⚙️" to "Налаштування")
    Scaffold(containerColor = Ink, bottomBar = {
        NavigationBar(containerColor = Panel) {
            tabs.forEachIndexed { i, pair ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i },
                    icon = { Text(pair.first, fontSize = 20.sp) }, label = { Text(pair.second) },
                    colors = NavigationBarItemDefaults.colors(selectedTextColor = Gold, unselectedTextColor = Muted, indicatorColor = Blue))
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) { 0 -> ChatScreen(vm); 1 -> LawsScreen(vm); else -> SettingsScreen(vm) }
        }
    }
}

@Composable
private fun Header(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = TextStyle(brush = Brush.horizontalGradient(listOf(Sky, Gold)),
            fontSize = 22.sp, fontWeight = FontWeight.ExtraBold))
        trailing()
    }
}

@Composable
fun ChatScreen(vm: ChatViewModel) {
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!said.isNullOrBlank()) vm.send(said)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.attachDocument(uri) }
    LaunchedEffect(vm.messages.size) { if (vm.messages.isNotEmpty()) listState.animateScrollToItem(vm.messages.lastIndex) }
    Column(Modifier.fillMaxSize()) {
        Header("UKRAINE LAW AI") { TextButton(onClick = { vm.clearHistory() }) { Text("🗑", fontSize = 20.sp) } }
        Text("ЮРИДИЧНИЙ ПОМІЧНИК • ЗАКОНОДАВСТВО УКРАЇНИ", color = Muted,
            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp,
            modifier = Modifier.fillMaxWidth().background(Panel).padding(start = 18.dp, bottom = 10.dp))
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (vm.messages.isEmpty()) item {
                Text("Постав питання про українське законодавство голосом чи текстом.\n\n" +
                    "Спершу завантаж кодекси у вкладці «Закони», тоді пошук працюватиме й без інтернету. " +
                    "Приклад: «ст. 55 Конституції» або «підстави звільнення працівника».",
                    color = Muted, modifier = Modifier.padding(8.dp))
            }
            items(vm.messages) { MessageBubble(it) }
            if (vm.loading) item { CircularProgressIndicator(color = Gold, modifier = Modifier.padding(8.dp)) }
        }
        Row(Modifier.fillMaxWidth().background(Panel).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { picker.launch(arrayOf("text/plain")) }) { Text("📎", fontSize = 22.sp) }
            OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = { Text("Ваше питання…", color = Muted) }, maxLines = 4)
            TextButton(onClick = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "uk-UA").putExtra(RecognizerIntent.EXTRA_PROMPT, "Говоріть…")
                try { speech.launch(intent) } catch (_: ActivityNotFoundException) {
                    vm.messages.add(ChatMessage("assistant", "На цьому пристрої немає сервісу розпізнавання мови (потрібен застосунок Google)."))
                }
            }) { Text("🎤", fontSize = 22.sp) }
            Button(onClick = { vm.send(input); input = "" },
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)) { Text("➤", fontSize = 18.sp) }
        }
    }
}

@Composable
private fun MessageBubble(m: ChatMessage) {
    val mine = m.role == "user"
    val uri = LocalUriHandler.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Column(Modifier.widthIn(max = 340.dp).clip(RoundedCornerShape(18.dp))
            .background(if (mine) Brush.horizontalGradient(listOf(Blue, Sky)) else Brush.horizontalGradient(listOf(Panel, Color(0xFF17264A))))
            .padding(14.dp)) {
            if (!mine) {
                Text("⚖️  ЮРИДИЧНИЙ ПОМІЧНИК", color = Gold, fontSize = 10.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(7.dp))
            }
            Text(m.text, color = Color.White, fontSize = 15.sp, lineHeight = 22.sp)
            if (!mine && m.sources.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("ДЖЕРЕЛА ЗАКОНОДАВСТВА", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            m.sources.forEach { s ->
                Text("↗  ${s.title}", color = Gold, fontSize = 13.sp, modifier = Modifier.padding(top = 7.dp).clickable {
                    try { uri.openUri(s.url) } catch (_: Exception) {}
                })
            }
        }
    }
}

@Composable
fun LawsScreen(vm: ChatViewModel) {
    Column(Modifier.fillMaxSize()) {
        Header("Закони 📚") {
            Button(onClick = { vm.downloadAll() }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)) {
                Text("Завантажити все")
            }
        }
        Text(vm.corpusStatus, color = Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp))
        Text("Вбудований архів містить первинні законодавчі акти Верховної Ради. Пошук доступний офлайн після першого розпакування. Це не весь реєстр підзаконних актів; джерело: data.rada.gov.ua.",
            color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.laws) { law ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(law.title, fontWeight = FontWeight.SemiBold)
                        Text(vm.status[law.key] ?: "Не завантажено", color = Muted, fontSize = 13.sp)
                    }
                    TextButton(onClick = { vm.download(law) }) {
                        Text(if (vm.status[law.key]?.startsWith("✅") == true) "Оновити" else "Завантажити", color = Gold)
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: ChatViewModel) {
    val id = vm.providerId
    val provider = vm.provider
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Налаштування ⚙️")
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Провайдер ШІ", fontWeight = FontWeight.SemiBold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Providers.all.forEach { p ->
                    val selected = p.id == id
                    Text(p.name, color = if (selected) Ink else Color.White,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (selected) Gold else Panel)
                            .clickable { vm.providerId = p.id; vm.saved = false }.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            OutlinedTextField(value = vm.keys[id].orEmpty(), onValueChange = { vm.keys[id] = it; vm.saved = false },
                label = { Text("API-ключ: ${provider.name}") }, visualTransformation = PasswordVisualTransformation(),
                singleLine = true, modifier = Modifier.fillMaxWidth())
            if (id == "custom") OutlinedTextField(value = vm.customUrl, onValueChange = { vm.customUrl = it; vm.saved = false },
                label = { Text("Адреса API (https://…/chat/completions)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = vm.models[id].orEmpty(), onValueChange = { vm.models[id] = it; vm.saved = false },
                label = { Text(if (provider.kind == ApiKind.GEMINI) "ID моделі Gemini" else "Модель") },
                placeholder = { Text(provider.defaultModel.ifBlank { "назва моделі" }, color = Muted) },
                singleLine = true, supportingText = {
                    if (provider.kind == ApiKind.GEMINI) {
                        Text("Приклад: gemini-3.8-flash. Тут має бути ID моделі, НЕ API-ключ і не назва ключа.", color = Muted)
                    }
                }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Озвучувати відповіді", modifier = Modifier.weight(1f))
                Switch(checked = vm.speak, onCheckedChange = { vm.speak = it; vm.saved = false })
            }
            Button(onClick = { vm.saveSettings() }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)) {
                Text(if (vm.saved) "Збережено ✅" else "Зберегти")
            }
            Text("Можна ввести ключі кількох провайдерів: працює той, що вибраний вище. Ключі зберігаються зашифрованими лише на цьому телефоні. " +
                "Якщо назва моделі застаріла, введіть актуальну з кабінету провайдера. Без ключа застосунок відповідає з офлайн-бази законів. " +
                "Відповіді мають довідковий характер і не замінюють консультацію юриста.", color = Muted, fontSize = 13.sp)
        }
    }
}