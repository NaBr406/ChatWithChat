package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cn.nabr.chatwithchat.R
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ComposerActionMenuInstrumentedTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun attachmentMenuStaysAboveComposerAndCanOpenSkillPicker() {
        compose.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                ChatComposer(availableTextSkills = emptyList())
            }
        }

        val context = compose.activity
        val attachmentButton = compose.onNodeWithContentDescription(context.getString(R.string.attach_file))
        val buttonTop = attachmentButton.fetchSemanticsNode().layoutInfo.coordinates.positionOnScreen().y
        attachmentButton.performClick()

        compose.onNodeWithText(context.getString(R.string.choose_image)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.choose_document)).assertIsDisplayed()
        val cameraItem = compose.onNodeWithText(context.getString(R.string.take_photo)).assertIsDisplayed()
        val cameraCoordinates = cameraItem.fetchSemanticsNode().layoutInfo.coordinates
        assertTrue(cameraCoordinates.positionOnScreen().y + cameraCoordinates.size.height <= buttonTop)

        compose.onNodeWithText(context.getString(R.string.invoke_skill)).performClick()
        compose.onNodeWithText(context.getString(R.string.skill_no_available)).assertIsDisplayed()
        cameraItem.assertDoesNotExist()
    }
}
