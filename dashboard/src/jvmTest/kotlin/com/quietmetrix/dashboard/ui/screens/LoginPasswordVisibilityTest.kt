package com.quietmetrix.dashboard.ui.screens

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import com.quietmetrix.dashboard.theme.QuietMetrixTheme
import com.quietmetrix.dashboard.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

@OptIn(ExperimentalTestApi::class)
class LoginPasswordVisibilityTest {
    @Test fun revealsAndHidesWithoutChangingSubmittedPassword() = runComposeUiTest {
        var submitted: Pair<String, String>? = null
        setContent { QuietMetrixTheme(ThemeMode.Dark) { LoginScreen { email, password -> submitted = email to password } } }
        val password = hasSetTextAction() and hasText("Password")
        onNodeWithText("Email").performTextInput("owner@example.test")
        onNode(password).performTextInput("correct horse")
        fun displayedPassword(): String {
            val layouts = mutableListOf<TextLayoutResult>()
            onNode(password).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.last().layoutInput.text.text
        }
        assertNotEquals("correct horse", displayedPassword())
        onNodeWithText("Show password").assertDoesNotExist()
        onNodeWithContentDescription("Show password").performClick()
        assertEquals("correct horse", displayedPassword())
        onNodeWithContentDescription("Hide password").performClick()
        assertNotEquals("correct horse", displayedPassword())
        onNode(hasText("Sign in") and hasClickAction()).performClick()
        assertEquals("owner@example.test" to "correct horse", submitted)
    }

    @Test fun visibilityControlDisabledDuringLogin() = runComposeUiTest {
        setContent { QuietMetrixTheme(ThemeMode.Dark) { LoginScreen(loading = true, onLogin = { _, _ -> }) } }
        onNodeWithContentDescription("Show password").assertIsNotEnabled()
    }
}
