@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package ca.mslab.forge.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ca.mslab.forge.data.*
import ca.mslab.forge.ui.theme.AuraShapes
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.UUID

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler

@Composable
internal fun QuestionGallery(model: ConnectionViewModel, pending: String, q: InputQuestion, enabled: Boolean) {
    val byId = (q.images + q.options.flatMap { it.images }).associateBy { it.text("id") }
    val groups = q.imageGroups.map { group -> group.strings("image_ids").mapNotNull(byId::get) }
    groups.forEach { images ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            images.forEach { image ->
                Column(Modifier.weight(1f)) {
                    q.options.firstOrNull { image in it.images }?.let { Text(it.label, style = MaterialTheme.typography.labelLarge) }
                    QuestionImages(model, pending, q.id, listOf(image), enabled)
                }
            }
        }
    }
    QuestionImages(model, pending, q.id, q.images - groups.flatten().toSet(), enabled)
}

@Composable
internal fun QuestionImages(model: ConnectionViewModel, pending: String, q: String, images: List<JsonObject>, enabled: Boolean) {
    images.forEach { image ->
        val id = image.text("id") ?: return@forEach
        key(pending, q, id) {
            val label = image.text("label") ?: image.text("alt") ?: "Question image"
            var failed by remember { mutableStateOf(false) }
            var retry by remember { mutableIntStateOf(0) }
            val bitmap by produceState<Triple<androidx.compose.ui.graphics.ImageBitmap, Int, Int>?>(null, retry) {
                failed = false
                try {
                    val bytes = model.server.questionImage(pending, q, id)
                    value = withContext(Dispatchers.Default) {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                        require(opts.outWidth.toLong() * opts.outHeight in 1L..16_000_000L)
                        val width = opts.outWidth
                        val height = opts.outHeight
                        opts.inJustDecodeBounds = false
                        opts.inSampleSize = 1
                        while (maxOf(width, height) / opts.inSampleSize > 1536) opts.inSampleSize *= 2
                        Triple(requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)).asImageBitmap(), width, height)
                    }
                } catch (e: Exception) { currentCoroutineContext().ensureActive(); failed = true }
            }
            Text(label, style = MaterialTheme.typography.labelMedium)
            val decoded = bitmap
            if (failed) {
                val browser = LocalUriHandler.current
                Text("Missing image · review before answering", color = MaterialTheme.colorScheme.error)
                TextButton({ retry++ }) { Text("Retry") }
                TextButton({ runCatching { browser.openUri(model.serverUrl.trimEnd('/') + "/t/" + model.task?.id) } }) { Text("Review on Web") }
            } else if (decoded == null) LinearProgressIndicator()
            else {
                val (img, sourceWidth, sourceHeight) = decoded
                var marking by remember { mutableStateOf(false) }
                var start by remember { mutableStateOf(Offset.Zero) }
                var end by remember { mutableStateOf(Offset.Zero) }
                var comment by remember { mutableStateOf("") }
                val color = MaterialTheme.colorScheme.primary
                val left = minOf(start.x, end.x)
                val top = minOf(start.y, end.y)
                val w = kotlin.math.abs(start.x - end.x)
                val h = kotlin.math.abs(start.y - end.y)
                Box(Modifier.fillMaxWidth().aspectRatio(sourceWidth.toFloat() / sourceHeight)) {
                    Image(img, label, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds)
                    if (marking) Canvas(Modifier.matchParentSize().pointerInput(id) {
                        fun relative(p: Offset) = Offset((p.x / size.width).coerceIn(0f,1f), (p.y / size.height).coerceIn(0f,1f))
                        detectDragGestures(onDragStart = { start = relative(it); end = start }) { change, _ ->
                            change.consume()
                            end = relative(change.position)
                        }
                    }) {
                        drawRect(color, Offset(left * size.width, top * size.height),
                            androidx.compose.ui.geometry.Size(w * size.width, h * size.height), style = Stroke(3.dp.toPx()))
                    }
                }
                TextButton({ marking = !marking }, enabled = enabled) { Text(if (marking) "Cancel region" else "Mark region") }
                if (marking) {
                    OutlinedTextField(comment, { comment = it.take(500) }, label = { Text("Drag a box and comment") })
                    TextButton({
                        val annotation = buildJsonObject {
                            put("image_id", id); put("image_width", sourceWidth); put("image_height", sourceHeight)
                            put("x", (left * sourceWidth).toInt()); put("y", (top * sourceHeight).toInt())
                            put("width", (w * sourceWidth).toInt()); put("height", (h * sourceHeight).toInt())
                            put("comment", comment.trim())
                        }
                        model.inputs.evidence(q) { it.copy(annotations = it.annotations + annotation) }
                        marking = false; comment = ""; end = start
                    }, enabled = enabled && comment.isNotBlank() && w * sourceWidth >= 1 && h * sourceHeight >= 1 &&
                        (model.inputs.answers[q]?.annotations?.size ?: 0) < 8) { Text("Add region") }
                }
            }
        }
    }
}

@Composable
internal fun AnswerFiles(model: ConnectionViewModel, pending: String, question: InputQuestion, answer: QuestionAnswer?, enabled: Boolean) {
    val id = question.id
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.uploadAnswerFile(pending, id, uri)
    }
    answer?.annotations?.forEach { mark ->
        TextButton({ model.inputs.evidence(id) { it.copy(annotations = it.annotations - mark) } }, enabled = enabled) {
            Text("Remove region · " + mark.text("comment"))
        }
    }
    answer?.attachments?.forEach { file ->
        TextButton({ model.inputs.evidence(id) { it.copy(attachments = it.attachments - file) } }, enabled = enabled) {
            Text("Remove · " + file.text("name"))
        }
    }
    TextButton({ picker.launch(arrayOf("*/*")) }, enabled = enabled && model.inputs.enabled &&
        model.inputs.answers.values.sumOf { it.attachments.size } < MAX_ATTACHMENTS) { Text("Choose and upload answer file") }
}
