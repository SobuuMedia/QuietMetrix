package com.quietmetrix.dashboard.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.quietmetrix.dashboard.api.VariantDto
import com.quietmetrix.dashboard.theme.QuietMetrixTheme
import com.quietmetrix.dashboard.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ExperimentAllocationInteractionTest {
    @Suppress("DEPRECATION")
    @Test fun addingFiveOptionsAndSplittingEquallyProducesValidAllocation() = runComposeUiTest {
        var captured = listOf(VariantDto("a", 50), VariantDto("b", 50))
        setContent {
            var variants by remember { mutableStateOf(captured) }
            QuietMetrixTheme(ThemeMode.Dark) {
                Column { VariantAllocationEditor(variants, { variants = it; captured = it }) }
            }
        }
        repeat(3) { onNodeWithText("Add option").performClick() }
        onNodeWithText("Add option").assertDoesNotExist()
        onNodeWithText("Split equally").performClick()
        assertEquals(5, captured.size)
        assertTrue(captured.all { it.weight == 20 })
        assertTrue(validVariantAllocation(captured))
    }
}
