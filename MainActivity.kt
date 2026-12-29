package com.luxnova.clipmaster

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

private val Night = Color(0xFF120B2E)
private val Panel = Color(0xFF221651)
private val Magenta = Color(0xFFFF2E9A)
private val Cyan = Color(0xFF2EE6FF)

class ClipViewModel(app: Application) : AndroidViewModel(app) {
    var video by mutableStateOf<Uri?>(null)
    var levels by mutableStateOf(FloatArray(0))
    var clips by mutableStateOf(listOf<Clip>())
    val exported = mutableStateMapOf<Clip, Uri>()
    var length by mutableStateOf(30f)
    var crop by mutableStateOf(true)
    var busy by mutableStateOf(false)
    var progress by mutableStateOf(0f)
    var status by mutableStateOf("Choose a gameplay recording to start.")

    fun select(uri: Uri) {
        video = uri; levels = FloatArray(0); clips = emptyList(); exported.clear()
        status = "Video ready. Tap Find highlights."
    }

    private fun work(block: suspend () -> Unit) {
        busy = true
        viewModelScope.launch {
            try { block() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { status = "Failed: ${e.message}" }
            finally { busy = false }
        }
    }

    fun analyze() = work {
        status = "Listening for action..."
        if (levels.isEmpty()) levels = Detector.loudness(getApplication(), video!!) { progress = it }
        exported.clear()
        if (levels.size < 20) { clips = emptyList(); status = "Use a video of at least 20 seconds."; return@work }
        clips = Detector.pick(levels, length.toInt())
        status = if (clips.isEmpty()) "No standout moments found." else "${clips.size} highlights found."
    }

    fun export(list: List<Clip>) = work {
        list.filter { it !in exported }.forEachIndexed { i, clip ->
            progress = i.toFloat() / list.size
            status = "Exporting clip at ${time(clip.startSec)}..."
            exported[clip] = Exporter.export(getApplication(), video!!, clip, crop)
        }
        status = "Saved to Movies/LuxNova."
    }
}

private fun time(s: Int) = "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Magenta, onPrimary = Night, secondary = Cyan,
                background = Night, surface = Panel
            )) { Surface(Modifier.fillMaxSize(), color = Night) { Home() } }
        }
    }
}

@Composable
private fun Home(vm: ClipViewModel = viewModel()) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.select(it)
    }
    val shape = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp)

    fun open(uri: Uri, share: Boolean) {
        val intent = if (share) Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share clip")
        else Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(intent) }
    }

    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("LUX NOVA", color = Magenta, fontSize = 44.sp,
                fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            Text("AI Clip Master", color = Cyan, fontSize = 18.sp)
        }
        item {
            Button({ picker.launch(arrayOf("video/*")) }, Modifier.fillMaxWidth(),
                enabled = !vm.busy, shape = shape) { Text("Choose video") }
        }
        item {
            Text("Clip length: ${vm.length.toInt()} seconds")
            Slider(vm.length, { vm.length = it }, valueRange = 20f..60f, enabled = !vm.busy)
            Row {
                Switch(vm.crop, { vm.crop = it; vm.exported.clear() }, enabled = !vm.busy)
                Text(if (vm.crop) "  Fill screen (crops sides)" else "  Full frame (black bars)",
                    Modifier.padding(top = 12.dp))
            }
        }
        item {
            Button(vm::analyze, Modifier.fillMaxWidth(), enabled = vm.video != null && !vm.busy,
                shape = shape) { Text("Find highlights") }
            Text(vm.status, Modifier.padding(top = 8.dp))
            if (vm.busy) LinearProgressIndicator({ vm.progress }, Modifier.fillMaxWidth())
        }
        if (vm.levels.isNotEmpty()) item {
            // Action timeline: cyan = loudness, magenta = chosen clips
            Canvas(Modifier.fillMaxWidth().height(90.dp).background(Panel)) {
                val bars = 120
                val max = vm.levels.maxOrNull()?.coerceAtLeast(0.001f) ?: 1f
                for (i in 0 until bars) {
                    val from = i * vm.levels.size / bars
                    val to = ((i + 1) * vm.levels.size / bars).coerceIn(from + 1, vm.levels.size)
                    var peak = 0f
                    for (s in from until to) peak = maxOf(peak, vm.levels[s])
                    val x = (i + 0.5f) * size.width / bars
                    val h = peak / max * size.height
                    val hit = vm.clips.any { from < it.startSec + it.lengthSec && to > it.startSec }
                    drawLine(if (hit) Magenta else Cyan, Offset(x, (size.height - h) / 2),
                        Offset(x, (size.height + h) / 2), strokeWidth = size.width / bars * 0.6f)
                }
            }
        }
        if (vm.clips.isNotEmpty()) item {
            OutlinedButton({ vm.export(vm.clips) }, Modifier.fillMaxWidth(), enabled = !vm.busy,
                shape = shape) { Text("Export all clips") }
        }
        items(vm.clips) { clip ->
            Card(Modifier.fillMaxWidth(), shape = shape) {
                Column(Modifier.padding(16.dp)) {
                    Text("${time(clip.startSec)} to ${time(clip.startSec + clip.lengthSec)}",
                        fontWeight = FontWeight.Bold)
                    val uri = vm.exported[clip]
                    Row {
                        if (uri == null) TextButton({ vm.export(listOf(clip)) }, enabled = !vm.busy) {
                            Text("Export MP4")
                        } else {
                            TextButton({ open(uri, false) }) { Text("Play") }
                            TextButton({ open(uri, true) }) { Text("Share") }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}
