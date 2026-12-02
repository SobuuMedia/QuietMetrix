package com.quietmetrix.dashboard.ui.screens

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val sdkReleasesUrl = "https://api.github.com/repos/SobuuMedia/QuietMetrix/releases?per_page=100"

/** The release workflow creates a GitHub release only after Maven Central publishing succeeds. */
internal fun publishedSdkVersion(json: String): String? = runCatching {
    Json.parseToJsonElement(json).jsonArray.firstNotNullOfOrNull { entry ->
        val release = entry.jsonObject
        if (release["draft"]?.jsonPrimitive?.content != "false" || release["prerelease"]?.jsonPrimitive?.content != "false") return@firstNotNullOfOrNull null
        val tag = release["tag_name"]?.jsonPrimitive?.content ?: return@firstNotNullOfOrNull null
        val version = tag.removePrefix("sdk-").removePrefix("v")
        if (!Regex("^[0-9]+\\.[0-9]+\\.[0-9]+$").matches(version) || !(tag.startsWith("sdk-v") || tag.startsWith("v"))) return@firstNotNullOfOrNull null
        val assets = release["assets"]?.jsonArray ?: return@firstNotNullOfOrNull null
        if (assets.any { it.jsonObject["name"]?.jsonPrimitive?.content == "QuietMetrix-$version.xcframework.zip" }) version else null
    }
}.getOrNull()

internal suspend fun fetchPublishedSdkVersion(): String? {
    val client = HttpClient()
    return try {
        withTimeoutOrNull(5_000) { publishedSdkVersion(client.get(sdkReleasesUrl).bodyAsText()) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } finally {
        client.close()
    }
}
