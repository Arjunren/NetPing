package com.arjunrenvon.netping

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

private val Background = Color(0xFF0B1119)
private val Panel = Color(0xFF101A25)
private val Raised = Color(0xFF142130)
private val Outline = Color(0xFF263745)
private val Mint = Color(0xFF65E6BE)
private val White = Color(0xFFF1F6FA)
private val Muted = Color(0xFF9FB1C1)
private val Coral = Color(0xFFFFA894)
private val Corners = RoundedCornerShape(22.dp)
private const val Unavailable = "Unavailable"

@Composable
internal fun NetPingApp(
    state: DashboardState,
    permissions: DashboardPermissions,
    onTest: () -> Unit,
    onStop: () -> Unit,
    onLocationPermission: () -> Unit,
    onPhonePermission: () -> Unit,
    onLocationSettings: () -> Unit,
    onRetrySave: () -> Unit
) {
    var history by rememberSaveable { mutableStateOf(false) }
    var expandedId by rememberSaveable { mutableStateOf<Long?>(null) }
    BackHandler(history) {
        if (expandedId != null) expandedId = null else history = false
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Mint, onPrimary = Background, background = Background, onBackground = White,
            surface = Panel, onSurface = White, outline = Outline, error = Coral
        )
    ) {
        Box(
            Modifier.fillMaxSize().background(Background).safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(Modifier.widthIn(max = 660.dp).fillMaxSize().padding(horizontal = 18.dp)) {
                Header(state.network)
                Tabs(history) { history = it }
                if (history) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 16.dp, bottom = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Text("Test history", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            Text("Results saved on this device", color = Muted, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (state.history.isEmpty()) item {
                            PanelCard("Previous tests") {
                                Text(
                                    when {
                                        state.historyLoading -> "Loading saved tests…"
                                        state.storageError != null -> state.storageError
                                        else -> "Completed tests appear here automatically."
                                    },
                                    color = Muted
                                )
                            }
                        }
                        items(state.history, key = { it.id }) { result ->
                            if (result.id == expandedId) {
                                ResultCard(result, showSaveStatus = false, close = { expandedId = null })
                            } else {
                                Surface(
                                    onClick = { expandedId = result.id }, shape = Corners, color = Panel,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Outline)
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(result.networkName ?: result.networkType, fontWeight = FontWeight.SemiBold)
                                            Text(dateLabel(result.endedAt), color = Muted, fontSize = 13.sp)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(result.finalDbm?.let { "$it dBm" } ?: Unavailable, color = Mint)
                                            Text(timeLabel(result.elapsedMs), color = Muted, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }
                        item { Credit() }
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 14.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item { SignalCard(state, onTest, onStop) }
                        state.result?.let { result ->
                            item {
                                ResultCard(result, error = state.storageError, retry = onRetrySave)
                            }
                        }
                        item { PerformanceCard(state.internet) }
                        item {
                            DistanceCard(state, permissions, onLocationPermission, onLocationSettings)
                        }
                        item {
                            NetworkCard(state.displayedNetwork, state.running, permissions, onLocationPermission, onPhonePermission)
                        }
                        item { Credit() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(network: NetworkReading) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 17.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
                .background(Raised).border(1.dp, Outline, RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(24.dp)) {
                val wave = Path().apply {
                    moveTo(size.width * .03f, size.height * .53f)
                    lineTo(size.width * .26f, size.height * .53f)
                    lineTo(size.width * .40f, size.height * .20f)
                    lineTo(size.width * .58f, size.height * .82f)
                    lineTo(size.width * .72f, size.height * .53f)
                    lineTo(size.width * .97f, size.height * .53f)
                }
                drawPath(wave, Mint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Column(Modifier.weight(1f)) {
            Text("NetPing", color = White, fontSize = 25.sp, fontWeight = FontWeight.Bold, lineHeight = 29.sp)
            Text("Network Signal Analyzer", color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        StatusPill(if (network.connected) "Connected" else "Disconnected", if (network.connected) Mint else Muted)
    }
}

@Composable
private fun StatusPill(label: String, color: Color) {
    Row(
        Modifier.clip(CircleShape).background(color.copy(alpha = .09f))
            .border(1.dp, color.copy(alpha = .22f), CircleShape).padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Text(label, color = color, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Tabs(history: Boolean, select: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Panel).border(1.dp, Outline, shape)
            .selectableGroup().padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf("Dashboard", "History").forEachIndexed { index, name ->
            val selected = history == (index == 1)
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                    .background(if (selected) Raised else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { select(index == 1) })
                    .heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(name, color = if (selected) White else Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SignalCard(state: DashboardState, onTest: () -> Unit, onStop: () -> Unit) {
    val network = state.displayedNetwork
    val level = signalQuality(network.dbm, network.transport)
    val status = when {
        state.running -> "Testing"
        state.result != null -> "Test complete"
        else -> "Ready"
    }
    Column(
        Modifier.fillMaxWidth().clip(Corners)
            .background(Brush.verticalGradient(listOf(Raised, Panel)))
            .border(1.dp, Outline, Corners).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Signal strength", Modifier.weight(1f), color = White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            StatusPill(status, if (state.running) Mint else Muted)
        }
        SignalDial(network.dbm, network.transport, level)
        Text(
            listOfNotNull(network.type, network.name).joinToString(" · "),
            color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onTest, enabled = !state.running, modifier = Modifier.weight(1.25f).heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(disabledContainerColor = Outline, disabledContentColor = Muted)
            ) {
                Text("TEST", fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
            }
            OutlinedButton(
                onClick = onStop, enabled = state.running, modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Coral, disabledContentColor = Muted)
            ) {
                Text("STOP", fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
            }
        }
    }
}

@Composable
private fun SignalDial(dbm: Int?, transport: Transport, quality: SignalQuality) {
    val fraction = dbm?.let {
        if (transport == Transport.Wifi) ((it + 95f) / 55f).coerceIn(.025f, 1f)
        else ((it + 130f) / 55f).coerceIn(.025f, 1f)
    } ?: 0f
    val progress by animateFloatAsState(fraction, tween(480), label = "Signal gauge")
    val accent by animateColorAsState(quality.color, tween(350), label = "Signal quality color")
    Box(Modifier.fillMaxWidth().padding(top = 12.dp).height(218.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(210.dp)) {
            val center = this.center
            val radius = size.minDimension * .435f
            val beginning = 140f
            val sweep = 260f
            for (tick in 0..32) {
                val degrees = Math.toRadians((beginning + sweep * tick / 32).toDouble())
                val direction = Offset(cos(degrees).toFloat(), sin(degrees).toFloat())
                val outside = radius + 12.dp.toPx()
                val inside = outside - (if (tick % 4 == 0) 5.dp else 3.dp).toPx()
                val color = if (progress > 0 && tick / 32f <= progress) accent.copy(alpha = .62f) else Outline
                drawLine(color, center + direction * inside, center + direction * outside, 1.dp.toPx(), StrokeCap.Round)
            }
            val diameter = radius * 2
            val origin = Offset(center.x - radius, center.y - radius)
            val arcStroke = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Outline, beginning, sweep, false, origin, Size(diameter, diameter), style = arcStroke)
            if (progress > 0f) {
                drawArc(accent.copy(alpha = .11f), beginning, sweep * progress, false,
                    origin, Size(diameter, diameter), style = Stroke(16.dp.toPx(), cap = StrokeCap.Round))
                drawArc(accent, beginning, sweep * progress, false, origin, Size(diameter, diameter), style = arcStroke)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(dbm?.let { "−${-it}" } ?: "—", color = White, fontFamily = FontFamily.Monospace,
                fontSize = 54.sp, lineHeight = 60.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text("dBm", color = Muted, fontSize = 15.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(8.dp))
            Text(quality.label, color = accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }
}

private data class SignalQuality(val label: String, val color: Color)

private fun signalQuality(dbm: Int?, transport: Transport): SignalQuality {
    if (dbm == null) return SignalQuality(Unavailable, Muted)
    val thresholds = if (transport == Transport.Wifi) listOf(-55, -65, -72, -82) else listOf(-80, -90, -100, -110)
    return when {
        dbm >= thresholds[0] -> SignalQuality("Excellent", Mint)
        dbm >= thresholds[1] -> SignalQuality("Good", Color(0xFFB1E68A))
        dbm >= thresholds[2] -> SignalQuality("Fair", Color(0xFFF5CF6D))
        dbm >= thresholds[3] -> SignalQuality("Weak", Color(0xFFFFA45D))
        else -> SignalQuality("Very Weak", Color(0xFFFF8285))
    }
}

@Composable
private fun PanelCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(Corners).background(Panel)
            .border(1.dp, Outline, Corners).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = White)
        content()
    }
}

@Composable
private fun PerformanceCard(internet: InternetReading) {
    PanelCard("Internet performance") {
        Text("Cloudflare HTTPS · ${internet.status}", color = Muted, style = MaterialTheme.typography.bodySmall)
        MetricPair("↓  Download", stat(internet.download, "Mbps"), "↑  Upload", stat(internet.upload, "Mbps"))
        MetricPair("Ping (HTTPS)", stat(internet.ping, "ms"), "Jitter", stat(internet.jitter, "ms"))
        Metric("Packet loss", stat(internet.packetLoss, "%"))
        Text(
            "Internet speed can vary even when the radio signal is strong. A full measurement round transfers about 5 MB.",
            color = Muted, style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun DistanceCard(
    state: DashboardState,
    permissions: DashboardPermissions,
    onPermission: () -> Unit,
    onLocationSettings: () -> Unit
) {
    val journey = state.journey
    PanelCard("GPS distance") {
        MetricPair("Distance traveled", distanceLabel(journey.meters), "Elapsed", timeLabel(state.elapsedMs))
        Detail("Starting location", coordinates(journey.start))
        Detail("Current location", coordinates(journey.current))
        if (journey.accuracy != null) Detail("Last GPS accuracy", "± ${journey.accuracy.toInt()} m")
        Text(journey.status, color = Muted, style = MaterialTheme.typography.bodySmall)
        when {
            !permissions.preciseLocation && !state.running -> {
                Text("Allow precise location to measure your route and reveal nearby network identifiers when Android permits.",
                    color = Muted, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onPermission) { Text("Allow precise location") }
            }
            !state.running && journey.status.startsWith("GPS is off") ->
                TextButton(onClick = onLocationSettings) { Text("Open location settings") }
        }
    }
}

@Composable
private fun NetworkCard(
    network: NetworkReading,
    running: Boolean,
    permissions: DashboardPermissions,
    onLocationPermission: () -> Unit,
    onPhonePermission: () -> Unit
) {
    val title = when (network.transport) {
        Transport.Wifi -> "Wi-Fi details"
        Transport.Cellular -> "Mobile network details"
        else -> "Network details"
    }
    PanelCard(title) {
        if (network.fields.isEmpty()) Detail("Connection", "Disconnected")
        network.fields.forEach { (label, value) -> Detail(label, value) }
        if (!running && !permissions.preciseLocation && network.transport == Transport.Wifi && network.name == null) {
            Text("Android may require precise location and enabled Location services to reveal SSID and BSSID.",
                color = Muted, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onLocationPermission) { Text("Allow Wi-Fi details") }
        }
        if (!running && !permissions.phoneState && network.transport == Transport.Cellular) {
            Text("Allow phone permission to read the mobile radio technology and signal when available.",
                color = Muted, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onPhonePermission) { Text("Allow mobile details") }
        }
    }
}

@Composable
private fun ResultCard(
    result: TestResult,
    showSaveStatus: Boolean = true,
    error: String? = null,
    retry: () -> Unit = {},
    close: (() -> Unit)? = null
) {
    PanelCard("Test summary") {
        if (close != null) TextButton(onClick = close) { Text("Collapse summary") }
        Text(dateLabel(result.endedAt), color = Muted, style = MaterialTheme.typography.bodySmall)
        Detail("Network type", result.networkType)
        Detail(if (result.networkType == "Wi-Fi") "SSID" else "Network name", result.networkName)
        MetricPair("Final signal", result.finalDbm?.let { "$it dBm" } ?: Unavailable, "Average signal", stat(result.averageDbm, "dBm"))
        Detail("Minimum signal", result.minDbm?.let { "$it dBm" })
        Detail("Maximum signal", result.maxDbm?.let { "$it dBm" })
        Detail("Average download", stat(result.download, "Mbps"))
        Detail("Average upload", stat(result.upload, "Mbps"))
        Detail("Average ping (HTTPS)", stat(result.ping, "ms"))
        Detail("Average jitter", stat(result.jitter, "ms"))
        Detail("Packet loss", stat(result.packetLoss, "%"))
        Detail("Total distance", distanceLabel(result.distance))
        Detail("Test duration", timeLabel(result.elapsedMs))
        if (result.switchedNetwork) Text(
            "The connection changed. Network figures cover the latest connection segment. GPS and duration cover the full test.",
            color = Muted, style = MaterialTheme.typography.bodySmall
        )
        if (result.endedInBackground) Text(
            "Test ended when NetPing left the foreground.", color = Muted, style = MaterialTheme.typography.bodySmall
        )
        if (showSaveStatus) {
            when {
                result.id != 0L -> Text("Saved to history", color = Mint, fontSize = 13.sp)
                error != null -> {
                    Text(error, color = Coral, fontSize = 13.sp)
                    TextButton(onClick = retry) { Text("Retry save") }
                }
                else -> Text("Saving to history…", color = Muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MetricPair(leftLabel: String, leftValue: String, rightLabel: String, rightValue: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Metric(leftLabel, leftValue, Modifier.weight(1f))
        Metric(rightLabel, rightValue, Modifier.weight(1f))
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(Raised).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(label, color = Muted, style = MaterialTheme.typography.bodySmall)
        Text(value, color = White, fontSize = if (value == Unavailable) 14.sp else 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Detail(label: String, value: String?) {
    HorizontalDivider(color = Outline.copy(alpha = .65f))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.bodySmall)
        Text(value ?: Unavailable, Modifier.weight(1.25f), color = if (value == null) Muted else White,
            textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Credit() {
    Text("Developed by Arjunren Von", Modifier.fillMaxWidth().padding(vertical = 10.dp),
        color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
}

private fun dateLabel(epochMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMs))

private fun stat(value: Double?, unit: String): String =
    value?.let { String.format(Locale.getDefault(), "%.1f %s", it, unit) } ?: Unavailable

private fun timeLabel(millis: Long): String {
    val seconds = millis / 1_000L
    val hours = seconds / 3_600
    return if (hours > 0) String.format(Locale.getDefault(), "%d:%02d:%02d", hours, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
}

private fun distanceLabel(meters: Double?): String {
    if (meters == null) return Unavailable
    return if (meters >= 1_000.0) String.format(Locale.getDefault(), "%.2f km", meters / 1_000.0)
    else String.format(Locale.getDefault(), "%.1f m", meters)
}

private fun coordinates(value: Coordinates?): String? =
    value?.let { String.format(Locale.ROOT, "%.5f, %.5f", it.latitude, it.longitude) }
