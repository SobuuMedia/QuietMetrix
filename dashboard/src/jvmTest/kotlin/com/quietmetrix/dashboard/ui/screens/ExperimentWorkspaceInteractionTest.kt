package com.quietmetrix.dashboard.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.quietmetrix.dashboard.api.ApiUser
import com.quietmetrix.dashboard.api.CreateExperimentRequest
import com.quietmetrix.dashboard.api.ExperimentDto
import com.quietmetrix.dashboard.api.ExperimentResultsResponse
import com.quietmetrix.dashboard.api.ExperimentVariantResultDto
import com.quietmetrix.dashboard.api.TimeRange
import com.quietmetrix.dashboard.api.UpdateExperimentRequest
import com.quietmetrix.dashboard.api.VariantDto
import com.quietmetrix.dashboard.theme.QuietMetrixTheme
import com.quietmetrix.dashboard.theme.ThemeMode
import com.quietmetrix.dashboard.viewmodel.DashboardState
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ExperimentWorkspaceInteractionTest {
    private val draft = ExperimentDto("supporter", "Contextual supporter perk", screen = "supporter", goalEvent = "supporter_subscribed", goalLabel = "Supporter sign-ups",
        variants = listOf(VariantDto("a", 50, "Current supporter page", "The same supporter message for everyone."), VariantDto("b", 50, "Contextual perk", "A perk that relates to the current book.")))
    private val running = draft.copy(key = "add", name = "A clearer add-book button", status = "active", screen = "book_detail", startedAt = "2026-11-18T10:00:00", goalLabel = "Books added",
        variants = listOf(VariantDto("a", 50, "Current button"), VariantDto("b", 50, "Labeled button")))
    private val fixtures = listOf(draft, draft.copy(key="reminder",name="Reminder after reading",screen="currently_reading"), draft.copy(key="search",name="Helpful empty search",screen="search_list"),
        draft.copy(key="setup",name="Shorter reader setup",screen="reader_setup"), draft.copy(key="entry",name="First book, guided entry",screen="home"), running,
        draft.copy(key="reading",name="Prominent reading shortcut",status="shipped",selectedVariant="b",screen="home"))
    private fun state(e: ExperimentDto = draft) = DashboardState(user = ApiUser("admin", "admin@example.com", "admin"), currentProjectId = "project", experiments = fixtures, selectedExperimentKey = e.key)
    private fun result() = ExperimentResultsResponse(running, unit="installations", basis="since_revision_started", variants=listOf(ExperimentVariantResultDto("a",1240,247,247.0/1240),ExperimentVariantResultDto("b",1240,285,285.0/1240)))

    @Test fun draftMatchesApprovedHierarchyAndRendersDesktop() = runDesktopComposeUiTest(width=1436,height=950) {
        setContent { QuietMetrixTheme(ThemeMode.Dark) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal=38.dp)) { ExperimentWorkspaceContent(state()) } } }
        waitForIdle()
        onNodeWithText("What are you comparing?").assertExists()
        onNodeWithText("Current supporter page").assertExists()
        onNodeWithText("Start experiment").assertExists()
        onNodeWithText("Exposed installations").assertDoesNotExist()
        onNodeWithText("Not enough data yet").assertDoesNotExist()
        val output=File("build/test-results/experiment-workspace/draft-desktop.png");output.parentFile.mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(),"png",output)
    }

    @Test fun runningShowsRealCountsAndNoPrematureWinner() = runDesktopComposeUiTest(width=1436,height=950) {
        setContent { QuietMetrixTheme(ThemeMode.Dark) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal=38.dp)) { ExperimentWorkspaceContent(state(running).copy(experimentResults=result(),experimentResultsRange=TimeRange.Default)) } } }
        waitForIdle()
        onNodeWithText("2,480").assertExists()
        onNodeWithText("532").assertExists()
        onNodeWithText("+15.4%").assertExists()
        onNodeWithText("22.98%").assertExists()
        onNodeWithText("Labeled button is ahead. Keep collecting.").assertExists()
        onNodeWithText("There is not enough evidence to call a winner yet.").assertExists()
        val output=File("build/test-results/experiment-workspace/running-desktop.png");output.parentFile.mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(),"png",output)
    }

    @Test fun startRequiresAcknowledgmentAndWaitsForSuccessfulSave() = runDesktopComposeUiTest(width=1000,height=900) {
        var request: UpdateExperimentRequest? = null
        var finish: (() -> Unit)? = null
        setContent { QuietMetrixTheme(ThemeMode.Dark) { ExperimentWorkspaceContent(state(), ExperimentWorkspaceActions(update={_,r,done -> request=r;finish=done})) } }
        onNodeWithText("Start experiment").performClick()
        onAllNodesWithText("Start experiment")[1].assertIsNotEnabled()
        onNode(isToggleable()).performClick()
        onAllNodesWithText("Start experiment")[1].performClick()
        assertEquals("active",request?.status)
        onNodeWithText("Start this experiment?").assertExists()
        runOnIdle { finish!!() }
        onNodeWithText("Start this experiment?").assertDoesNotExist()
    }

    @Test fun searchAndFiltersSelectVisibleExperiments() = runDesktopComposeUiTest(width=1200,height=900) {
        var selected: String?=null
        setContent { QuietMetrixTheme(ThemeMode.Dark) { ExperimentWorkspaceContent(state(),ExperimentWorkspaceActions(select={selected=it})) } }
        onNodeWithTag("experiment-search").performTextInput("add-book")
        waitForIdle()
        assertEquals("add",selected)
        onNodeWithTag("experiment-list-supporter").assertDoesNotExist()
        onNodeWithTag("experiment-list-add").assertExists()
        onNodeWithTag("experiment-search").performTextReplacement("no such experiment")
        onAllNodesWithText("No matching experiments.").assertCountEquals(2)
    }

    @Test fun readOnlyAndCompactLayoutPreserveVisibilityWithoutWriteActions() = runDesktopComposeUiTest(width=390,height=1000) {
        setContent { QuietMetrixTheme(ThemeMode.Dark) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal=16.dp)) { ExperimentWorkspaceContent(state().copy(user=ApiUser("reviewer","reader@example.com","reviewer"))) } } }
        waitForIdle()
        onNodeWithText("Start experiment").assertDoesNotExist()
        onNodeWithText("New experiment").assertDoesNotExist()
        onNodeWithText("What are you comparing?").assertExists()
        val output=File("build/test-results/experiment-workspace/draft-mobile.png");output.parentFile.mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(),"png",output)
    }

    @Test fun creatingExposureOnlyDraftAndEditingFiveVariantsUseRealRequests() = runDesktopComposeUiTest(width=1200,height=950) {
        var created: CreateExperimentRequest? = null
        var updated: UpdateExperimentRequest? = null
        setContent { QuietMetrixTheme(ThemeMode.Dark) { ExperimentWorkspaceContent(state(), ExperimentWorkspaceActions(
            create={ request, done -> created=request;done() }, update={ _, request, done -> updated=request;done() },
        )) } }
        onNodeWithText("New experiment").performClick()
        onNodeWithText("Create").assertIsNotEnabled()
        onNodeWithText("Name").performTextInput("A simpler welcome")
        onNodeWithText("Create").performClick()
        assertEquals("A simpler welcome", created?.name)
        assertNull(created?.goalEvent)
        assertTrue(isValidExperimentKey(created!!.key))
        assertEquals("Current version", created!!.variants!![0].label)
        onNodeWithText("Edit variants").performClick()
        repeat(3) { onNodeWithText("Add option").performScrollTo().performClick() }
        onNodeWithText("Add option").assertDoesNotExist()
        onNodeWithText("Split equally").performScrollTo().performClick()
        onNodeWithText("Save changes").performClick()
        assertEquals(5, updated?.variants?.size)
        assertEquals(100, updated?.variants?.sumOf { it.weight })
        assertEquals(0, updated?.expectedRevision)
    }


    @Test fun lightThemeRendersReadableResults() = runDesktopComposeUiTest(width=1436,height=950) {
        setContent { QuietMetrixTheme(ThemeMode.Light) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal=38.dp)) { ExperimentWorkspaceContent(state(running).copy(experimentResults=result(),experimentResultsRange=TimeRange.Default)) } } }
        waitForIdle()
        onNodeWithText("+15.4%").assertExists()
        val output=File("build/test-results/experiment-workspace/running-light.png");output.parentFile.mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(),"png",output)
    }

}
