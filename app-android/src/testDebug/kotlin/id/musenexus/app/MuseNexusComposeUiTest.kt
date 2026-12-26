package id.musenexus.app

import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musenexus.app.ui.navigation.MuseNexusApp
import id.musenexus.app.ui.theme.MuseNexusTheme
import id.musenexus.domain.model.AppPreferences
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "in-rID-w412dp-h915dp-xxhdpi")
class MuseNexusComposeUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun navTab(label: String): SemanticsMatcher =
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Test
    fun onboardingSkipReachesFourTabShellAndNavigatesScreensIndonesian() {
        val container = FakeAppContainer(initialPreferences = AppPreferences(hasCompletedOnboarding = false))

        composeTestRule.setContent {
            val prefs by container.appPreferencesRepository.preferences
                .collectAsStateWithLifecycle(initialValue = AppPreferences(hasCompletedOnboarding = false))
            MuseNexusTheme {
                MuseNexusApp(container = container, preferences = prefs)
            }
        }

        // SCR-01 Onboarding visible (values/strings.xml default Indonesian)
        composeTestRule.onNodeWithText("Selamat datang di MUSE NEXUS").assertIsDisplayed()
        composeTestRule.onNodeWithText("Jelajahi Offline (Lewati)").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // SCR-02 Chat List visible with all 4 bottom navigation tabs
        composeTestRule.onNodeWithText("Percakapan").assertIsDisplayed()
        composeTestRule.onNode(navTab("Chat")).assertIsDisplayed()
        composeTestRule.onNode(navTab("Multi-Run")).assertIsDisplayed()
        composeTestRule.onNode(navTab("Agent")).assertIsDisplayed()
        composeTestRule.onNode(navTab("Pengaturan")).assertIsDisplayed()

        // SCR-04 Multi-Run Hub
        composeTestRule.onNode(navTab("Multi-Run")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Multi-Run Hub").assertIsDisplayed()

        // SCR-07 Agents & Presets
        composeTestRule.onNode(navTab("Agent")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Agent & Preset").assertIsDisplayed()

        // SCR-12 Settings -> SCR-09 Provider Registry
        composeTestRule.onNode(navTab("Pengaturan")).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Provider & Keystore Vault").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Provider Registry").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w412dp-h915dp-xxhdpi")
    fun onboardingRendersEnglishResourcesWhenEnglishLocaleActive() {
        val container = FakeAppContainer(initialPreferences = AppPreferences(hasCompletedOnboarding = false))

        composeTestRule.setContent {
            val prefs by container.appPreferencesRepository.preferences
                .collectAsStateWithLifecycle(initialValue = AppPreferences(hasCompletedOnboarding = false))
            MuseNexusTheme {
                MuseNexusApp(container = container, preferences = prefs)
            }
        }

        composeTestRule.onNodeWithText("Welcome to MUSE NEXUS").assertIsDisplayed()
        composeTestRule.onNodeWithText("Explore Offline (Skip)").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Conversations").assertIsDisplayed()
    }
}
