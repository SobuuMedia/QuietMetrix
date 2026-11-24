package com.quietmetrix.dashboard.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import com.quietmetrix.dashboard.api.ApiUser
import com.quietmetrix.dashboard.theme.LocalThemeModeSetter
import com.quietmetrix.dashboard.theme.QuietMetrixTheme
import com.quietmetrix.dashboard.theme.ThemeMode
import com.quietmetrix.dashboard.viewmodel.DashboardState
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class McpAdminSettingsInteractionTest {
    private val label = "Allow MCP admin actions"

    @Test
    fun adminCanRequestOptInButTheDisplayWaitsForTheServer() = runComposeUiTest {
        var requested: Boolean? = null
        setContent {
            SettingsTestTheme(ThemeMode.Dark) {
                SettingsContent(
                    state = DashboardState(user = ApiUser("admin", "admin@example.com"), mcpSettingsLoaded = true),
                    onCheckConnection = {}, onRefresh = {}, onCreateToken = { _, _, _ -> },
                    onRevokeToken = {}, onDemoMode = {}, onRetryTokens = {}, onMcpAdminEnabled = { requested = it },
                )
            }
        }
        onNodeWithContentDescription(label).performScrollTo().assertIsOff().performClick()
        assertEquals(true, requested)
        onNodeWithContentDescription(label).assertIsOff()
        val preview = File("build/reports/mcp-admin-settings.png").also { it.parentFile.mkdirs() }
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", preview)
    }

    @Test
    fun anUnloadedSettingCannotBeEnabled() = runComposeUiTest {
        setContent {
            SettingsTestTheme(ThemeMode.Light) {
                SettingsContent(
                    state = DashboardState(user = ApiUser("admin", "admin@example.com")),
                    onCheckConnection = {}, onRefresh = {}, onCreateToken = { _, _, _ -> },
                    onRevokeToken = {}, onDemoMode = {}, onRetryTokens = {},
                )
            }
        }
        onNodeWithContentDescription(label).assertIsNotEnabled()
    }

    @Test
    fun reviewersCannotDelegateAdminPermission() = runComposeUiTest {
        setContent {
            SettingsTestTheme(ThemeMode.Dark) {
                SettingsContent(
                    state = DashboardState(user = ApiUser("reviewer", "reviewer@example.com", "reviewer"), mcpSettingsLoaded = true),
                    onCheckConnection = {}, onRefresh = {}, onCreateToken = { _, _, _ -> },
                    onRevokeToken = {}, onDemoMode = {}, onRetryTokens = {},
                )
            }
        }
        onNodeWithContentDescription(label).assertDoesNotExist()
    }
}

@Composable
private fun SettingsTestTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    QuietMetrixTheme(mode) {
        CompositionLocalProvider(LocalThemeModeSetter provides {}) { content() }
    }
}
