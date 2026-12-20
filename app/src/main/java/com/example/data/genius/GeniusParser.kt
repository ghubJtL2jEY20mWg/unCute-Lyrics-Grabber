package com.example.data.genius

import org.json.JSONObject

object GeniusParser {

    fun isCloudflareChallenge(statusCode: Int, body: String): Boolean {
        if (statusCode == 403 || statusCode == 503) {
            if (body.contains("cloudflare", ignoreCase = true) ||
                body.contains("cf-mitigated", ignoreCase = true) ||
                body.contains("Just a moment", ignoreCase = true) ||
                body.contains("recaptcha_widget", ignoreCase = true) ||
                body.contains("cf-turnstile", ignoreCase = true)
            ) {
                return true
            }
        }
        return body.contains("Just a moment...", ignoreCase = true) ||
            body.contains("cloudflare_content", ignoreCase = true) ||
            body.contains("cf-browser-verification", ignoreCase = true) ||
            body.contains("cf-turnstile", ignoreCase = true)
    }

    fun parseSearchMultiJson(jsonString: String): List<GeniusSearchResult> {
        val trimmed = jsonString.trim()
        if (!trimmed.startsWith("{")) return emptyList()

        val root = JSONObject(trimmed)
        val responseObj = root.optJSONObject("response") ?: return emptyList()
        val sections = responseObj.optJSONArray("sections") ?: return emptyList()

        val results = mutableListOf<GeniusSearchResult>()
        val seenUrls = mutableSetOf<String>()

        // Prefer "song" sections, but also check "top_hit" items of type "song"
        for (i in 0 until sections.length()) {
            val section = sections.optJSONObject(i) ?: continue
            val sectionType = section.optString("type")
            if (sectionType != "song" && sectionType != "top_hit") continue

            val hits = section.optJSONArray("hits") ?: continue
            for (j in 0 until hits.length()) {
                val hit = hits.optJSONObject(j) ?: continue
                if (sectionType == "top_hit" && hit.optString("type") != "song") continue

                val result = hit.optJSONObject("result") ?: continue
                val title = result.optString("title").ifBlank {
                    result.optString("title_with_featured")
                }.trim()
                if (title.isBlank()) continue

                val artist = extractArtistName(result)
                val path = result.optString("path").trim()
                val rawUrl = result.optString("url").trim()
                val url = when {
                    rawUrl.startsWith("https://genius.com") -> rawUrl
                    path.isNotBlank() -> "https://genius.com$path"
                    else -> ""
                }
                if (url.isBlank() || !seenUrls.add(url)) continue

                val id = result.optLong("id", url.hashCode().toLong())
                val thumb = result.optString("song_art_image_thumbnail_url").takeIf { it.isNotBlank() }

                results.add(
                    GeniusSearchResult(
                        id = id,
                        title = title,
                        artist = artist,
                        url = url,
                        thumbnailUrl = thumb
                    )
                )
            }
        }
        return results
    }

    private fun extractArtistName(result: JSONObject): String {
        val artistNames = result.optString("artist_names").trim()
        if (artistNames.isNotBlank()) return artistNames

        val primaryArtistObj = result.optJSONObject("primary_artist")
        val primaryName = primaryArtistObj?.optString("name")?.trim().orEmpty()
        if (primaryName.isNotBlank()) return primaryName

        val primaryNames = result.optString("primary_artist_names").trim()
        if (primaryNames.isNotBlank()) return primaryNames

        val legacyName = result.optString("primary_artist_name").trim()
        if (legacyName.isNotBlank()) return legacyName

        return "Unknown Artist"
    }

    fun extractLyricsFromHtml(html: String): String {
        if (html.isBlank()) return ""
        val containerRegex = Regex("""<div\b[^>]*\bdata-lyrics-container\s*=\s*["']true["'][^>]*>""", RegexOption.IGNORE_CASE)
        val sections = mutableListOf<String>()

        var searchStart = 0
        while (searchStart < html.length) {
            val match = containerRegex.find(html, searchStart) ?: break
            val contentStart = match.range.last + 1
            val contentEnd = findMatchingClosingDiv(html, contentStart)
            if (contentEnd > contentStart) {
                val innerHtml = html.substring(contentStart, contentEnd)
                val cleaned = cleanLyricsContainerHtml(innerHtml)
                if (cleaned.isNotBlank()) {
                    sections.add(cleaned)
                }
                searchStart = contentEnd + "</div>".length
            } else {
                searchStart = contentStart
            }
        }

        return sections.joinToString("\n\n").trim()
    }

    private fun findMatchingClosingDiv(html: String, contentStart: Int): Int {
        val tagRegex = Regex("""<(/?)div\b[^>]*>""", RegexOption.IGNORE_CASE)
        var depth = 1
        var cursor = contentStart
        while (cursor < html.length) {
            val tagMatch = tagRegex.find(html, cursor) ?: return -1
            val isClosing = tagMatch.groupValues[1] == "/"
            val isSelfClosing = !isClosing && tagMatch.value.endsWith("/>")
            if (isClosing) {
                depth--
                if (depth == 0) {
                    return tagMatch.range.first
                }
            } else if (!isSelfClosing) {
                depth++
            }
            cursor = tagMatch.range.last + 1
        }
        return -1
    }

    private fun removeExcludedDivs(html: String): String {
        val excludedRegex = Regex("""<div\b[^>]*\bdata-exclude-from-selection\s*=\s*["']true["'][^>]*>""", RegexOption.IGNORE_CASE)
        val sb = StringBuilder()
        var cursor = 0
        while (cursor < html.length) {
            val match = excludedRegex.find(html, cursor)
            if (match == null) {
                sb.append(html, cursor, html.length)
                break
            }
            sb.append(html, cursor, match.range.first)
            val contentStart = match.range.last + 1
            val contentEnd = findMatchingClosingDiv(html, contentStart)
            cursor = if (contentEnd >= contentStart) {
                contentEnd + "</div>".length
            } else {
                contentStart
            }
        }
        return sb.toString()
    }

    private fun cleanLyricsContainerHtml(containerHtml: String): String {
        var text = removeExcludedDivs(containerHtml)
        text = text.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        text = text.replace(Regex("""</?(?:p|div|li|h[1-6])\b[^>]*>""", RegexOption.IGNORE_CASE), "\n")
        // Unwrap links and formatting tags cleanly without inventing brackets
        text = text.replace(Regex("""<[^>]+>"""), "")
        text = decodeHtmlEntities(text)
        // Normalize excessive blank lines while keeping verse spacing
        val lines = text.lines().map { it.trimEnd() }
        val normalized = mutableListOf<String>()
        var blankRun = 0
        for (line in lines) {
            if (line.isBlank()) {
                blankRun++
                if (blankRun <= 1 && normalized.isNotEmpty()) {
                    normalized.add("")
                }
            } else {
                blankRun = 0
                normalized.add(line)
            }
        }
        return normalized.joinToString("\n").trim()
    }

    fun decodeHtmlEntities(input: String): String {
        var text = input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#x27;", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&rsquo;", "\u2019")
            .replace("&lsquo;", "\u2018")
            .replace("&ldquo;", "\u201C")
            .replace("&rdquo;", "\u201D")
            .replace("&mdash;", "\u2014")
            .replace("&ndash;", "\u2013")

        // Numeric hex entities &#x...;
        text = Regex("""&#x([0-9a-fA-F]+);""").replace(text) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
        }
        // Numeric decimal entities &#...;
        text = Regex("""&#(\d+);""").replace(text) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
        }
        return text
    }
}
