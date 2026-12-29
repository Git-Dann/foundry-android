package uk.co.gitwork.foundry.atlas

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.model.AtlasEvidence
import uk.co.gitwork.foundry.core.model.AtlasPrompt
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.PageMargin

/**
 * A short answer to what someone asked Atlas, written by Gemini Nano on the phone from the passages
 * Atlas found, so nobody has to read six of them for one date. The passages stay on screen under it:
 * they're the record, this is only a reading of them, and nothing leaves the phone. It stays empty on
 * a phone without Gemini Nano, or when the passages don't answer the question.
 */
@Stable
class AtlasReading {
    var answer by mutableStateOf("")
        private set
    var isWriting by mutableStateOf(false)
        private set

    val isShown: Boolean get() = isWriting || answer.isNotEmpty()

    suspend fun write(question: String, client: String, passages: List<AtlasEvidence>?) {
        answer = ""
        isWriting = false
        if (passages.isNullOrEmpty()) return
        try {
            writer(AtlasPrompt.write(question, client, passages)).collect { words ->
                isWriting = true
                answer = AtlasPrompt.shown(words)
            }
        } finally {
            isWriting = false
        }
    }

    companion object {
        /** The words so far, each longer than the last. Tests put their own here. */
        internal var writer: (String) -> Flow<String> = ::onDevice

        private fun onDevice(prompt: String): Flow<String> = flow {
            val model = Generation.getClient()
            try {
                // Only when it's already on the phone: a question shouldn't start a large download.
                if (model.checkStatus() != FeatureStatus.AVAILABLE) return@flow
                emit("")
                var words = ""
                model.generateContentStream(generateContentRequest(TextPart(prompt)) { temperature = 0.2f }).collect { part ->
                    words += part.candidates.firstOrNull()?.text.orEmpty()
                    emit(words)
                }
            } catch (_: GenAiException) {
                // Declined, busy, or not on this phone: the passages answer for themselves.
            } finally {
                model.close()
            }
        }

        internal val none: (String) -> Flow<String> = { emptyFlow() }
    }
}

@Composable
fun ShortAnswer(reading: AtlasReading, modifier: Modifier = Modifier) = Column(modifier.padding(horizontal = PageMargin)) {
    Card(Modifier.fillMaxWidth(), MaterialTheme.shapes.extraLarge, CardDefaults.cardColors(containerColor = FoundryTheme.card)) {
        Column(Modifier.padding(20.dp).animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AtlasMark(size = 28.dp, isLive = reading.isWriting)
                Text("Atlas", style = MaterialTheme.typography.titleMediumEmphasized)
            }
            SelectionContainer {
                Text(
                    reading.answer.ifEmpty { "Reading what it found\u2026" }, Modifier.semantics { if (!reading.isWriting) liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge, color = if (reading.answer.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
    // Gemini's own mark, and only for what Gemini did.
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        Image(painterResource(R.drawable.brand_gemini), null, Modifier.size(16.dp))
        Text("Written on this phone by Gemini Nano from what\u2019s below. Check anything important.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
