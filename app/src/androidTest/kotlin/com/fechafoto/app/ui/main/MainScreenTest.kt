package com.fechafoto.app.ui.main

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.fechafoto.app.ui.theme.FechaFotoTheme
import org.junit.Rule
import org.junit.Test

class MainScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun emptyState_displaysSingleAndBatchButtons() {
        composeTestRule.setContent {
            FechaFotoTheme {
                MainScreen()
            }
        }

        composeTestRule.onNodeWithText("Elegir 1 foto").assertIsDisplayed()
        composeTestRule.onNodeWithText("Elegir varias fotos (en lote)").assertIsDisplayed()
    }
}
