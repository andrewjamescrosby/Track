package com.blyzard.track

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Tracks and their points, in SQLite on the phone.
 *
 * Each point is written as it arrives, so a track survives the app being killed.
 * A track is "unsaved" from Start until the user names and saves it.
 */
class TrackDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "tracks.db", null, 4) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE tracks(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL DEFAULT '',
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                saved INTEGER NOT NULL DEFAULT 0,
                distance_m REAL NOT NULL DEFAULT 0,
                interval_s INTEGER NOT NULL DEFAULT 0,
                paused_ms INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL(
            """CREATE TABLE points(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                alt REAL,
                acc REAL,
                speed REAL,
                time INTEGER NOT NULL,
                segment INTEGER NOT NULL DEFAULT 0,
                bearing REAL)"""
        )
        db.execSQL("CREATE INDEX points_track ON points(track_id, id)")
        createPlaceCache(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createPlaceCache(db)
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE points ADD COLUMN segment INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE tracks ADD COLUMN paused_ms INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) db.execSQL("ALTER TABLE points ADD COLUMN bearing REAL")
    }

    /** What OpenStreetMap said is at a spot, so each spot is asked about once. */
    private fun createPlaceCache(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS place_cache(
                key TEXT PRIMARY KEY,
                json TEXT NOT NULL,
                fetched_at INTEGER NOT NULL)"""
        )
    }

    fun clearPlaceCache() {
        writableDatabase.delete("place_cache", null, null)
    }

    fun cachedPlaces(key: String): String? =
        readableDatabase.rawQuery("SELECT json FROM place_cache WHERE key = ?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    fun cachePlaces(key: String, json: String) {
        val v = ContentValues().apply {
            put("key", key)
            put("json", json)
            put("fetched_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("place_cache", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun createTrack(startedAt: Long, intervalSec: Int): Long {
        val v = ContentValues().apply {
            put("started_at", startedAt)
            put("interval_s", intervalSec)
        }
        return writableDatabase.insertOrThrow("tracks", null, v)
    }

    fun addPoint(trackId: Long, p: TrackPoint) {
        val v = ContentValues().apply {
            put("track_id", trackId)
            put("lat", p.lat)
            put("lon", p.lon)
            if (p.altitude != null) put("alt", p.altitude)
            if (p.accuracy != null) put("acc", p.accuracy)
            if (p.speed != null) put("speed", p.speed)
            put("time", p.time)
            put("segment", p.segment)
            if (p.bearing != null) put("bearing", p.bearing)
        }
        writableDatabase.insertOrThrow("points", null, v)
    }

    fun setPausedMs(trackId: Long, pausedMs: Long) {
        val v = ContentValues().apply { put("paused_ms", pausedMs) }
        writableDatabase.update("tracks", v, "id = ?", arrayOf(trackId.toString()))
    }

    fun setEnded(trackId: Long, endedAt: Long) {
        val v = ContentValues().apply { put("ended_at", endedAt) }
        writableDatabase.update("tracks", v, "id = ?", arrayOf(trackId.toString()))
    }

    /** Names the track and marks it saved, working out its length and end time from its points. */
    fun saveTrack(trackId: Long, name: String) {
        val pts = points(trackId)
        val v = ContentValues().apply {
            put("name", name)
            put("saved", 1)
            put("distance_m", TrackMath.distance(pts))
        }
        val db = writableDatabase
        db.update("tracks", v, "id = ?", arrayOf(trackId.toString()))
        if (pts.isNotEmpty()) {
            db.execSQL(
                "UPDATE tracks SET ended_at = ? WHERE id = ? AND ended_at IS NULL",
                arrayOf<Any>(pts.last().time, trackId)
            )
        }
    }

    fun rename(trackId: Long, name: String) {
        val v = ContentValues().apply { put("name", name) }
        writableDatabase.update("tracks", v, "id = ?", arrayOf(trackId.toString()))
    }

    fun deleteTrack(trackId: Long) {
        writableDatabase.delete("tracks", "id = ?", arrayOf(trackId.toString()))
    }

    fun deleteAll() {
        writableDatabase.delete("tracks", null, null)
    }

    fun savedTracks(): List<Track> = queryTracks("saved = 1", null, "started_at DESC")

    fun track(trackId: Long): Track? =
        queryTracks("id = ?", arrayOf(trackId.toString()), null).firstOrNull()

    /** A track that was recorded but never saved or discarded, other than [exceptId]. */
    fun unsavedTrack(exceptId: Long = -1): Track? =
        queryTracks("saved = 0 AND id != ?", arrayOf(exceptId.toString()), "started_at ASC").firstOrNull()

    private fun queryTracks(where: String, args: Array<String>?, order: String?): List<Track> {
        val sql = "SELECT t.id, t.name, t.started_at, t.ended_at, t.saved, t.distance_m, t.interval_s, t.paused_ms, " +
            "(SELECT COUNT(*) FROM points p WHERE p.track_id = t.id) FROM tracks t WHERE " + where +
            (if (order != null) " ORDER BY $order" else "")
        val out = ArrayList<Track>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Track(
                        id = c.getLong(0),
                        name = c.getString(1),
                        startedAt = c.getLong(2),
                        endedAt = if (c.isNull(3)) null else c.getLong(3),
                        saved = c.getInt(4) == 1,
                        distanceM = c.getDouble(5),
                        intervalSec = c.getInt(6),
                        pausedMs = c.getLong(7),
                        pointCount = c.getInt(8),
                    )
                )
            }
        }
        return out
    }

    fun points(trackId: Long): List<TrackPoint> {
        val out = ArrayList<TrackPoint>()
        readableDatabase.rawQuery(
            "SELECT lat, lon, alt, acc, speed, time, segment, bearing FROM points WHERE track_id = ? ORDER BY id",
            arrayOf(trackId.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(readPoint(c))
        }
        return out
    }

    private fun readPoint(c: Cursor) = TrackPoint(
        lat = c.getDouble(0),
        lon = c.getDouble(1),
        altitude = if (c.isNull(2)) null else c.getDouble(2),
        accuracy = if (c.isNull(3)) null else c.getFloat(3),
        speed = if (c.isNull(4)) null else c.getFloat(4),
        time = c.getLong(5),
        segment = c.getInt(6),
        bearing = if (c.isNull(7)) null else c.getFloat(7),
    )

    companion object {
        @Volatile
        private var instance: TrackDb? = null

        fun get(ctx: Context): TrackDb =
            instance ?: synchronized(this) {
                instance ?: TrackDb(ctx.applicationContext).also { instance = it }
            }
    }
}
