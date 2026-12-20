package com.example

import android.app.Application
import android.app.Notification
import android.content.ClipboardManager
import android.content.Context
import android.media.session.MediaSession
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.text.SpannableString
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.LyricRepository
import com.example.data.genius.GeniusClient
import com.example.data.genius.GeniusLyricsOutcome
import com.example.data.genius.GeniusRemoteDataSource
import com.example.data.genius.GeniusSearchOutcome
import com.example.data.genius.GeniusSearchResult
import com.example.data.local.LyricDatabase
import com.example.service.MediaPlaybackTracker
import com.example.service.MediaTrackInfo
import com.example.ui.screens.LyricBlock
import com.example.ui.screens.MainScreen
import com.example.ui.screens.parseLyricBlocks
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.LyricViewModel
import com.example.ui.viewmodel.LyricsUiState
import com.example.ui.viewmodel.SearchUiState
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LyricsGrabberBehaviorTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: LyricDatabase

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, LyricDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        MediaPlaybackTracker.updateTrack(null)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `priority 1 genius client over HTTP returns search results and extracts real page lyrics`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        try {
            server.createContext("/api/search/multi") { exchange ->
                val json = """
                    {"response":{"sections":[{"type":"song","hits":[{"type":"song","result":{"id":7,"title":"Overlord","artist_names":"Test Band","path":"/Test-band-overlord-lyrics","url":"http://127.0.0.1:$port/Test-band-overlord-lyrics"}}]}]}}
                """.trimIndent()
                val bytes = json.toByteArray()
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.createContext("/Test-band-overlord-lyrics") { exchange ->
                val html = """
                    <div data-lyrics-container="true">[Verse 1]<br/>Line one<br/>[Chorus]<br/>Line two</div>
                """.trimIndent()
                val bytes = html.toByteArray()
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.createContext("/blocked") { exchange ->
                val html = """<div class="cloudflare_content">Just a moment...</div>"""
                val bytes = html.toByteArray()
                exchange.sendResponseHeaders(403, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()

            val client = GeniusClient(baseUrl = "http://127.0.0.1:$port")
            val searchOutcome = client.searchSongs("Test Band Overlord")
            assertTrue("Expected Success outcome, got $searchOutcome", searchOutcome is GeniusSearchOutcome.Success)
            val hits = (searchOutcome as GeniusSearchOutcome.Success).results
            assertEquals(1, hits.size)
            assertEquals("Overlord", hits[0].title)
            assertEquals("Test Band", hits[0].artist)

            val lyricsOutcome = client.fetchLyrics("http://127.0.0.1:$port/Test-band-overlord-lyrics")
            assertTrue(lyricsOutcome is GeniusLyricsOutcome.Success)
            val lyrics = (lyricsOutcome as GeniusLyricsOutcome.Success).lyrics
            assertTrue(lyrics.contains("[Verse 1]"))
            assertTrue(lyrics.contains("Line one"))
            assertFalse(lyrics.contains("[Intro]"))

            val blockedOutcome = client.fetchLyrics("http://127.0.0.1:$port/blocked")
            assertTrue(blockedOutcome is GeniusLyricsOutcome.CloudflareBlocked)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `priority 2 notification extraction handles CharSequence media notifications and ignores non-media`() {
        val token = MediaSession(app, "test_session").sessionToken
        val mediaNotification = Notification.Builder(app, "music")
            .setContentTitle(SpannableString("Numb"))
            .setContentText(SpannableString("Linkin Park"))
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .addExtras(Bundle().apply {
                putParcelable(Notification.EXTRA_MEDIA_SESSION, token)
            })
            .build()

        val mediaSbn = StatusBarNotification(
            "com.spotify.music",
            "com.spotify.music",
            1,
            null,
            1000,
            0,
            0,
            mediaNotification,
            android.os.Process.myUserHandle(),
            System.currentTimeMillis()
        )

        val extracted = MediaPlaybackTracker.extractFromNotification(mediaSbn)
        assertNotNull(extracted)
        assertEquals("Numb", extracted?.title)
        assertEquals("Linkin Park", extracted?.artist)

        val chatNotification = Notification.Builder(app, "chat")
            .setContentTitle("Alice")
            .setContentText("Hey, are you free?")
            .setCategory(Notification.CATEGORY_MESSAGE)
            .build()

        val chatSbn = StatusBarNotification(
            "com.whatsapp",
            "com.whatsapp",
            2,
            null,
            1001,
            0,
            0,
            chatNotification,
            android.os.Process.myUserHandle(),
            System.currentTimeMillis()
        )
        assertNull(MediaPlaybackTracker.extractFromNotification(chatSbn))
    }

    @Test
    fun `priority 3 auto grab deduplicates identical tracks and handles failures without fabricating`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)

        val fakeSource = FakeGeniusDataSource()
        val repo = LyricRepository(db.lyricDao(), fakeSource)
        val vm = LyricViewModel(app, repo, observeMediaTracker = false)
        advanceUntilIdle()

        val track1 = MediaTrackInfo(title = "Overlord", artist = "Test Artist")
        vm.onDetectedTrackUpdated(track1)
        advanceUntilIdle()

        assertEquals(1, fakeSource.searchCalls.size)
        assertEquals(1, fakeSource.lyricsCalls.size)
        assertTrue(vm.lyricsState.value is LyricsUiState.Loaded)

        // Repeated notification for the same track must NOT duplicate requests
        vm.onDetectedTrackUpdated(track1.copy(isPlaying = true))
        advanceUntilIdle()
        assertEquals(1, fakeSource.searchCalls.size)

        // Missing title metadata must be ignored cleanly
        vm.onDetectedTrackUpdated(MediaTrackInfo(title = "   ", artist = "Someone"))
        advanceUntilIdle()
        assertEquals(1, fakeSource.searchCalls.size)

        // Track change triggers a new request; failure surfaces real error without fabricated lyrics
        fakeSource.failNextSearch = true
        vm.onDetectedTrackUpdated(MediaTrackInfo(title = "Broken Song", artist = "Unknown"))
        advanceUntilIdle()
        assertEquals(2, fakeSource.searchCalls.size)
        assertTrue(vm.lyricsState.value is LyricsUiState.Error)
    }

    @Test
    fun `parseLyricBlocks groups consecutive stanza lines for uniform line spacing`() {
        val raw = """
            [Verse 1]
            First line in stanza
            Second line in stanza

            Third line after blank break
            [Chorus]
            Chorus line one
            Chorus line two
        """.trimIndent()

        val blocks = parseLyricBlocks(raw)
        assertEquals(5, blocks.size)
        assertEquals(LyricBlock.SectionTag("[Verse 1]"), blocks[0])
        assertEquals(
            LyricBlock.Stanza("First line in stanza\nSecond line in stanza"),
            blocks[1]
        )
        assertEquals(
            LyricBlock.Stanza("Third line after blank break"),
            blocks[2]
        )
        assertEquals(LyricBlock.SectionTag("[Chorus]"), blocks[3])
        assertEquals(
            LyricBlock.Stanza("Chorus line one\nChorus line two"),
            blocks[4]
        )
    }

    @Test
    fun `priority 1 & 4 & UI cleanup search alignment font resize copy title toggle and compact bars`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)

        val fakeSource = FakeGeniusDataSource()
        val repo = LyricRepository(db.lyricDao(), fakeSource)
        val vm = LyricViewModel(app, repo, observeMediaTracker = false)

        composeTestRule.setContent {
            MyApplicationTheme {
                MainScreen(viewModel = vm)
            }
        }
        advanceUntilIdle()
        composeTestRule.waitForIdle()

        // Verify compact bottom navigation bar & tabs
        composeTestRule.onNodeWithTag("compact_bottom_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_grabber").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_library").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_about").assertIsDisplayed()

        // Verify search input & Search button vertical center alignment
        val inputBounds = composeTestRule.onNodeWithTag("search_input").getBoundsInRoot()
        val buttonBounds = composeTestRule.onNodeWithTag("search_button").getBoundsInRoot()
        val inputCenterY = (inputBounds.top.value + inputBounds.bottom.value) / 2f
        val buttonCenterY = (buttonBounds.top.value + buttonBounds.bottom.value) / 2f
        assertTrue(
            "Search input center ($inputCenterY) and Search button center ($buttonCenterY) should align",
            abs(inputCenterY - buttonCenterY) <= 2f
        )

        // Priority 1: Enter artist & song title and press Search
        composeTestRule.onNodeWithTag("search_input").performTextInput("Queen Bohemian Rhapsody")
        composeTestRule.onNodeWithTag("search_button").performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()

        // Verify search results are displayed
        val results = composeTestRule.onAllNodesWithTag("search_result_item")
        assertTrue("Expected search results to appear", results.fetchSemanticsNodes().isNotEmpty())

        // Tap result -> loads lyrics page
        results[0].performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("lyrics_card").assertExists()

        // Verify "All Search Results" appears directly under the Search button (right-aligned below it)
        val backButtonBounds = composeTestRule.onNodeWithTag("back_to_results_button").getBoundsInRoot()
        assertTrue(
            "All Search Results (${backButtonBounds.top}) should be below Search button (${buttonBounds.bottom})",
            backButtonBounds.top.value >= buttonBounds.bottom.value
        )
        assertTrue(
            "All Search Results right edge (${backButtonBounds.right}) should align under Search button (${buttonBounds.right})",
            abs(backButtonBounds.right.value - buttonBounds.right.value) <= 2f
        )

        // Verify paragraph separator height equals one full blank line (15sp * 1.4 = 21dp)
        val spacersDefault = composeTestRule.onAllNodesWithTag("paragraph_spacer", useUnmergedTree = true)
        assertTrue("Expected paragraph spacer between sections", spacersDefault.fetchSemanticsNodes().isNotEmpty())
        val spacerBounds15 = spacersDefault[0].performScrollTo().getBoundsInRoot()
        val spacerHeight15 = spacerBounds15.bottom.value - spacerBounds15.top.value
        assertEquals(21f, spacerHeight15, 0.6f)

        // Verify font resize controls
        composeTestRule.onNodeWithTag("font_size_label").performScrollTo().assertTextEquals("15sp")
        composeTestRule.onNodeWithTag("increase_font_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("font_size_label").assertTextEquals("16sp")
        assertEquals(16, vm.lyricsFontSizeSp.value)

        // Blank line spacer scales with font size (16sp * 1.4 = 22.4dp)
        val spacerBounds16 = composeTestRule.onAllNodesWithTag("paragraph_spacer", useUnmergedTree = true)[0]
            .performScrollTo()
            .getBoundsInRoot()
        val spacerHeight16 = spacerBounds16.bottom.value - spacerBounds16.top.value
        assertEquals(22.4f, spacerHeight16, 0.6f)

        composeTestRule.onNodeWithTag("decrease_font_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("font_size_label").assertTextEquals("15sp")
        assertEquals(15, vm.lyricsFontSizeSp.value)

        // Copy button -> default copies ONLY lyrics without title
        composeTestRule.onNodeWithTag("copy_lyrics_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copiedWithoutTitle = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("Expected copied lyrics to contain [Verse 1], got: '$copiedWithoutTitle'", copiedWithoutTitle.contains("[Verse 1]"))
        assertFalse("Copied text must NOT contain song title by default", copiedWithoutTitle.contains("Bohemian Rhapsody"))

        // Toggle "Include title on copy" ON -> copy includes title and artist
        composeTestRule.onNodeWithTag("include_title_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("copy_lyrics_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        val copiedWithTitle = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("Expected copied text with toggle ON to include title & artist, got: '$copiedWithTitle'", copiedWithTitle.startsWith("Bohemian Rhapsody - Queen"))
        assertTrue("Expected copied text with toggle ON to include lyrics, got: '$copiedWithTitle'", copiedWithTitle.contains("[Verse 1]"))

        // Pull-to-refresh container exists and refresh updates state
        composeTestRule.onNodeWithTag("pull_to_refresh_box").assertIsDisplayed()
        val initialFetchCount = fakeSource.lyricsCalls.size
        vm.refreshCurrentScreen(app)
        advanceUntilIdle()
        assertEquals(initialFetchCount + 1, fakeSource.lyricsCalls.size)
        assertTrue(vm.searchState.value is SearchUiState.Results)

        // Running a manual search while lyrics are currently shown automatically displays search results
        composeTestRule.onNodeWithTag("search_button").performScrollTo().performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()
        assertTrue(vm.lyricsState.value is LyricsUiState.Empty)
        assertTrue(composeTestRule.onAllNodesWithTag("search_result_item").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `no result shows No Result card and back on result page returns to main window`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)

        val fakeSource = FakeGeniusDataSource()
        val repo = LyricRepository(db.lyricDao(), fakeSource)
        val vm = LyricViewModel(app, repo, observeMediaTracker = false)
        var backDispatcher: OnBackPressedDispatcher? = null

        composeTestRule.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            MyApplicationTheme {
                MainScreen(viewModel = vm)
            }
        }
        advanceUntilIdle()
        composeTestRule.waitForIdle()

        // 1. Search yielding zero results displays "No Result"
        fakeSource.returnEmptyNextSearch = true
        composeTestRule.onNodeWithTag("search_input").performTextInput("zzzznonexistenttrack")
        composeTestRule.onNodeWithTag("search_button").performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()

        assertTrue(vm.searchState.value is SearchUiState.NoResult)
        composeTestRule.onNodeWithTag("no_result_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("No Result").assertIsDisplayed()

        // Back on the No Result page brings user back to main window
        composeTestRule.runOnUiThread { backDispatcher?.onBackPressed() }
        composeTestRule.waitForIdle()
        assertTrue(vm.searchState.value is SearchUiState.Idle)
        composeTestRule.onNodeWithText("Search Genius or Play Music").assertIsDisplayed()

        // 2. Search with results -> open lyrics -> Back returns to results -> Back returns to main window
        composeTestRule.onNodeWithTag("search_button").performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()
        assertTrue(vm.searchState.value is SearchUiState.Results)

        composeTestRule.onAllNodesWithTag("search_result_item")[0].performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()
        assertTrue(vm.lyricsState.value is LyricsUiState.Loaded)

        // Back on lyrics page returns to search results
        composeTestRule.runOnUiThread { backDispatcher?.onBackPressed() }
        composeTestRule.waitForIdle()
        assertTrue(vm.lyricsState.value is LyricsUiState.Empty)
        assertTrue(vm.searchState.value is SearchUiState.Results)

        // Back on search results page returns to main window
        composeTestRule.runOnUiThread { backDispatcher?.onBackPressed() }
        composeTestRule.waitForIdle()
        assertTrue(vm.searchState.value is SearchUiState.Idle)
        composeTestRule.onNodeWithText("Search Genius or Play Music").assertIsDisplayed()
    }

    private class FakeGeniusDataSource : GeniusRemoteDataSource {
        val searchCalls = mutableListOf<String>()
        val lyricsCalls = mutableListOf<String>()
        var failNextSearch = false
        var returnEmptyNextSearch = false

        override suspend fun searchSongs(query: String): GeniusSearchOutcome {
            searchCalls.add(query)
            if (failNextSearch) {
                failNextSearch = false
                return GeniusSearchOutcome.Error("Simulated Genius network failure")
            }
            if (returnEmptyNextSearch) {
                returnEmptyNextSearch = false
                return GeniusSearchOutcome.Success(emptyList())
            }
            return GeniusSearchOutcome.Success(
                listOf(
                    GeniusSearchResult(
                        id = 1L,
                        title = "Bohemian Rhapsody",
                        artist = "Queen",
                        url = "https://genius.com/Queen-bohemian-rhapsody-lyrics"
                    )
                )
            )
        }

        override suspend fun fetchLyrics(songUrl: String): GeniusLyricsOutcome {
            lyricsCalls.add(songUrl)
            return GeniusLyricsOutcome.Success(
                lyrics = "[Verse 1]\nIs this the real life?\n[Chorus]\nToo late, my time has come",
                resolvedUrl = songUrl
            )
        }
    }
}
