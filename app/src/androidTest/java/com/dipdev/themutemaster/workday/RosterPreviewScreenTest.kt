package com.dipdev.themutemaster.workday

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.dipdev.themutemaster.ui.screens.workday.RosterPreviewScreen
import org.junit.Rule
import org.junit.Test

class RosterPreviewScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun sampleReviewAndInvalidEdit() {
        compose.setContent {
            MaterialTheme { RosterPreviewScreen(onBack = {}, criticalError = false) }
        }
        compose.onNodeWithText("Try sample roster").performScrollTo().performClick()
        compose.onNodeWithText("Review roster").performScrollTo().performClick()
        compose.onNodeWithText("Review 3 dated rows").assertExists()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("2027-02-29 OFF")
        compose.onNodeWithText("Review 3 dated rows").assertDoesNotExist()
        compose.onNodeWithText("Review roster").performScrollTo().performClick()
        compose.onNodeWithText("Fix these entries first").assertExists()
        compose.onNodeWithText("Line 1: invalid calendar date.").assertExists()
    }
}
