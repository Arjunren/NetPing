package com.arjunrenvon.netping

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class DashboardState(
    val network: NetworkReading = NetworkReading(),
    val frozenNetwork: NetworkReading? = null,
    val running: Boolean = false,
    val internet: InternetReading = InternetReading(),
    val journey: Journey = Journey(),
    val elapsedMs: Long = 0L,
    val result: TestResult? = null,
    val history: List<TestResult> = emptyList(),
    val historyLoading: Boolean = true,
    val storageError: String? = null
) {
    val displayedNetwork get() = frozenNetwork ?: network
}

internal class NetPingViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(DashboardState())
    val state = mutableState.asStateFlow()
    private val monitor = NetworkMonitor(application) { refresh() }
    private val probe = InternetProbe()
    private var foreground = false
    private var clockJob: Job? = null
    private var internetJob: Job? = null
    private var tracker: LocationTracker? = null
    private var session: Session? = null

    init {
        viewModelScope.launch {
            val rows = withContext(Dispatchers.IO) {
                runCatching { ResultsStore(application).use { it.readAll() } }
            }
            mutableState.update {
                if (rows.isSuccess) it.copy(history = (it.history + rows.getOrThrow()).distinctBy(TestResult::id),
                    historyLoading = false)
                else it.copy(historyLoading = false, storageError = "Saved tests could not be loaded")
            }
        }
    }

    fun setForeground(visible: Boolean) {
        foreground = visible
        if (visible) {
            monitor.start()
            refresh()
        } else {
            monitor.stop()
        }
    }

    fun refreshPermissions() {
        if (!foreground) return
        monitor.stop()
        monitor.start()
        refresh()
    }

    fun start() {
        if (session != null) return
        val network = monitor.read()
        val started = Session(SystemClock.elapsedRealtime())
        session = started
        mutableState.update {
            it.copy(network = network, running = true, frozenNetwork = null, journey = Journey(),
                elapsedMs = 0, result = null, internet = InternetReading(status = "Waiting for a connection"),
                storageError = null)
        }
        tracker = LocationTracker(getApplication()) { journey ->
            mutableState.update { it.copy(journey = journey) }
        }.also { it.start() }
        refresh(sampleSignal = true)
        clockJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000)
                tracker?.checkFix()
                refresh(sampleSignal = true)
            }
        }
    }

    fun stop(endedInBackground: Boolean = false) {
        val finished = session ?: return
        val snapshot = mutableState.value
        val segment = finished.segment
        session = null
        clockJob?.cancel()
        clockJob = null
        internetJob?.cancel()
        internetJob = null
        tracker?.stop()
        tracker = null
        val elapsed = SystemClock.elapsedRealtime() - finished.startedAt
        val measuredNetwork = segment?.reading ?: snapshot.network
        if (segment != null && segment.lastSample != measuredNetwork.dbm) segment.sample(measuredNetwork.dbm)
        val result = TestResult(
            endedAt = System.currentTimeMillis(),
            elapsedMs = elapsed,
            networkType = measuredNetwork.type,
            networkName = measuredNetwork.name,
            finalDbm = segment?.reading?.dbm,
            averageDbm = segment?.signal?.average,
            minDbm = segment?.signal?.min?.toInt(),
            maxDbm = segment?.signal?.max?.toInt(),
            download = segment?.download?.average,
            upload = segment?.upload?.average,
            ping = segment?.ping?.average,
            jitter = segment?.jitter?.average,
            packetLoss = null,
            distance = snapshot.journey.meters,
            switchedNetwork = finished.switched,
            endedInBackground = endedInBackground
        )
        mutableState.update {
            val gpsStatus = when {
                it.journey.meters != null -> "GPS tracking ended"
                it.journey.status.startsWith("Waiting") || it.journey.status.startsWith("GPS fix") ->
                    "No usable GPS fix was recorded"
                else -> it.journey.status
            }
            it.copy(running = false, elapsedMs = elapsed, result = result,
                frozenNetwork = measuredNetwork,
                internet = (segment?.latest ?: InternetReading()).copy(status = "Test ended"),
                journey = it.journey.copy(status = gpsStatus))
        }
        save(result)
    }

    fun retrySave() {
        val result = state.value.result ?: return
        if (result.id == 0L && state.value.storageError != null) save(result)
    }

    private fun save(result: TestResult) {
        mutableState.update { it.copy(storageError = null) }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Finish an already requested save if the activity closes during the database write.
            val saved = withContext(NonCancellable + Dispatchers.IO) {
                runCatching { ResultsStore(getApplication()).use { it.insert(result) } }
            }
            mutableState.update { current ->
                val stored = saved.getOrNull()
                    ?: return@update current.copy(storageError = "This result could not be saved")
                current.copy(
                    history = (listOf(stored) + current.history).sortedByDescending(TestResult::id),
                    result = if (current.result == result) stored else current.result
                )
            }
        }
    }

    private fun refresh(sampleSignal: Boolean = false) {
        val reading = monitor.read()
        val active = session
        mutableState.update {
            it.copy(network = reading, elapsedMs = active?.let { session ->
                SystemClock.elapsedRealtime() - session.startedAt
            } ?: it.elapsedMs)
        }
        if (active == null) return
        val old = active.segment
        if (!reading.connected) {
            internetJob?.cancel()
            internetJob = null
            mutableState.update { it.copy(internet = InternetReading(status = "Waiting for a connection")) }
            return
        }
        val changed = old == null || old.reading.route != reading.route ||
            old.reading.transport != reading.transport || old.reading.technology() != reading.technology()
        val segment = if (changed) {
            internetJob?.cancel()
            internetJob = null
            if (old != null) active.switched = true
            Segment(reading).also {
                active.segment = it
                mutableState.update { state -> state.copy(internet = it.latest) }
            }
        } else requireNotNull(old)
        segment.reading = reading.copy(name = reading.name ?: segment.reading.name)
        if (changed || sampleSignal) segment.sample(reading.dbm)

        if (!reading.validated) {
            internetJob?.cancel()
            internetJob = null
            mutableState.update { it.copy(internet = segment.latest.copy(status = "Internet connection unverified")) }
        } else if (internetJob == null) {
            val route = requireNotNull(reading.route)
            internetJob = viewModelScope.launch {
                while (isActive) {
                    var batch = InternetReading()
                    probe.measure(route) { update ->
                        if (session !== active || active.segment !== segment) return@measure
                        if (update.ping != null && batch.ping == null) segment.ping.add(update.ping)
                        if (update.jitter != null && batch.jitter == null) segment.jitter.add(update.jitter)
                        if (update.download != null && batch.download == null) segment.download.add(update.download)
                        if (update.upload != null && batch.upload == null) segment.upload.add(update.upload)
                        batch = update
                        segment.latest = InternetReading(
                            download = update.download ?: segment.latest.download,
                            upload = update.upload ?: segment.latest.upload,
                            ping = update.ping ?: segment.latest.ping,
                            jitter = update.jitter ?: segment.latest.jitter,
                            status = update.status
                        )
                        mutableState.update { it.copy(internet = segment.latest) }
                    }
                    delay(20_000)
                }
            }
        }
    }

    override fun onCleared() {
        monitor.stop()
        tracker?.stop()
    }

    private class Session(val startedAt: Long) {
        var segment: Segment? = null
        var switched = false
    }

    private class Segment(var reading: NetworkReading) {
        val signal = Samples()
        val download = Samples()
        val upload = Samples()
        val ping = Samples()
        val jitter = Samples()
        var latest = InternetReading(status = "Waiting for internet measurements")
        var lastSample: Int? = null
            private set

        fun sample(dbm: Int?) {
            lastSample = dbm
            dbm?.let { signal.add(it.toDouble()) }
        }
    }
}

private fun NetworkReading.technology() =
    if (transport == Transport.Cellular) fields.firstOrNull { it.first == "Technology" }?.second else null
