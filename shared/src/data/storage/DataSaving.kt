package com.mrboomdev.scrollix.data.storage

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Local auto-play policy. Nothing here is stored on the provider: the app
 * decides on this device what it loads without a tap.
 *
 * [animations] covers GIFs and animated stickers, [videoNotes] covers round
 * video messages. Photos, videos and files are only fetched after a tap, so
 * they have no automatic download to turn off. The two switches are
 * independent; older settings files that carried a preset profile still decode
 * because unknown fields are ignored.
 */
@Serializable
data class DataSavingSettings(
    val animations: Boolean = true,
    val videoNotes: Boolean = true
)

/** Traffic counted on this device, for the install as a whole. */
@Serializable
data class LocalDataUsage(
    val sentBytes: Long = 0L,
    val receivedBytes: Long = 0L,
    val sinceMillis: Long = 0L
) {
    val totalBytes: Long get() = sentBytes + receivedBytes
}

@Serializable
private data class LocalDataUsageState(
    val version: Int = 2,
    val sentBytes: Long = 0L,
    val receivedBytes: Long = 0L,
    val sinceMillis: Long = 0L,
    /** Only read to migrate files written when the counters were per account. */
    val accounts: Map<String, LocalDataUsage> = emptyMap()
)

/**
 * Traffic statistics kept in this device's storage instead of read from the
 * provider. The counters belong to the install, not to an account: every byte
 * is measured locally as it passes the app, so splitting it per account would
 * add nothing the network layer does not already know.
 */
object DataUsageStore {
    private const val FILE_NAME = "data-usage.json"

    private val json = Json {
        ignoreUnknownKeys = true
    }

    private val storage by lazy { createPlatformStorage() }

    private val _state = MutableStateFlow(read())
    val state: StateFlow<LocalDataUsage> = _state.asStateFlow()

    fun snapshot(): LocalDataUsage = _state.value

    fun record(sentBytes: Long = 0L, receivedBytes: Long = 0L) {
        if (sentBytes <= 0 && receivedBytes <= 0) return

        val previous = _state.value

        _state.value = LocalDataUsage(
            sentBytes = previous.sentBytes + sentBytes.coerceAtLeast(0L),
            receivedBytes = previous.receivedBytes + receivedBytes.coerceAtLeast(0L),
            sinceMillis = previous.sinceMillis.takeIf { it > 0 } ?: currentTimeMillis()
        )

        write()
    }

    fun reset() {
        if (_state.value == LocalDataUsage()) return

        _state.value = LocalDataUsage()
        write()
    }

    private fun write() {
        runCatching {
            val current = _state.value

            storage.writeText(
                FILE_NAME,
                json.encodeToString(
                    LocalDataUsageState.serializer(),
                    LocalDataUsageState(
                        sentBytes = current.sentBytes,
                        receivedBytes = current.receivedBytes,
                        sinceMillis = current.sinceMillis
                    )
                )
            )
        }
    }

    private fun read(): LocalDataUsage {
        val text = runCatching { storage.readText(FILE_NAME) }.getOrNull()
            ?: return LocalDataUsage()

        val decoded = runCatching {
            json.decodeFromString(LocalDataUsageState.serializer(), text)
        }.getOrNull() ?: return LocalDataUsage()

        // Version 1 kept one counter set per account; the totals are what the
        // install used, so they are summed once and the split is dropped.
        if (decoded.version < 2) {
            return LocalDataUsage(
                sentBytes = decoded.accounts.values.sumOf { usage -> usage.sentBytes },
                receivedBytes = decoded.accounts.values.sumOf { usage -> usage.receivedBytes },
                sinceMillis = decoded.accounts.values
                    .map { usage -> usage.sinceMillis }
                    .filter { since -> since > 0 }
                    .minOrNull()
                    ?: 0L
            )
        }

        return LocalDataUsage(
            sentBytes = decoded.sentBytes,
            receivedBytes = decoded.receivedBytes,
            sinceMillis = decoded.sinceMillis
        )
    }
}
