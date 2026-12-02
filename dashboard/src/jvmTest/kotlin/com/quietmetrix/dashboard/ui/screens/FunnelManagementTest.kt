package com.quietmetrix.dashboard.ui.screens

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.quietmetrix.dashboard.api.ApiUser
import com.quietmetrix.dashboard.api.CreateFunnelRequest
import com.quietmetrix.dashboard.api.FunnelDto
import com.quietmetrix.dashboard.api.FunnelStepDto
import com.quietmetrix.dashboard.nav.WindowSizeClass
import com.quietmetrix.dashboard.theme.QuietMetrixTheme
import com.quietmetrix.dashboard.theme.ThemeMode
import com.quietmetrix.dashboard.viewmodel.DashboardState
import com.quietmetrix.dashboard.viewmodel.DashboardViewModel
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class FunnelManagementTest {
    private val sdkFunnel = FunnelDto(
        funnelKey = "signup", name = "Signup", source = "sdk", revision = 1,
        steps = listOf(FunnelStepDto("start", "opened"), FunnelStepDto("end", "saved")),
    )

    @Test
    fun sdkFunnelOffersEditingAndConfirmedDeletion() = runComposeUiTest {
        val vm = DashboardViewModel()
        setContent {
            QuietMetrixTheme(ThemeMode.Dark) {
                FunnelsTab(vm, DashboardState(user = ApiUser("owner", "owner@test.com", "developer"),
                    funnels = listOf(sdkFunnel.copy(revision = 100)), selectedFunnelKey = "signup"), WindowSizeClass.Expanded)
            }
        }
        onNodeWithText("Edit funnel").assertIsDisplayed().performClick()
        onNodeWithText("Funnel key").assertIsNotEnabled()
        onNodeWithText("Save changes").assertExists()
        onNodeWithText("Cancel").performClick()
        onNodeWithText("Archive").assertIsDisplayed().performClick()
        onNodeWithText("Archive funnel").assertExists()
        onNodeWithText("Cancel").performClick()
        onAllNodesWithText("Archive funnel").fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    @Test
    fun reviewerCannotEditOrDelete() = runComposeUiTest {
        val vm = DashboardViewModel()
        setContent {
            QuietMetrixTheme(ThemeMode.Dark) {
                FunnelsTab(vm, DashboardState(user = ApiUser("reviewer", "reviewer@test.com", "reviewer"),
                    funnels = listOf(sdkFunnel), selectedFunnelKey = "signup"), WindowSizeClass.Expanded)
            }
        }
        onNodeWithText("Edit funnel").assertDoesNotExist()
        onNodeWithText("Archive").assertDoesNotExist()
        onNodeWithText("View definition").assertExists()
    }

    @Test
    fun editorPrefillsExistingDefinitionAndKeepsItsKey() = runComposeUiTest {
        var saved: CreateFunnelRequest? = null
        setContent {
            QuietMetrixTheme(ThemeMode.Dark) {
                NewFunnelBuilderDialog(onDismiss = {}, onCreate = { saved = it }, initial = sdkFunnel)
            }
        }
        onNodeWithText("Name").performTextReplacement("New signup")
        onNodeWithText("Save changes").performClick()
        assertEquals("signup", saved?.funnelKey)
        assertEquals("New signup", saved?.name)
        assertEquals(sdkFunnel.steps, saved?.steps)
    }
}
