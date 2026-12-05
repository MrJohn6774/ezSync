package io.github.mrjohn6774.ezsync.core.protocol

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import io.github.mrjohn6774.ezsync.core.model.ProtocolType
import io.github.mrjohn6774.ezsync.core.network.await
import io.github.mrjohn6774.ezsync.core.protocol.ezshare.EzShareDirectoryClient
import io.github.mrjohn6774.ezsync.core.protocol.ezshare.EzSharePhotoClient
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

sealed interface DetectionResult {
    data class Supported(val client: CardClient, val probe: ProbeResult) : DetectionResult

    /** The HTTP server answered but no adapter recognised it. [attempts] explains why. */
    data class Unsupported(val attempts: List<String>) : DetectionResult
}

/**
 * Picks a protocol adapter (spec 5.4). A 200 response alone is never accepted: each adapter must
 * parse a structurally valid page before it is selected.
 */
class ProtocolDetector(private val http: OkHttpClient, private val baseUrl: HttpUrl) {

    /** @throws IOException when the card's HTTP server cannot be reached at all. */
    suspend fun detect(preferred: ProtocolType = ProtocolType.AUTO): DetectionResult = withContext(Dispatchers.IO) {
        // 1. Reachability. Any HTTP status proves the server is up.
        http.newCall(Request.Builder().url(baseUrl).get().build()).await().close()

        val order = when (preferred) {
            ProtocolType.EZSHARE_PHOTO -> listOf(ProtocolType.EZSHARE_PHOTO, ProtocolType.EZSHARE_DIRECTORY)
            else -> listOf(ProtocolType.EZSHARE_DIRECTORY, ProtocolType.EZSHARE_PHOTO)
        }
        val attempts = mutableListOf<String>()
        for (type in order) {
            val client = when (type) {
                ProtocolType.EZSHARE_DIRECTORY -> EzShareDirectoryClient(http, baseUrl)
                ProtocolType.EZSHARE_PHOTO -> EzSharePhotoClient(http, baseUrl)
                else -> continue
            }
            try {
                return@withContext DetectionResult.Supported(client, client.probe())
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnrecognizedResponseException) {
                attempts += "$type: ${e.message}"
            } catch (e: CardHttpException) {
                attempts += "$type: HTTP ${e.code}"
            }
        }
        DetectionResult.Unsupported(attempts)
    }
}
