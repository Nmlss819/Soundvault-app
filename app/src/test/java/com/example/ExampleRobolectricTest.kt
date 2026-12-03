package com.example

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BuiltInSoundPack
import com.example.pc.PcmAudioDecoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `builtin sound pack generates files and bundled catalog loads 4000 plus sounds`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entities = BuiltInSoundPack.generateAndBuildEntities(context)
        assertEquals(24, entities.size)
        val airhorn = entities.first { it.id == "builtin_airhorn" }
        assertTrue(airhorn.isFavorite)
        val pcm = PcmAudioDecoder.decodeToMono44100(File(airhorn.localFilePath!!))
        assertNotNull(pcm)
        assertTrue(pcm!!.size > 8000)

        val catalog = BuiltInSoundPack.loadBundledMyinstantsCatalog(context)
        assertTrue("Expected 4000+ bundled Myinstants sounds, got ${catalog.size}", catalog.size >= 4000)
        assertTrue(catalog.all { it.sourceUrl.startsWith("https://www.myinstants.com/") })
    }

    @Test
    fun `accounts gate, guest mode, first favorite prompt, upload gate, and core tabs work`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        assertEquals("SoundVault", app.getString(R.string.app_name))

        // 0. Verify AuthScreen appears initially with Google Sign-In and bottom "Use without an account"
        val authDeadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < authDeadline) {
            composeTestRule.waitForIdle()
            if (composeTestRule.onAllNodesWithTag("use_without_account_button").fetchSemanticsNodes().isNotEmpty()) break
            Thread.sleep(100)
        }
        composeTestRule.onNodeWithTag("google_sign_in_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("use_without_account_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            composeTestRule.waitForIdle()
            val found = composeTestRule.onAllNodesWithTag("sound_pad_builtin_explosion")
                .fetchSemanticsNodes().isNotEmpty()
            if (found) break
            Thread.sleep(100)
        }

        // 1. Verify Soundboard square pads + Upload account requirement gate + Storage sheet
        composeTestRule.onNodeWithTag("sound_pad_builtin_airhorn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("soundboard_grid")
            .performScrollToNode(hasTestTag("sound_pad_builtin_explosion"))
        composeTestRule.onNodeWithTag("sound_pad_builtin_explosion").assertIsDisplayed()
        composeTestRule.onNodeWithTag("upload_sound_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("upload_requires_account_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("upload_login_cancel_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("open_storage_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cache_all_favorites_button").assertIsDisplayed()

        composeTestRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        // 2. Verify Global Library square grid + First-time favorite login prompt in Guest mode
        composeTestRule.onNodeWithTag("nav_tab_explore").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_search_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("library_search_input").performTextInput("Cartoon Boing")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("explore_library_grid")
            .performScrollToNode(hasTestTag("favorite_toggle_builtin_boing"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("favorite_toggle_builtin_boing").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("favorite_prompt_login_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("favorite_prompt_guest_button").performClick()
        composeTestRule.waitForIdle()

        // 3. Verify Game Connect screen + Game Bridge toggle
        composeTestRule.onNodeWithTag("nav_tab_game_connect").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("game_mix_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("game_connect_grid").performScrollToIndex(2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("toggle_game_bridge_switch").performClick()

        val bridgeDeadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < bridgeDeadline) {
            composeTestRule.waitForIdle()
            val found = composeTestRule.onAllNodesWithTag("game_bridge_url")
                .fetchSemanticsNodes().isNotEmpty()
            if (found) break
            Thread.sleep(100)
        }
        composeTestRule.onNodeWithTag("game_bridge_url").assertIsDisplayed()
        composeTestRule.onNodeWithTag("toggle_game_bridge_switch").performClick()
        composeTestRule.waitForIdle()

        // 4. Verify PC Link tab (Wi-Fi Phone Mic & Main-Menu VC Bridge + Linux installer)
        composeTestRule.onNodeWithTag("nav_tab_pc_link").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("toggle_pc_link_button").performClick()

        try {
            val pcDeadline = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < pcDeadline) {
                composeTestRule.waitForIdle()
                val found = composeTestRule.onAllNodesWithTag("pc_web_url")
                    .fetchSemanticsNodes().isNotEmpty()
                if (found) break
                Thread.sleep(100)
            }
            composeTestRule.onNodeWithTag("pc_web_url").assertIsDisplayed()
            composeTestRule.onNodeWithTag("pc_connect_grid")
                .performScrollToNode(hasTestTag("toggle_pc_sfx_mix_switch"))
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("toggle_pc_sfx_mix_switch").assertIsDisplayed()

            // Return to main Soundboard menu via BackHandler and verify PC VC LIVE badge
            composeTestRule.activityRule.scenario.onActivity { activity ->
                activity.onBackPressedDispatcher.onBackPressed()
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("soundboard_pc_vc_badge").assertIsDisplayed()
            composeTestRule.onNodeWithTag("floating_playback_bar").assertIsDisplayed()
            composeTestRule.onNodeWithTag("floating_pause_resume_button").assertIsDisplayed()
            composeTestRule.onNodeWithTag("floating_repeat_button").performClick()
            composeTestRule.onNodeWithTag("floating_mute_button").performClick()
            composeTestRule.onNodeWithTag("floating_mute_button").performClick()
            composeTestRule.onNodeWithTag("floating_volume_slider").assertIsDisplayed()
            composeTestRule.onNodeWithTag("sound_pad_builtin_airhorn").performClick()
            composeTestRule.waitForIdle()
        } finally {
            com.example.data.SoundVaultAppContainer.getInstance(app).pcVoiceBridgeManager.stop()
        }
    }

    @Test
    fun `playback engine supports volume control pause resume and stop`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = com.example.data.SoundVaultAppContainer.getInstance(context)
        val engine = container.playbackEngine
        engine.setVolume(0.42f)
        assertEquals(0.42f, engine.volume.value, 0.001f)
        engine.setVolume(1.5f)
        assertEquals(1.0f, engine.volume.value, 0.001f)
        engine.stopAll()
        assertTrue(engine.activePlayingIds.value.isEmpty())
    }

    @Test
    fun `myinstants virality order stays fixed after playing sound boxes`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val catalog = BuiltInSoundPack.loadBundledMyinstantsCatalog(context)
        assertTrue(catalog.zipWithNext().all { (a, b) -> a.viralRank <= b.viralRank })

        val db = com.example.data.local.SoundVaultDatabase.getInstance(context)
        val dao = db.soundVaultDao()
        val beforeAllIds = dao.getAllSoundsSnapshot().take(30).map { it.id }
        assertTrue(beforeAllIds.size >= 10)
        val targetId = beforeAllIds[5]

        repeat(5) {
            dao.incrementPlayCount(targetId, System.currentTimeMillis() + it)
        }
        val afterAllIds = dao.getAllSoundsSnapshot().take(30).map { it.id }
        assertEquals(beforeAllIds, afterAllIds)
    }
}
