package com.leaftalk.app

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.leaftalk.app.core.network.IceServerProvider
import com.leaftalk.app.core.network.NetworkStatus
import com.leaftalk.app.core.network.NetworkTransport
import com.leaftalk.app.core.network.TurnConfigStore
import com.leaftalk.app.core.network.TurnSettings
import com.leaftalk.app.core.notifications.CallNotificationIds
import com.leaftalk.app.core.notifications.CallNotificationManager
import com.leaftalk.app.core.ui.theme.LeafTalkTheme
import com.leaftalk.app.data.models.AppThemeMode
import com.leaftalk.app.data.models.CallDirection
import com.leaftalk.app.data.models.CallHistoryRecord
import com.leaftalk.app.data.models.CallOutcome
import com.leaftalk.app.data.models.CallType
import com.leaftalk.app.data.models.OnlineStatus
import com.leaftalk.app.data.models.UiState
import com.leaftalk.app.data.models.UserPrivateProfile
import com.leaftalk.app.data.models.UserPublicProfile
import com.leaftalk.app.features.callhistory.CallHistoryScreen
import com.leaftalk.app.features.discovery.DiscoverScreen
import com.leaftalk.app.features.home.DiscoveryState
import com.leaftalk.app.features.home.HomeScreen
import com.leaftalk.app.features.onboarding.SplashScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LeafTalkRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app identity resources and notification channels match LeafTalk specification`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("LeafTalk", context.getString(R.string.app_name))
        assertEquals("Connect. Communicate. Grow.", context.getString(R.string.app_tagline))

        CallNotificationManager(context).ensureChannels()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            assertNotNull(nm.getNotificationChannel(CallNotificationIds.CHANNEL_INCOMING_CALLS))
            assertNotNull(nm.getNotificationChannel(CallNotificationIds.CHANNEL_ACTIVE_CALLS))
        }
    }

    @Test
    fun `ice server provider builds STUN and configured TURN servers`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = TurnConfigStore(context)
        store.updateTurnSettings(
            TurnSettings(
                turnUrlsCsv = "turn:relay.leaftalk.example:3478?transport=udp,turns:relay.leaftalk.example:5349?transport=tcp",
                turnUsername = "ephemeral_user",
                turnCredential = "ephemeral_pass",
                turnEndpointUrl = "",
                preferTlsRelay = true
            )
        )
        val provider = IceServerProvider(store)
        val config = provider.buildIceServers()
        assertTrue(config.hasTurnRelay)
        // 2 public STUN servers + 2 configured TURN servers, TLS prioritized first among TURN servers
        assertEquals(4, config.iceServers.size)
        assertTrue(config.iceServers[2].urls.first().startsWith("turns:"))
    }

    @Test
    fun `splash screen renders brand name and tagline`() {
        composeTestRule.setContent {
            LeafTalkTheme {
                SplashScreen()
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("LeafTalk").assertIsDisplayed()
        composeTestRule.onNodeWithText("Connect. Communicate. Grow.").assertIsDisplayed()
    }

    @Test
    fun `home screen renders leaf id quick actions and missed call banner`() {
        val profile = UserPrivateProfile(
            uid = "user_1",
            leafId = "LEAF-829451",
            username = "jordan_reed",
            displayName = "Jordan Reed"
        )
        val history = listOf(
            CallHistoryRecord(
                id = "h1",
                userId = "user_1",
                callId = "call_1",
                otherUserId = "user_2",
                otherDisplayName = "Maya Lin",
                otherLeafId = "LEAF-441209",
                direction = CallDirection.INCOMING.name,
                callType = CallType.VOICE.name,
                outcome = CallOutcome.MISSED.name,
                duration = 0L
            )
        )

        composeTestRule.setContent {
            LeafTalkTheme(themeMode = AppThemeMode.LIGHT) {
                HomeScreen(
                    profile = profile,
                    networkStatus = NetworkStatus(true, NetworkTransport.WIFI, true),
                    contactsState = UiState.Success(emptyList()),
                    historyState = UiState.Success(history),
                    onSearchSubmit = {},
                    onStartVoiceCallByUid = {},
                    onStartVideoCallByUid = {},
                    onOpenDiscover = {},
                    onOpenCalls = {},
                    onOpenProfile = {},
                    onOpenSettings = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Welcome, Jordan").assertIsDisplayed()
        composeTestRule.onNodeWithText("LEAF-829451").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_quick_voice_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_quick_video_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("home_missed_calls_banner"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_missed_calls_banner").assertIsDisplayed()
    }

    @Test
    fun `call history filter chips isolate missed calls accurately`() {
        val records = listOf(
            CallHistoryRecord(
                id = "c1",
                userId = "u1",
                callId = "c1",
                otherUserId = "u2",
                otherDisplayName = "Completed Friend",
                otherLeafId = "LEAF-111222",
                direction = CallDirection.OUTGOING.name,
                callType = CallType.VIDEO.name,
                outcome = CallOutcome.COMPLETED.name,
                duration = 75L
            ),
            CallHistoryRecord(
                id = "c2",
                userId = "u1",
                callId = "c2",
                otherUserId = "u3",
                otherDisplayName = "Missed Caller",
                otherLeafId = "LEAF-333444",
                direction = CallDirection.INCOMING.name,
                callType = CallType.VOICE.name,
                outcome = CallOutcome.MISSED.name,
                duration = 0L
            )
        )

        composeTestRule.setContent {
            LeafTalkTheme {
                CallHistoryScreen(
                    historyState = UiState.Success(records),
                    networkStatus = NetworkStatus(true, NetworkTransport.WIFI, true),
                    onVoiceCallByUid = {},
                    onVideoCallByUid = {},
                    onDeleteRecord = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Completed Friend").assertIsDisplayed()
        composeTestRule.onNodeWithText("Missed Caller").assertIsDisplayed()

        composeTestRule.onNodeWithTag("call_filter_missed").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Missed Caller").assertIsDisplayed()
        composeTestRule.onNodeWithText("Completed Friend").assertDoesNotExist()
    }

    @Test
    fun `discover screen shows matching profile card and calling controls`() {
        val foundUser = UserPublicProfile(
            uid = "u2",
            leafId = "LEAF-778899",
            username = "elena_grove",
            usernameLower = "elena_grove",
            displayName = "Elena Grove",
            bio = "Audio engineer • Wi-Fi calls",
            onlineStatus = OnlineStatus.ONLINE.name
        )

        composeTestRule.setContent {
            LeafTalkTheme {
                DiscoverScreen(
                    currentUserId = "u1",
                    networkStatus = NetworkStatus(true, NetworkTransport.WIFI, true),
                    discoveryState = DiscoveryState(
                        query = "LEAF-778899",
                        result = foundUser
                    ),
                    contactsState = UiState.Success(emptyList()),
                    blockedUsersState = UiState.Success(emptyList()),
                    onQueryChange = {},
                    onSearch = {},
                    onClearSearch = {},
                    onStartVoiceCall = {},
                    onStartVideoCall = {},
                    onStartVoiceCallByUid = {},
                    onStartVideoCallByUid = {},
                    onSaveContact = {},
                    onRemoveContact = {},
                    onBlockUser = { _, _, _ -> },
                    onUnblockUser = {},
                    onReportUser = { _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("discover_result_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Elena Grove").assertIsDisplayed()
        composeTestRule.onNodeWithTag("discover_voice_call_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("discover_video_call_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("discover_block_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("discover_report_button").assertIsDisplayed()
    }
}
