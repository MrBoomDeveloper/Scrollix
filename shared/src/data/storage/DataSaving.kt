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

/** Traffic counted on this device for the last 30 days. */
@Serializable
data class LocalDataUsage(
    val sentBytes: Long = 0L,
    val receivedBytes: Long = 0L,
    /** Start of the oldest day included in the rolling window. */
    val sinceMillis: Long = 0L
) {
    val totalBytes: Long get() = sentBytes + receivedBytes
}

/** One calendar day (UTC) of traffic, for the rolling month window. */
@Serializable
private data class DayUsage(
    val sentBytes: Long = 0L,
    val receivedBytes: Long = 0L
)

@Serializable
private data class LocalDataUsageState(
    val version: Int = 3,
    /** Day index (epoch day) to the traffic counted that day. */
    val days: Map<String, DayUsage> = emptyMap(),
    /** Legacy aggregate counters, read only to migrate older files. */
    val sentBytes: Long = 0L,
    val receivedBytes: Long = 0L,
    val sinceMillis: Long = 0L,
    /** Only read to migrate files written when the counters were per account. */
    val accounts: Map<String, LocalDataUsage> = emptyMap()
)

/**
 * Traffic statistics kept in this device's storage instead of read from the
 * provider. Only the last 30 days are retained: older days are dropped when a
 * new byte is counted, so the numbers describe current usage rather than a
 * lifetime total that can never go down.
 */
object DataUsageStore {
    private const val FILE_NAME = "data-usage.json"
    private const val WINDOW_DAYS = 30L
    private const val DAY_MILLIS = 24L * 60L * 60L * 1000L

    private val json = Json {
        ignoreUnknownKeys = true
    }

    private val storage by lazy { createPlatformStorage() }

    private var days: MutableMap<Long, DayUsage> = readDays()

    private val _state = MutableStateFlow(summarize(days))
    val state: StateFlow<LocalDataUsage> = _state.asStateFlow()

    fun snapshot(): LocalDataUsage = _state.value

    fun record(sentBytes: Long = 0L, receivedBytes: Long = 0L) {
        if (sentBytes <= 0 && receivedBytes <= 0) return

        prune()

        val today = currentTimeMillis() / DAY_MILLIS
        val previous = days[today] ?: DayUsage()

        days[today] = DayUsage(
            sentBytes = previous.sentBytes + sentBytes.coerceAtLeast(0L),
            receivedBytes = previous.receivedBytes + receivedBytes.coerceAtLeast(0L)
        )

        _state.value = summarize(days)
        write()
    }

    private fun prune() {
        val oldest = currentTimeMillis() / DAY_MILLIS - (WINDOW_DAYS - 1)
        days.keys.retainAll { day -> day >= oldest }
    }

    private fun summarize(days: Map<Long, DayUsage>): LocalDataUsage {
        val oldest = currentTimeMillis() / DAY_MILLIS - (WINDOW_DAYS - 1)
        val visible = days.filterKeys { day -> day >= oldest }

        if (visible.isEmpty()) return LocalDataUsage()

        return LocalDataUsage(
            sentBytes = visible.values.sumOf { usage -> usage.sentBytes },
            receivedBytes = visible.values.sumOf { usage -> usage.receivedBytes },
            sinceMillis = visible.keys.min() * DAY_MILLIS
        )
    }

    private fun write() {
        runCatching {
            storage.writeText(
                FILE_NAME,
                json.encodeToString(
                    LocalDataUsageState.serializer(),
                    LocalDataUsageState(
                        days = days.entries.associate { (day, usage) ->
                            day.toString() to usage
                        }
                    )
                )
            )
        }
    }

    private fun readDays(): MutableMap<Long, DayUsage> {
        val text = runCatching { storage.readText(FILE_NAME) }.getOrNull()
            ?: return mutableMapOf()

        val decoded = runCatching {
            json.decodeFromString(LocalDataUsageState.serializer(), text)
        }.getOrNull() ?: return mutableMapOf()

        if (decoded.version >= 3) {
            return decoded.days.mapNotNull { (key, usage) ->
                key.toLongOrNull()?.let { day -> day to usage }
            }.toMap(mutableMapOf())
        }

        // Older files kept a lifetime aggregate; it cannot be split into days,
        // so it is credited to today and ages out of the window normally.
        val sent = if (decoded.version < 2) {
            decoded.accounts.values.sumOf { usage -> usage.sentBytes }
        } else {
            decoded.sentBytes
        }
        val received = if (decoded.version < 2) {
            decoded.accounts.values.sumOf { usage -> usage.receivedBytes }
        } else {
            decoded.receivedBytes
        }

        if (sent <= 0 && received <= 0) return mutableMapOf()

        val today = currentTimeMillis() / DAY_MILLIS
        return mutableMapOf(today to DayUsage(sent, received))
    }
}
