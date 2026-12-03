package com.aryan.broly.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aryan.broly.Brain
import com.aryan.broly.BrolyService
import com.aryan.broly.Bus
import com.aryan.broly.ChatLine
import com.aryan.broly.Claude
import com.aryan.broly.Gemini
import com.aryan.broly.Memory
import com.aryan.broly.Mode
import com.aryan.broly.NaturalVoice
import com.aryan.broly.Perms
import com.aryan.broly.Prefs
import com.aryan.broly.Role
import com.aryan.broly.Speaker
import kotlinx.coroutines.launch

private enum class Screen { HOME, SETUP, SETTINGS }

@Composable
fun BrolyRoot(resumeTick: Int) {
    var screen by remember { mutableStateOf(if (Prefs.activeKey.isBlank()) Screen.SETUP else Screen.HOME) }
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
    ) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "screen"
        ) { s ->
            when (s) {
                Screen.HOME -> HomeScreen(resumeTick, { screen = Screen.SETUP }, { screen = Screen.SETTINGS })
                Screen.SETUP -> SetupScreen(resumeTick, { screen = Screen.HOME }, { screen = Screen.SETTINGS })
                Screen.SETTINGS -> SettingsScreen { screen = Screen.HOME }
            }
        }
    }
}

// =====================================================================================  HOME

@Composable
private fun HomeScreen(resumeTick: Int, openSetup: () -> Unit, openSettings: () -> Unit) {
    val ctx = LocalContext.current
    val mode by Bus.mode.collectAsState()
    val lines by Bus.lines.collectAsState()
    val partial by Bus.partial.collectAsState()
    val level by Bus.level.collectAsState()
    val progress by Bus.modelProgress.collectAsState()
    val missing = remember(resumeTick, mode) { Perms.missing(ctx) }
    var wake by remember(resumeTick) { mutableStateOf(Prefs.wakeEnabled) }
    var input by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current

    fun talk() {
        if (!Perms.mic(ctx)) { openSetup(); return }
        BrolyService.start(ctx, BrolyService.ACTION_LISTEN)
    }

    fun sendTyped() {
        val text = input.trim()
        if (text.isEmpty()) return
        input = ""
        focus.clearFocus()
        Brain.handle(ctx, text)
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        // Top bar
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (mode == Mode.OFF) Faint else Red))
            Spacer(Modifier.width(10.dp))
            Text("BROLY", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.weight(1f))
            if (lines.isNotEmpty()) {
                IconButton(onClick = { Bus.clear(); Brain.clearConversation() }) {
                    Icon(Icons.Filled.DeleteOutline, "Clear conversation", tint = Dim)
                }
            }
            IconButton(onClick = openSetup) {
                Box {
                    Icon(Icons.Filled.Shield, "Setup", tint = Dim)
                    if (missing > 0) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Red)
                        )
                    }
                }
            }
            IconButton(onClick = openSettings) { Icon(Icons.Filled.Settings, "Settings", tint = Dim) }
        }

        if (missing > 0) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Panel)
                    .border(1.dp, Hairline, RoundedCornerShape(14.dp))
                    .clickable(onClick = openSetup)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Red))
                Spacer(Modifier.width(10.dp))
                Text(
                    "$missing setup step${if (missing == 1) "" else "s"} left — Broly needs these to control your phone",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Text("FIX", style = MaterialTheme.typography.labelMedium, color = Red)
            }
        }

        // Orb + status
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val compact = lines.size > 2
            Orb(
                mode = mode,
                level = level,
                modifier = Modifier
                    .size(if (compact) 170.dp else 250.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { talk() }
            )
            Spacer(Modifier.height(12.dp))
            Text(
                statusText(mode, progress).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = if (mode == Mode.LISTENING) Red else Dim
            )
            if (partial.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "“$partial”",
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = Color.White
                )
            }
        }

        // Conversation
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (lines.isEmpty()) {
                Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Try saying", style = MaterialTheme.typography.labelSmall, color = Faint)
                    Spacer(Modifier.height(8.dp))
                    listOf(
                        "“Hey Broly, open YouTube and play lo-fi beats”",
                        "“Hey Broly, WhatsApp Rahul I'm running 10 minutes late”",
                        "“Hey Broly, set an alarm for 6:30”",
                    ).forEach {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = Dim, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(4.dp))
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    reverseLayout = true,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(lines.asReversed(), key = { it.id }) { ChatRow(it) }
                }
            }
        }

        // Always listening
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Panel)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Always listening", style = MaterialTheme.typography.titleMedium)
                Text("Wake me with “Hey Broly”", style = MaterialTheme.typography.labelSmall, color = Dim)
            }
            Switch(
                checked = wake,
                onCheckedChange = { on ->
                    if (on && !Perms.mic(ctx)) {
                        openSetup(); return@Switch
                    }
                    wake = on
                    Prefs.wakeEnabled = on
                    if (on) BrolyService.start(ctx) else BrolyService.stop(ctx)
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Red,
                    uncheckedThumbColor = Dim,
                    uncheckedTrackColor = Panel2,
                    uncheckedBorderColor = Hairline
                )
            )
        }

        // Type a command
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Type a command…", color = Faint) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendTyped() }),
                colors = fieldColors()
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(if (input.isBlank()) Panel2 else Red)
                    .clickable { if (input.isBlank()) talk() else sendTyped() },
                contentAlignment = Alignment.Center
            ) {
                if (input.isBlank()) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(Red))
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.White)
                }
            }
        }
    }
}

private fun statusText(mode: Mode, progress: Float): String = when (mode) {
    Mode.OFF -> "Tap the orb to talk"
    Mode.LOADING -> if (progress >= 0f) "Downloading voice model ${(progress * 100).toInt()}%" else "Waking up…"
    Mode.IDLE -> "Tap the orb to talk"
    Mode.WAITING -> "Say “Hey Broly”"
    Mode.LISTENING -> "Listening…"
    Mode.THINKING -> "Working on it…"
    Mode.SPEAKING -> "Speaking…"
}

@Composable
private fun ChatRow(line: ChatLine) {
    when (line.role) {
        Role.USER -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                line.text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .padding(start = 48.dp)
                    .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                    .background(Panel2)
                    .border(1.dp, Hairline, RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }

        Role.BROLY -> Row(Modifier.fillMaxWidth().padding(end = 32.dp)) {
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(Red)
            )
            Spacer(Modifier.width(10.dp))
            Text(line.text, style = MaterialTheme.typography.bodyLarge, color = Color.White)
        }

        Role.ACTION -> Text(
            "› " + line.text,
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
            modifier = Modifier.padding(start = 17.dp)
        )

        Role.ERROR -> Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Red.copy(alpha = 0.12f))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(line.text, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFFF8A8F))
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Red,
    unfocusedBorderColor = Hairline,
    focusedContainerColor = Panel,
    unfocusedContainerColor = Panel,
    cursorColor = Red,
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
)

// =====================================================================================  SETUP

private data class Step(
    val title: String,
    val why: String,
    val done: Boolean,
    val action: String,
    val onClick: () -> Unit,
)

@Composable
private fun SetupScreen(resumeTick: Int, back: () -> Unit, openSettings: () -> Unit) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }

    val steps = remember(resumeTick, refresh) {
        listOf(
            Step(
                if (Prefs.usingGemini) "Gemini API key (free)" else "Claude API key",
                if (Prefs.usingGemini) "Broly's brain. Get a free key at aistudio.google.com → Get API key."
                else "Broly's brain. Paste your key from console.anthropic.com.",
                Prefs.activeKey.isNotBlank(), "Add"
            ) { openSettings() },
            Step("Microphone", "To hear “Hey Broly” and your commands.",
                Perms.mic(ctx), "Allow") { request.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) },
            Step("Notifications", "Android requires a notification while Broly listens in the background.",
                Perms.notifications(ctx), "Allow") {
                if (Build.VERSION.SDK_INT >= 33) request.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            },
            Step("Contacts, calls & SMS", "So “call Mom” or “text Rahul” just works.",
                Perms.phone(ctx), "Allow") { request.launch(Perms.PHONE_PERMS) },
            Step("Display over other apps", "Shows Broly's status pill on top of any app, and lets it open apps from the background.",
                Perms.overlay(ctx), "Open") {
                ctx.safeStart(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            },
            Step("Phone control (Accessibility)", "Lets Broly see the screen and tap, type and scroll for you. Find “Broly” under Installed apps / Downloaded apps and turn it on.",
                Perms.accessibility(ctx), "Open") {
                ctx.safeStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            Step("Run in background", "Stops Android from killing Broly to save battery.",
                Perms.battery(ctx), "Allow") {
                ctx.safeStart(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
            },
        )
    }
    val left = steps.count { !it.done }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Header("SETUP", back)
        Text(
            if (left == 0) "All set. Broly has everything it needs." else "$left of ${steps.size} left. Tap each one — it takes a minute.",
            style = MaterialTheme.typography.bodyMedium,
            color = Dim,
            modifier = Modifier.padding(bottom = 14.dp)
        )
        steps.forEachIndexed { i, s ->
            StepRow(i + 1, s)
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(10.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Panel)
                .padding(16.dp)
        ) {
            Text("ACCESSIBILITY GREYED OUT?", style = MaterialTheme.typography.labelMedium, color = Red)
            Spacer(Modifier.height(6.dp))
            Text(
                "Android blocks this for apps installed from an APK. Open App info, tap the ⋮ menu (top right), choose “Allow restricted settings”, then come back and turn Broly on.",
                style = MaterialTheme.typography.bodyMedium,
                color = Dim
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = {
                ctx.safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }) { Text("Open App info", color = Color.White) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StepRow(n: Int, s: Step) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Panel)
            .border(1.dp, if (s.done) Hairline else Red.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (s.done) Ok.copy(alpha = 0.15f) else Panel2),
            contentAlignment = Alignment.Center
        ) {
            if (s.done) Icon(Icons.Filled.Check, null, tint = Ok, modifier = Modifier.size(18.dp))
            else Text("$n", style = MaterialTheme.typography.labelMedium, color = Dim)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, style = MaterialTheme.typography.titleMedium)
            Text(s.why, style = MaterialTheme.typography.bodyMedium, color = Dim)
        }
        if (!s.done) {
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = s.onClick,
                colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = Color.White),
                shape = RoundedCornerShape(12.dp)
            ) { Text(s.action, fontWeight = FontWeight.SemiBold) }
        }
    }
}

private fun Context.safeStart(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: Exception) {
        runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}

// =====================================================================================  SETTINGS

@Composable
private fun SettingsScreen(back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(Prefs.provider) }
    val gemini = provider == "gemini"
    var key by remember(provider) { mutableStateOf(if (gemini) Prefs.geminiKey else Prefs.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var model by remember(provider) { mutableStateOf(if (gemini) Prefs.geminiModel else Prefs.model) }
    var language by remember { mutableStateOf(Prefs.language) }
    var voice by remember { mutableStateOf(Prefs.voiceReplies) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Header("SETTINGS", back)

        Section("BRAIN")
        ChoiceRow("Gemini — free tier, good for testing", gemini) {
            provider = "gemini"; Prefs.provider = "gemini"; testResult = null
        }
        ChoiceRow("Claude — paid API, smartest", !gemini) {
            provider = "claude"; Prefs.provider = "claude"; testResult = null
        }

        Section(if (gemini) "GEMINI API KEY" else "CLAUDE API KEY")
        OutlinedTextField(
            value = key,
            onValueChange = {
                key = it
                if (gemini) { Prefs.geminiKey = it } else { Prefs.apiKey = it }
                testResult = null
            },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(if (gemini) "AIza…" else "sk-ant-…", color = Faint) },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Show key", tint = Dim)
                }
            },
            shape = RoundedCornerShape(14.dp),
            colors = fieldColors()
        )
        Text(
            if (gemini) "Stored only on this phone. Free key: aistudio.google.com → Get API key."
            else "Stored only on this phone. Get one at console.anthropic.com → API keys.",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
            modifier = Modifier.padding(top = 6.dp)
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                enabled = key.isNotBlank() && !testing,
                onClick = {
                    testing = true
                    testResult = null
                    scope.launch {
                        testResult = try {
                            "✓ " + (if (gemini) Gemini.ping(key.trim(), model) else Claude.ping(key.trim(), model))
                        } catch (e: Exception) {
                            "✗ " + (e.message ?: "Failed")
                        }
                        testing = false
                    }
                }
            ) { Text(if (testing) "Testing…" else "Test connection", color = Color.White) }
        }
        testResult?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = if (it.startsWith("✓")) Ok else Color(0xFFFF8A8F),
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Section("ABOUT YOU")
        var about by remember { mutableStateOf(Memory.about) }
        OutlinedTextField(
            value = about,
            onValueChange = { about = it; Memory.about = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            shape = RoundedCornerShape(14.dp),
            colors = fieldColors()
        )
        Text(
            "Broly reads this before every reply. Add anything: family, friends, routine, goals, food you hate.",
            style = MaterialTheme.typography.labelSmall,
            color = Faint,
            modifier = Modifier.padding(top = 6.dp)
        )

        val facts by Memory.facts.collectAsState()
        Section("WHAT BROLY HAS LEARNED (${facts.size})")
        if (facts.isEmpty()) {
            Text(
                "Nothing yet. Tell Broly about your life and it'll remember on its own, or say “remember that…”.",
                style = MaterialTheme.typography.bodyMedium,
                color = Dim
            )
        }
        facts.asReversed().forEach { fact ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Panel)
                    .padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(fact, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = { Memory.delete(fact) }) {
                    Icon(Icons.Filled.Close, "Forget", tint = Faint, modifier = Modifier.size(18.dp))
                }
            }
        }

        Section("MODEL")
        (if (gemini) Prefs.GEMINI_MODELS else Prefs.MODELS).forEach { (id, label) ->
            ChoiceRow(label, model == id) {
                model = id
                if (gemini) { Prefs.geminiModel = id } else { Prefs.model = id }
            }
        }

        Section("LANGUAGE")
        Prefs.LANGUAGES.forEach { (id, label) ->
            ChoiceRow(label, language == id) { language = id; Prefs.language = id; Speaker.applyLanguage() }
        }

        Section("VOICE")
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Panel)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Speak replies out loud", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(
                checked = voice,
                onCheckedChange = { voice = it; Prefs.voiceReplies = it },
                colors = SwitchDefaults.colors(checkedTrackColor = Red, checkedThumbColor = Color.White)
            )
        }
        Spacer(Modifier.height(6.dp))
        var natural by remember { mutableStateOf(Prefs.naturalVoice) }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Panel)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Natural AI voice", style = MaterialTheme.typography.bodyLarge)
                Text("Human-like Gemini voice (free, needs the Gemini key). Falls back to the phone voice if it fails.",
                    style = MaterialTheme.typography.labelSmall, color = Faint)
            }
            Switch(
                checked = natural,
                onCheckedChange = { natural = it; Prefs.naturalVoice = it },
                colors = SwitchDefaults.colors(checkedTrackColor = Red, checkedThumbColor = Color.White)
            )
        }
        if (natural) {
            var voiceName by remember { mutableStateOf(Prefs.voiceName) }
            var voiceModel by remember { mutableStateOf(Prefs.voiceModel) }
            var previewing by remember { mutableStateOf(false) }
            Section("VOICE CHARACTER")
            NaturalVoice.VOICES.forEach { (id, label) ->
                ChoiceRow(label, voiceName == id) { voiceName = id; Prefs.voiceName = id }
            }
            Section("VOICE SPEED VS QUALITY")
            NaturalVoice.QUALITIES.forEach { (id, label) ->
                ChoiceRow(label, voiceModel == id) { voiceModel = id; Prefs.voiceModel = id }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                enabled = !previewing && Prefs.geminiKey.isNotBlank(),
                onClick = {
                    previewing = true
                    scope.launch {
                        Speaker.speak("Good evening, Aryan. All systems are online, and yes, I noticed it's past midnight again.")
                        previewing = false
                    }
                }
            ) { Text(if (previewing) "Speaking…" else "Preview voice", color = Color.White) }
        }

        Section("TIPS")
        Text(
            "• Add the “Hey Broly” tile to Quick Settings for one-tap talking.\n" +
                "• Say “stop” or “ruko” after the wake word to cancel a task.\n" +
                "• After a phone restart, open Broly once — Android needs that before it can listen in the background.",
            style = MaterialTheme.typography.bodyMedium,
            color = Dim,
            lineHeight = 22.sp
        )
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun Header(title: String, back: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
        Spacer(Modifier.width(4.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelMedium,
        color = Faint,
        modifier = Modifier.padding(top = 22.dp, bottom = 8.dp)
    )
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Panel2 else Panel)
            .border(1.dp, if (selected) Red.copy(alpha = 0.5f) else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(selectedColor = Red, unselectedColor = Faint)
        )
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
