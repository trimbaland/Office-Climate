package com.officeclimate

import android.content.Context
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/** Read-only socket accounting, independent of automation and simulation. */
object EnergyLedger {
    private val zone = ZoneId.of("Europe/London")
    private const val MAX_GAP = 20L * 60_000L
    private fun prefs(c: Context) = c.getSharedPreferences("energy_ledger_v1", Context.MODE_PRIVATE)
    private fun load(c: Context): JSONObject = try {
        JSONObject(prefs(c).getString("ledger", "{}") ?: "{}")
    } catch (_: Exception) { JSONObject() }
    private fun save(c: Context, ledger: JSONObject) {
        prefs(c).edit().putString("ledger", ledger.toString()).apply()
    }
    @Synchronized fun history(c: Context): String = load(c).toString()
    @Synchronized fun breakChain(c: Context) {
        try {
            val ledger = load(c)
            ledger.remove("lastAt")
            ledger.remove("lastState")
            save(c, ledger)
        } catch (_: Exception) { /* accounting must not interrupt monitoring */ }
    }
    @Synchronized fun record(c: Context, snapshot: JSONObject) {
        try {
            val at = snapshot.optLong("checkedAtMs", 0)
            val state = snapshot.optString("plug", "unknown")
            if (!snapshot.optBoolean("ok") || !snapshot.optBoolean("plugMatched") ||
                at <= 0 || at > System.currentTimeMillis() + 60_000 ||
                (state != "on" && state != "off") || snapshot.has("error")) {
                breakChain(c); return
            }
            val ledger = load(c)
            val days = ledger.optJSONObject("days") ?: JSONObject()
            val previous = ledger.optLong("lastAt", 0)
            val previousState = ledger.optString("lastState", "")
            val highWater = ledger.optLong("highWaterAt", 0)
            if (at < highWater) { breakChain(c); return }
            if (at == highWater) return
            // Do not bridge missing checks, failures or clock reversals.
            if (previous > 0 && at > previous && at - previous <= MAX_GAP &&
                (previousState == "on" || previousState == "off")) {
                if (state == previousState) {
                    add(days, previous, at, state == "on")
                } else {
                    // Midpoint assumption; it is not an observed switching event.
                    val mid = previous + (at - previous) / 2
                    add(days, previous, mid, previousState == "on")
                    add(days, mid, at, state == "on")
                }
            }
            val cutoff = Instant.ofEpochMilli(at).atZone(zone).toLocalDate().minusDays(89).toString()
            for (key in days.keys().asSequence().toList()) if (key < cutoff) days.remove(key)
            ledger.put("days", days).put("lastAt", at).put("lastState", state).put("highWaterAt", at)
            save(c, ledger)
        } catch (_: Exception) { /* accounting must not interrupt monitoring */ }
    }
    private fun add(days: JSONObject, from: Long, until: Long, on: Boolean) {
        var cursor = from
        while (cursor < until) {
            val date = Instant.ofEpochMilli(cursor).atZone(zone).toLocalDate()
            val key = date.toString()
            val end = minOf(date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), until)
            val duration = end - cursor
            val day = days.optJSONObject(key) ?: JSONObject()
            day.put("coveredMs", day.optLong("coveredMs", 0) + duration)
            day.put("onMs", day.optLong("onMs", 0) + if (on) duration else 0L)
            days.put(key, day)
            cursor = end
        }
    }
}
