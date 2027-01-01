package com.mecres.smsorganizer.messages

import com.mecres.smsorganizer.model.REACTIONS
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import com.mecres.smsorganizer.model.SendState
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import com.mecres.smsorganizer.model.Attachment
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConversationScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun conversation(scam: Boolean) = Conversation(
        7, "+15550100", "Asha", List(40) { ConversationMessage(40L - it, "message ${40 - it}", 1_000, true, false, scam && it == 0) },
    )

    @Test fun topBarHasCallAndKeepsBlockInTheMenu() {
        var called = 0
        var blocked = 0
        compose.setContent { ConversationScreen(conversation(scam = false), onCall = { called++ }, onBlock = { blocked++ }) }
        compose.onNodeWithTag("bubble_40").assertIsDisplayed()
        compose.onNodeWithTag("conversation_back").assertDoesNotExist()
        compose.onNodeWithTag("block").assertDoesNotExist()
        compose.onNodeWithTag("call").assertIsDisplayed().performClick()
        compose.onNodeWithTag("conversation_more").performClick()
        compose.onNodeWithTag("block").performClick()
        compose.onNodeWithTag("block_confirm").performClick()
        assertThat(called).isEqualTo(1)
        assertThat(blocked).isEqualTo(1)
    }

    @Test fun groupHasNeitherCallNorMenu() {
        compose.setContent { ConversationScreen(conversation(scam = false)) }
        compose.onNodeWithTag("call").assertDoesNotExist()
        compose.onNodeWithTag("conversation_more").assertDoesNotExist()
    }

    @Test fun onlyPhoneNumbersCanBeCalled() {
        assertThat(isCallable("+91 98765-43210")).isTrue()
        assertThat(isCallable("(555) 010-0100")).isTrue()
        assertThat(isCallable("VM-HDFCBK")).isFalse()
        assertThat(isCallable("5550100,5550101")).isFalse()
        assertThat(isCallable("")).isFalse()
    }

    @Test fun scamThreadShowsTheWarning() {
        compose.setContent { ConversationScreen(conversation(scam = true)) }
        compose.onNodeWithTag("scam_banner").assertIsDisplayed()
    }

    @Test fun sendStaysVisibleInAShortWindowWithALongDraftAndAScamBanner() {
        var sent = 0
        compose.setContent {
            Box(Modifier.requiredSize(360.dp, 260.dp).testTag("window")) {
                ConversationScreen(conversation(scam = true), reply = "line\n".repeat(10), onSend = { sent++ })
            }
        }
        compose.onNodeWithTag("send").assertIsDisplayed().performClick()
        val window = compose.onNodeWithTag("window").fetchSemanticsNode().boundsInRoot
        assertThat(compose.onNodeWithTag("send").fetchSemanticsNode().boundsInRoot.bottom).isAtMost(window.bottom)
        assertThat(sent).isEqualTo(1)
    }

    @Test fun aFailedMessageOffersRetryAndASenderNameCannotBeAnswered() {
        var retried = 0L
        val failed = Conversation(7, "VM-HDFCBK", "Bank", listOf(ConversationMessage(3, "x", 1_000, false, false, false, SendState.FAILED)))
        compose.setContent { ConversationScreen(failed, canReply = false, onRetry = { retried = it }) }
        compose.onNodeWithTag("retry_3").performClick()
        compose.onNodeWithTag("cant_reply").assertExists()
        compose.onNodeWithTag("send").assertDoesNotExist()
        assertThat(retried).isEqualTo(3L)
    }

    @Test fun attachOffersCameraAndGallery() {
        var camera = 0
        var gallery = 0
        compose.setContent { ConversationScreen(conversation(scam = false), onCamera = { camera++ }, onAttach = { gallery++ }) }
        compose.onNodeWithTag("attach").performClick()
        compose.onNodeWithTag("attach_camera").performClick()
        compose.onNodeWithTag("attach").performClick()
        compose.onNodeWithTag("attach_gallery").performClick()
        compose.waitForIdle()
        assertThat(camera to gallery).isEqualTo(1 to 1)
    }

    @Test fun theAttachSheetMarksPictureMessagesAsBetaAboveTheButtons() {
        compose.setContent { ConversationScreen(conversation(scam = false)) }
        compose.onNodeWithTag("attach").performClick()
        compose.onNodeWithTag("mms_beta_badge").assertIsDisplayed()
        compose.onNodeWithTag("mms_beta").assertIsDisplayed()
        // The buttons stay reachable below the note.
        compose.onNodeWithTag("attach_camera").assertIsDisplayed()
        compose.onNodeWithTag("attach_gallery").assertIsDisplayed()
    }

    @Test fun theBetaNoteStaysOnScreenOnASmallPhoneWithLargeText() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                Box(Modifier.requiredSize(320.dp, 480.dp)) { ConversationScreen(conversation(scam = false)) }
            }
        }
        compose.onNodeWithTag("attach").performClick()
        compose.onNodeWithTag("mms_beta").assertIsDisplayed()
        compose.onNodeWithTag("attach_camera").performScrollTo().assertIsDisplayed()
    }

    @Test fun aChosenPhotoShowsItsSizeAndSendStaysVisible() {
        compose.setContent {
            Box(Modifier.requiredSize(360.dp, 260.dp)) {
                ConversationScreen(conversation(scam = true), photo = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).asImageBitmap(), photoSize = megabytes(241_172))
            }
        }
        compose.onNodeWithTag("photo_size").assertIsDisplayed()
        compose.onNodeWithTag("send").assertIsDisplayed()
    }

    @Test fun aPictureBeingSentShowsItsSizeAndAMovingBar() {
        val sending = ConversationMessage(-5, "", 1_000, false, false, false, SendState.SENDING, attachments = listOf(Attachment(1, "image/jpeg", "a.jpg", 1_048_576)))
        compose.setContent { ConversationScreen(Conversation(7, "+15550100", "Asha", listOf(sending))) }
        compose.onNodeWithTag("progress_-5").assertExists()
        compose.onNodeWithText(megabytes(1_048_576), substring = true).assertExists()
    }

    @Test fun holdingTheMicrophoneRecordsAndLettingGoKeepsIt() {
        val events = mutableListOf<String>()
        compose.setContent {
            ConversationScreen(conversation(scam = false), voice = VoiceControls(VoiceState(), { events += "start" }, { events += "stop $it" }), onSend = { events += "send" })
        }
        compose.onNodeWithTag("record").performTouchInput { down(center); advanceEventTime(1_000); up() }
        compose.waitForIdle()
        assertThat(events).containsExactly("start", "stop true", "send").inOrder()
    }

    @Test fun slidingLeftThrowsTheRecordingAwayAndSlidingUpLocksIt() {
        val events = mutableListOf<String>()
        val voice = VoiceControls(VoiceState(), { events += "start" }, { events += "stop $it" })
        compose.setContent { ConversationScreen(conversation(scam = false), voice = voice, onSend = { events += "send" }) }
        compose.onNodeWithTag("record").performTouchInput { down(center); advanceEventTime(500); moveBy(androidx.compose.ui.geometry.Offset(-600f, 0f)); up() }
        compose.waitForIdle()
        assertThat(events).containsExactly("start", "stop false").inOrder()
        events.clear()
        compose.onNodeWithTag("record").performTouchInput { down(center); advanceEventTime(500); moveBy(androidx.compose.ui.geometry.Offset(0f, -600f)); up() }
        compose.waitForIdle()
        assertThat(events).containsExactly("start") // still recording
    }

    @Test fun anUnsentVoiceMessageCanBePlayedDeletedAndSent() {
        val events = mutableListOf<String>()
        val voice = VoiceControls(VoiceState(draft = VoiceNote(7, 21_000)), onDiscard = { events += "discard" }, onToggle = { events += "play $it" }, onSpeed = { events += "speed" })
        compose.setContent {
            Box(Modifier.requiredSize(360.dp, 260.dp)) { ConversationScreen(conversation(scam = false), voice = voice, onSend = { events += "send" }) }
        }
        compose.onNodeWithTag("voice_size").assertIsDisplayed()
        compose.onNodeWithTag("play_-1").performClick()
        compose.onNodeWithTag("speed_-1").performClick()
        compose.onNodeWithTag("voice_discard").performClick()
        compose.onNodeWithTag("send").assertIsDisplayed().performClick()
        assertThat(events).containsExactly("play -1", "speed", "discard", "send").inOrder()
    }

    @Test fun aShortTapSwitchesToVideoAndHoldingThenFilms() {
        val events = mutableListOf<String>()
        val voice = VoiceControls(VoiceState(), { events += "talk" }, { events += "stop $it" }, video = VideoControls(onStart = { events += "film" }))
        compose.setContent { ConversationScreen(conversation(scam = false), voice = voice) }
        compose.onNodeWithTag("record").performTouchInput { down(center); advanceEventTime(50); up() }
        compose.waitForIdle()
        assertThat(events).isEmpty()
        compose.onNodeWithTag("record").performTouchInput { down(center); advanceEventTime(1_000); up() }
        compose.waitForIdle()
        assertThat(events).containsExactly("film", "stop true").inOrder()
    }

    @Test fun anUnsentVideoMessageShowsItsSizeAndCanBeDeletedAndSent() {
        val events = mutableListOf<String>()
        val note = VoiceNote(12, 157_286, video = true, path = "/none.mp4")
        val voice = VoiceControls(VoiceState(draft = note), onDiscard = { events += "discard" }, video = VideoControls())
        compose.setContent { ConversationScreen(conversation(scam = false), voice = voice, onSend = { events += "send" }) }
        compose.onNodeWithTag("video_-1").assertExists()
        compose.onNodeWithTag("voice_size").assertIsDisplayed()
        compose.onNodeWithTag("voice_discard").performClick()
        compose.onNodeWithTag("send").assertIsDisplayed().performClick()
        assertThat(events).containsExactly("discard", "send").inOrder()
    }

    @Test fun aReceivedVideoMessageIsRoundWithASpeedButton() {
        var speed = 0
        val message = ConversationMessage(-9, "", 1_000, true, false, false, attachments = listOf(Attachment(4, "video/mp4", "v.mp4")))
        val voice = VoiceControls(VoiceState(), onSpeed = { speed++ }, video = VideoControls())
        compose.setContent { ConversationScreen(Conversation(7, "+15550100", "Asha", listOf(message)), voice = voice) }
        compose.onNodeWithTag("video_4").assertExists()
        compose.onNodeWithTag("speed_4").performClick()
        assertThat(speed).isEqualTo(1)
    }

    @Test fun aReceivedVoiceMessageHasAPlayer() {
        var played = 0L
        val message = ConversationMessage(-9, "", 1_000, true, false, false, attachments = listOf(Attachment(4, "audio/amr", "a.amr")))
        compose.setContent { ConversationScreen(Conversation(7, "+15550100", "Asha", listOf(message)), voice = VoiceControls(VoiceState(), onToggle = { played = it })) }
        compose.onNodeWithTag("play_4").performClick()
        assertThat(played).isEqualTo(4L)
    }


    @Test fun aLongPressOffersReactionsAndSaysThatItTexts() {
        var reacted = ""
        val message = ConversationMessage(5, "see you", 1_000, true, false, false)
        compose.setContent { ConversationScreen(Conversation(7, "+15550100", "Asha", listOf(message)), onReact = { id, emoji -> reacted = "$id $emoji" }, reactionSends = true) }
        compose.onNodeWithTag("bubble_5").performTouchInput { longClick(Offset(centerX, 20f)) }
        compose.onNodeWithTag("react_note").assertExists()
        compose.onNodeWithTag("copy").assertExists()
        compose.onNodeWithTag("react_0").performClick()
        assertThat(reacted).isEqualTo("5 ${REACTIONS[0]}")
    }

    @Test fun aReactionShowsOnItsMessage() {
        val message = ConversationMessage(5, "see you", 1_000, true, false, false, reaction = REACTIONS[1])
        compose.setContent { ConversationScreen(Conversation(7, "+15550100", "Asha", listOf(message))) }
        compose.onNodeWithTag("reaction_5", useUnmergedTree = true).assertExists()
    }

}
