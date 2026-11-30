package com.hexagon.playground

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Blue = Color(0xFF2457A6)
private val Ink = Color(0xFF101828)
private val Muted = Color(0xFF667085)
private val SurfaceSoft = Color(0xFFF3F6FB)

class MainActivity : ComponentActivity() {
    private val engine by lazy { NativeEngine() }
    private var selectedModel by mutableStateOf<String?>(null)
    private var backendStatus by mutableStateOf("CPU ready · HTP not yet verified")
    private var busy by mutableStateOf(false)
    private var messages by mutableStateOf(listOf(ChatMessage("assistant", "Welcome to Hexagon Playground. Import a GGUF model to begin.")))
    private var prompt by mutableStateOf("")
    private val modelPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) importModel(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backendStatus = engine.diagnostics()
        setContent {
            PlaygroundTheme {
                PlaygroundScreen(
                    modelName = selectedModel?.let { File(it).name },
                    backendStatus = backendStatus,
                    messages = messages,
                    prompt = prompt,
                    busy = busy,
                    onPromptChange = { prompt = it },
                    onImport = { modelPicker.launch(arrayOf("*/*")) },
                    onSend = { sendPrompt() }
                )
            }
        }
    }

    private fun importModel(uri: Uri) {
        lifecycleScope.launch {
            busy = true
            try {
                val target = File(filesDir, "models").apply { mkdirs() }
                val name = queryDisplayName(uri) ?: "imported-model.gguf"
                val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val destination = File(target, safeName)
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { input ->
                        destination.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Unable to open selected file")
                }
                selectedModel = destination.absolutePath
                backendStatus = "Model imported · backend will be selected during load"
            } catch (t: Throwable) {
                messages = messages + ChatMessage("assistant", "Import failed: ${t.message}")
            } finally { busy = false }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) return it.getString(0) }
        return null
    }

    private fun sendPrompt() {
        val text = prompt.trim()
        if (text.isEmpty() || busy) return
        val model = selectedModel
        if (model == null) {
            messages = messages + ChatMessage("assistant", "Import a GGUF model first.")
            prompt = ""
            return
        }
        messages = messages + ChatMessage("user", text)
        prompt = ""
        busy = true
        lifecycleScope.launch {
            try {
                val answer = withContext(Dispatchers.IO) {
                    if (!engine.isLoaded()) engine.load(model, "AUTO")
                    engine.generate(text)
                }
                messages = messages + ChatMessage("assistant", answer)
                backendStatus = engine.diagnostics()
            } catch (t: Throwable) {
                messages = messages + ChatMessage("assistant", "Inference error: ${t.message}")
                backendStatus = engine.diagnostics()
            } finally { busy = false }
        }
    }
}

data class ChatMessage(val role: String, val text: String)

@Composable
private fun PlaygroundTheme(content: @Composable () -> Unit) {
    val scheme = lightColorScheme(
        primary = Blue, onPrimary = Color.White, primaryContainer = Color(0xFFDCE8FF),
        secondary = Blue, background = Color(0xFFF8FAFD), surface = Color.White,
        surfaceVariant = SurfaceSoft, onSurface = Ink, onSurfaceVariant = Muted
    )
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaygroundScreen(
    modelName: String?,
    backendStatus: String,
    messages: List<ChatMessage>,
    prompt: String,
    busy: Boolean,
    onPromptChange: (String) -> Unit,
    onImport: () -> Unit,
    onSend: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(title = {
                Column {
                    Text("Hexagon Playground", fontWeight = FontWeight.Bold)
                    Text("LOCAL AI WORKSPACE", style = MaterialTheme.typography.labelSmall, color = Muted)
                }
            }, actions = {
                IconButton(onClick = onImport) { Icon(Icons.Default.Add, contentDescription = "Import model") }
            })
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp, color = Color.White) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = prompt, onValueChange = onPromptChange,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 14.dp),
                        decorationBox = { inner ->
                            if (prompt.isEmpty()) Text("Message your local model…", color = Muted)
                            inner()
                        }
                    )
                    FilledIconButton(onClick = onSend, enabled = !busy && prompt.isNotBlank()) {
                        Icon(Icons.Default.Send, contentDescription = "Send")
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF1FF)),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Memory, contentDescription = null, tint = Blue)
                        Spacer(Modifier.width(8.dp))
                        Text("INFERENCE ENGINE", style = MaterialTheme.typography.labelMedium, color = Blue, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Surface(color = Color.White, shape = CircleShape) {
                            Text("ARM64", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = Blue)
                        }
                    }
                    Text(modelName ?: "No model selected", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(backendStatus, style = MaterialTheme.typography.bodySmall, color = Muted)
                    OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (modelName == null) "Import GGUF model" else "Change model")
                    }
                }
            }
            Text("CONVERSATION", style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.padding(vertical = 8.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(messages) { message ->
                    val user = message.role == "user"
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
                        Surface(
                            color = if (user) Blue else Color.White,
                            contentColor = if (user) Color.White else Ink,
                            shape = RoundedCornerShape(18.dp),
                            shadowElevation = if (user) 0.dp else 1.dp,
                            modifier = Modifier.widthIn(max = 320.dp)
                        ) { Text(message.text, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                if (busy) item { Text("Working…", color = Muted, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
