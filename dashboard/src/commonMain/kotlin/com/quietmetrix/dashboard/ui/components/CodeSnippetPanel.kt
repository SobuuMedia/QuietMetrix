package com.quietmetrix.dashboard.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.quietmetrix.dashboard.api.ExperimentDto
import com.quietmetrix.dashboard.resources.Res
import com.quietmetrix.dashboard.resources.experiment_explain_action
import org.jetbrains.compose.resources.stringResource
import androidx.compose.material3.Text as MaterialText
import com.quietmetrix.dashboard.ui.components.SelectableText as Text

/** SDK language shown by [CodeSnippetPanel]. */
internal enum class SnippetLanguage { Kotlin, Swift, JavaScript }

/** Returns the SDK usage example for a language and experiment key. */
internal fun experimentSnippet(language: SnippetLanguage, experiment: ExperimentDto): String {
    fun quote(value: String) = value.replace("\\", "\\\\").replace("\"", "\\\"")
    val escaped = quote(experiment.key)
    val first = quote(experiment.variants.getOrNull(0)?.name ?: "variant_a")
    val second = quote(experiment.variants.getOrNull(1)?.name ?: "variant_b")
    if (experiment.configSchema >= 3 || experiment.mode != "legacy" || experiment.variants.size > 2 || experiment.runNumber > 1 || experiment.revision > 1) {
        val cases = experiment.variants.mapIndexed { index, variant -> "        \"${quote(variant.name)}\" -> Option${index + 1}()" }.joinToString("\n")
        return when (language) {
            SnippetLanguage.Kotlin -> "import com.quietmetrix.analytics.compose.NamedExperimentVariants\n\nNamedExperimentVariants(key = \"$escaped\", fallback = { DefaultView() }) { variantId ->\n    when (variantId) {\n$cases\n        else -> DefaultView()\n    }\n}"
            SnippetLanguage.Swift, SnippetLanguage.JavaScript -> "This experiment requires the named-variant API in a compatible QuietMetrix Kotlin Multiplatform SDK. Use resolveNamedExperiment, render decision.variantId, and call recordNamedExperimentExposure only after the content is displayed. See the Kotlin example."
        }
    }
    return when (language) {
        SnippetLanguage.Kotlin -> "import com.quietmetrix.analytics.getVariant\nimport com.quietmetrix.analytics.trackExperimentInteraction\n\nwhen (getVariant(\"$escaped\")) {\n    \"$second\" -> NewVariant()\n    else -> OriginalVariant() // \"$first\", or \"none\" if not enrolled\n}\ntrackExperimentInteraction(\"$escaped\")"
        SnippetLanguage.Swift -> "switch ExperimentsKt.getVariant(experimentKey: \"$escaped\") {\ncase \"$second\":\n    NewVariant { ExperimentsKt.trackExperimentInteraction(experimentKey: \"$escaped\") }\ndefault:\n    OriginalVariant() // \"$first\", or \"none\" if not enrolled\n}"
        SnippetLanguage.JavaScript -> "import { getVariant, trackExperimentInteraction } from \"@quietmetrix/sdk\";\n\nswitch (getVariant(\"$escaped\")) {\n  case \"$second\": showNewVariant(); break;\n  default: showOriginalVariant(); // \"$first\" or \"none\"\n}\ntrackExperimentInteraction(\"$escaped\");"
    }
}

/** Reusable language-switching experiment SDK example with an optional explanation action. */
@Composable
internal fun CodeSnippetPanel(experiment: ExperimentDto, onExplain: () -> Unit, modifier: Modifier = Modifier) {
    var language by remember(experiment.key) { mutableStateOf(SnippetLanguage.Kotlin) }
    DashboardCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SnippetLanguage.entries.forEach { option ->
                    TextButton(onClick = { language = option }, modifier = Modifier.handCursor(),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, if (language == option) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = if (language == option) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            contentColor = if (language == option) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)) {
                        MaterialText(option.label)
                    }
                }
            }
            Text(experimentSnippet(language, experiment), Modifier.horizontalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            if (LocalAiAccess.current.enabled) TextButton(onClick = onExplain, enabled = LocalAiAccess.current.available, modifier = Modifier.handCursor()) { MaterialText(stringResource(Res.string.experiment_explain_action)) }
        }
    }
}

/** User-facing label for a supported snippet language. */
private val SnippetLanguage.label: String
    get() = when (this) {
        SnippetLanguage.Kotlin -> "Kotlin Multiplatform"
        SnippetLanguage.Swift -> "Swift"
        SnippetLanguage.JavaScript -> "JavaScript"
    }
