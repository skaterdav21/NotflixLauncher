package com.nuvio.tv.livetv.ondemand

import android.database.sqlite.SQLiteDatabase

internal fun OnDemandDatabase.createM3uEpisodeTable(db: SQLiteDatabase) {
    db.execSQL(
        """CREATE TABLE IF NOT EXISTS m3u_episodes (
            pl TEXT NOT NULL, series TEXT NOT NULL, season INTEGER NOT NULL, episode INTEGER NOT NULL,
            title TEXT NOT NULL, url TEXT NOT NULL, image TEXT)"""
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS m3u_episodes_series ON m3u_episodes(pl, series)")
}
/** Replaces one M3U playlist's episodes with [rows] (read as they're written). */
fun OnDemandDatabase.replaceM3uEpisodes(playlistId: String, rows: Sequence<M3uEpisodeRow>): Int {
    val db = writableDatabase
    var n = 0
    db.beginTransaction()
    try {
        db.delete("m3u_episodes", "pl = ?", arrayOf(playlistId))
        val stmt = db.compileStatement("INSERT INTO m3u_episodes (pl, series, season, episode, title, url, image) VALUES (?,?,?,?,?,?,?)")
        rows.forEach { r ->
            stmt.clearBindings()
            stmt.bindString(1, playlistId)
            stmt.bindString(2, r.series)
            stmt.bindLong(3, r.season.toLong())
            stmt.bindLong(4, r.episode.toLong())
            stmt.bindString(5, r.title)
            stmt.bindString(6, r.url)
            r.image?.let { stmt.bindString(7, it) } ?: stmt.bindNull(7)
            stmt.executeInsert()
            n++
        }
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
    return n
}
fun OnDemandDatabase.clearM3uEpisodes(playlistId: String) {
    writableDatabase.delete("m3u_episodes", "pl = ?", arrayOf(playlistId))
}
/** A series' episodes from an M3U playlist, in order. */
fun OnDemandDatabase.m3uEpisodes(playlistId: String, series: String): List<M3uEpisodeRow> {
    val out = ArrayList<M3uEpisodeRow>()
    readableDatabase.rawQuery(
        "SELECT season, episode, title, url, image FROM m3u_episodes WHERE pl = ? AND series = ? ORDER BY season, episode, rowid",
        arrayOf(playlistId, series)
    ).use { c ->
        while (c.moveToNext()) out += M3uEpisodeRow(series, c.getInt(0), c.getInt(1), c.getString(2), c.getString(3), if (c.isNull(4)) null else c.getString(4))
    }
    return out
}
