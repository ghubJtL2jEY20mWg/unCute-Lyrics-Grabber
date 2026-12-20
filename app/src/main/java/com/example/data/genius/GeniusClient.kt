package com.example.data.genius

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "GeniusClient"

class GeniusClient(
    private val webFetcher: GeniusWebFetcher? = null,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
    private val baseUrl: String = "https://genius.com"
) : GeniusRemoteDataSource {

    override suspend fun searchSongs(query: String): GeniusSearchOutcome = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext GeniusSearchOutcome.Error("Enter an artist or song title to search.")
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val searchApiUrl = "$baseUrl/api/search/multi?q=$encoded"
        val userAgent = webFetcher?.getDefaultUserAgent()
            ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        try {
            val requestBuilder = Request.Builder()
                .url(searchApiUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "application/json, text/plain, */*")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", "$baseUrl/")

            webFetcher?.getCookiesForGenius()?.takeIf { it.isNotBlank() }?.let { cookies ->
                requestBuilder.header("Cookie", cookies)
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful && body.trimStart().startsWith("{")) {
                    val parsed = GeniusParser.parseSearchMultiJson(body)
                    return@withContext GeniusSearchOutcome.Success(parsed)
                }

                val isCf = GeniusParser.isCloudflareChallenge(response.code, body)
                if (!isCf) {
                    return@withContext GeniusSearchOutcome.Error(
                        "Genius search failed (HTTP ${response.code}). Please try again."
                    )
                }
            }
        } catch (e: IOException) {
            Log.e(TAG, "Network error during search", e)
            return@withContext GeniusSearchOutcome.Error(
                "Network error: ${e.localizedMessage ?: "Check your internet connection."}"
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error during search", e)
            return@withContext GeniusSearchOutcome.Error(
                "Search error: ${e.localizedMessage ?: "Unknown error"}"
            )
        }

        // Fall back to Chromium WebView if OkHttp hit Cloudflare challenge
        if (webFetcher != null) {
            return@withContext when (val webResult = webFetcher.fetchSearchJsonViaWebView(searchApiUrl)) {
                is GeniusWebFetcher.WebFetchResult.Success -> {
                    val parsed = GeniusParser.parseSearchMultiJson(webResult.payload)
                    GeniusSearchOutcome.Success(parsed)
                }
                is GeniusWebFetcher.WebFetchResult.CloudflareChallenge -> {
                    GeniusSearchOutcome.CloudflareBlocked(
                        verifyUrl = "$baseUrl/search?q=$encoded",
                        message = "Genius requested browser verification. Tap 'Verify Genius' to continue."
                    )
                }
                is GeniusWebFetcher.WebFetchResult.Error -> {
                    GeniusSearchOutcome.Error(webResult.message)
                }
            }
        }

        GeniusSearchOutcome.CloudflareBlocked(
            verifyUrl = "$baseUrl/search?q=$encoded",
            message = "Genius blocked the automated request (Cloudflare challenge)."
        )
    }

    override suspend fun fetchLyrics(songUrl: String): GeniusLyricsOutcome = withContext(Dispatchers.IO) {
        val trimmedUrl = songUrl.trim()
        if (trimmedUrl.isBlank()) {
            return@withContext GeniusLyricsOutcome.Error("Invalid Genius song URL.")
        }

        val userAgent = webFetcher?.getDefaultUserAgent()
            ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        try {
            val requestBuilder = Request.Builder()
                .url(trimmedUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")

            webFetcher?.getCookiesForGenius()?.takeIf { it.isNotBlank() }?.let { cookies ->
                requestBuilder.header("Cookie", cookies)
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val html = response.body?.string().orEmpty()
                val resolvedUrl = response.request.url.toString()
                if (response.isSuccessful && html.isNotBlank() && !GeniusParser.isCloudflareChallenge(response.code, html)) {
                    val lyrics = GeniusParser.extractLyricsFromHtml(html)
                    return@withContext if (lyrics.isNotBlank()) {
                        GeniusLyricsOutcome.Success(lyrics = lyrics, resolvedUrl = resolvedUrl)
                    } else {
                        GeniusLyricsOutcome.Error("No lyrics were found on this Genius page.")
                    }
                }

                val isCf = GeniusParser.isCloudflareChallenge(response.code, html)
                if (!isCf) {
                    return@withContext GeniusLyricsOutcome.Error(
                        "Failed to load lyrics page (HTTP ${response.code})."
                    )
                }
            }
        } catch (e: IOException) {
            Log.e(TAG, "Network error loading lyrics page $trimmedUrl", e)
            return@withContext GeniusLyricsOutcome.Error(
                "Network error: ${e.localizedMessage ?: "Check your internet connection."}"
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error loading lyrics page $trimmedUrl", e)
            return@withContext GeniusLyricsOutcome.Error(
                "Error loading lyrics: ${e.localizedMessage ?: "Unknown error"}"
            )
        }

        // Fall back to Chromium WebView if OkHttp hit Cloudflare challenge
        if (webFetcher != null) {
            return@withContext when (val webResult = webFetcher.fetchLyricsViaWebView(trimmedUrl)) {
                is GeniusWebFetcher.WebFetchResult.Success -> {
                    val lyrics = webResult.payload.trim()
                    if (lyrics.isNotBlank()) {
                        GeniusLyricsOutcome.Success(lyrics = lyrics, resolvedUrl = trimmedUrl)
                    } else {
                        GeniusLyricsOutcome.Error("No lyrics were found on this Genius page.")
                    }
                }
                is GeniusWebFetcher.WebFetchResult.CloudflareChallenge -> {
                    GeniusLyricsOutcome.CloudflareBlocked(
                        verifyUrl = trimmedUrl,
                        message = "Genius requested browser verification. Tap 'Verify Genius' to continue."
                    )
                }
                is GeniusWebFetcher.WebFetchResult.Error -> {
                    GeniusLyricsOutcome.Error(webResult.message)
                }
            }
        }

        GeniusLyricsOutcome.CloudflareBlocked(
            verifyUrl = trimmedUrl,
            message = "Genius blocked the automated request (Cloudflare challenge)."
        )
    }
}
