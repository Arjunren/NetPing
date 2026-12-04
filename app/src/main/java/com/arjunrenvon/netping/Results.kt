package com.arjunrenvon.netping

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

internal data class TestResult(
    val id: Long = 0,
    val endedAt: Long,
    val elapsedMs: Long,
    val networkType: String,
    val networkName: String?,
    val finalDbm: Int?,
    val averageDbm: Double?,
    val minDbm: Int?,
    val maxDbm: Int?,
    val download: Double?,
    val upload: Double?,
    val ping: Double?,
    val jitter: Double?,
    val packetLoss: Double?,
    val distance: Double?,
    val switchedNetwork: Boolean,
    val endedInBackground: Boolean
)

internal class ResultsStore(context: Context) : SQLiteOpenHelper(context, "netping.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE results (id INTEGER PRIMARY KEY, result TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun insert(result: TestResult): TestResult {
        val json = JSONObject().apply {
            put("endedAt", result.endedAt)
            put("elapsedMs", result.elapsedMs)
            put("networkType", result.networkType)
            put("networkName", result.networkName)
            put("finalDbm", result.finalDbm)
            put("averageDbm", result.averageDbm)
            put("minDbm", result.minDbm)
            put("maxDbm", result.maxDbm)
            put("download", result.download)
            put("upload", result.upload)
            put("ping", result.ping)
            put("jitter", result.jitter)
            put("packetLoss", result.packetLoss)
            put("distance", result.distance)
            put("switchedNetwork", result.switchedNetwork)
            put("endedInBackground", result.endedInBackground)
        }
        val values = ContentValues().apply { put("result", json.toString()) }
        return result.copy(id = writableDatabase.insertOrThrow("results", null, values))
    }

    fun readAll(): List<TestResult> = readableDatabase.query(
        "results", arrayOf("id", "result"), null, null, null, null, "id DESC"
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val value = JSONObject(cursor.getString(1))
                add(TestResult(
                    id = cursor.getLong(0),
                    endedAt = value.getLong("endedAt"),
                    elapsedMs = value.getLong("elapsedMs"),
                    networkType = value.getString("networkType"),
                    networkName = value.optString("networkName").takeUnless(String::isEmpty),
                    finalDbm = value.intOrNull("finalDbm"),
                    averageDbm = value.doubleOrNull("averageDbm"),
                    minDbm = value.intOrNull("minDbm"),
                    maxDbm = value.intOrNull("maxDbm"),
                    download = value.doubleOrNull("download"),
                    upload = value.doubleOrNull("upload"),
                    ping = value.doubleOrNull("ping"),
                    jitter = value.doubleOrNull("jitter"),
                    packetLoss = value.doubleOrNull("packetLoss"),
                    distance = value.doubleOrNull("distance"),
                    switchedNetwork = value.optBoolean("switchedNetwork"),
                    endedInBackground = value.optBoolean("endedInBackground")
                ))
            }
        }
    }
}

private fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else getInt(key)
private fun JSONObject.doubleOrNull(key: String): Double? = if (isNull(key)) null else getDouble(key)

internal class Samples {
    private var total = 0.0
    private var count = 0L
    var min: Double? = null
        private set
    var max: Double? = null
        private set

    val average: Double? get() = if (count == 0L) null else total / count

    fun add(value: Double) {
        total += value
        count++
        min = min?.let { minOf(it, value) } ?: value
        max = max?.let { maxOf(it, value) } ?: value
    }
}
