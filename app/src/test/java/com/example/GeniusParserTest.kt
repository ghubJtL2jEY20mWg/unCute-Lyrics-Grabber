package com.example

import com.example.data.genius.GeniusParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeniusParserTest {

    @Test
    fun `parseSearchMultiJson extracts songs and artist_names accurately`() {
        val sampleJson = """
            {
              "meta": {"status": 200},
              "response": {
                "sections": [
                  {
                    "type": "top_hit",
                    "hits": [
                      {
                        "type": "song",
                        "result": {
                          "id": 101,
                          "title": "Bohemian Rhapsody",
                          "artist_names": "Queen",
                          "path": "/Queen-bohemian-rhapsody-lyrics",
                          "url": "https://genius.com/Queen-bohemian-rhapsody-lyrics",
                          "song_art_image_thumbnail_url": "https://images.genius.com/thumb.jpg"
                        }
                      }
                    ]
                  },
                  {
                    "type": "song",
                    "hits": [
                      {
                        "type": "song",
                        "result": {
                          "id": 101,
                          "title": "Bohemian Rhapsody",
                          "artist_names": "Queen",
                          "path": "/Queen-bohemian-rhapsody-lyrics"
                        }
                      },
                      {
                        "type": "song",
                        "result": {
                          "id": 202,
                          "title": "Killer Queen",
                          "primary_artist": {"name": "Queen"},
                          "path": "/Queen-killer-queen-lyrics"
                        }
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val results = GeniusParser.parseSearchMultiJson(sampleJson)
        assertEquals(2, results.size)
        assertEquals("Bohemian Rhapsody", results[0].title)
        assertEquals("Queen", results[0].artist)
        assertEquals("https://genius.com/Queen-bohemian-rhapsody-lyrics", results[0].url)
        assertEquals("Killer Queen", results[1].title)
        assertEquals("Queen", results[1].artist)
        assertEquals("https://genius.com/Queen-killer-queen-lyrics", results[1].url)
    }

    @Test
    fun `extractLyricsFromHtml handles nested divs excludes header chrome and preserves real tags without adding Intro`() {
        val sampleHtml = """
            <html><body>
            <div data-lyrics-container="true" class="Lyrics__Container-sc-1">
              <div data-exclude-from-selection="true" class="LyricsHeader__Container">
                <div class="Contributors">348 Contributors</div>
                <div>Translations</div>
              </div>
              [Verse 1]<br/>
              To the south there&#x27;s a city, ruled by a serpent-tongue<br/>
              <a href="/123"><i>Spinning his lies</i></a> &amp; tales, blinding everyone<br/>
              <br/>
              [Chorus]<br/>
              Overlord your reign is at an end
            </div>
            </body></html>
        """.trimIndent()

        val lyrics = GeniusParser.extractLyricsFromHtml(sampleHtml)
        assertFalse("Must not contain excluded contributor header", lyrics.contains("348 Contributors"))
        assertFalse("Must not fabricate [Intro] when not present", lyrics.contains("[Intro]"))
        assertFalse("Must not wrap <i> tags in fake brackets", lyrics.contains("[Spinning his lies]"))
        assertTrue(lyrics.contains("[Verse 1]"))
        assertTrue(lyrics.contains("To the south there's a city, ruled by a serpent-tongue"))
        assertTrue(lyrics.contains("Spinning his lies & tales, blinding everyone"))
        assertTrue(lyrics.contains("[Chorus]"))
        assertTrue(lyrics.contains("Overlord your reign is at an end"))
    }

    @Test
    fun `isCloudflareChallenge detects 403 cloudflare page`() {
        val cfHtml = "<html><title>Genius</title><div class=\"cloudflare_content\">Just a moment...</div></html>"
        assertTrue(GeniusParser.isCloudflareChallenge(403, cfHtml))
        assertFalse(GeniusParser.isCloudflareChallenge(200, "<html><body>Normal page</body></html>"))
    }
}
