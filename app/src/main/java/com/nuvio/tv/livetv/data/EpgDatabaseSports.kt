package com.nuvio.tv.livetv.data

import android.database.sqlite.SQLiteDatabase
import com.nuvio.tv.livetv.data.EpgDatabase.SportsRowsInfo
import com.nuvio.tv.livetv.data.EpgDatabase.SportsRowsWriter

internal fun EpgDatabase.ensureSportsTables(db: SQLiteDatabase) {
    db.execSQL(
        """CREATE TABLE IF NOT EXISTS sports_rows (
            ch TEXT NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL,
            descr TEXT, cat TEXT, nt TEXT NOT NULL, nd TEXT NOT NULL)"""
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS sports_rows_start ON sports_rows(start)")
    db.execSQL("CREATE TABLE IF NOT EXISTS sports_words (w TEXT PRIMARY KEY)")
}
/** The sports-shows table's details, or null when there's none (never built, or being rebuilt). */
fun EpgDatabase.sportsRowsInfo(): SportsRowsInfo? = runCatching {
    readableDatabase.rawQuery("SELECT v FROM meta WHERE k = 'sports_rows'", null).use { c ->
        if (!c.moveToFirst()) return@use null
        val stamp = c.getString(0) ?: return@use null
        val f = stamp.split('|')
        if (f.size < 4) null else SportsRowsInfo(stamp, f[0].toLong(), f[1].toLong(), f[2].toLong(), f[3].toInt(),
            f.getOrNull(5)?.toIntOrNull() ?: 0, f.getOrNull(6)?.toLongOrNull() ?: Long.MAX_VALUE,
            f.getOrNull(7)?.toIntOrNull() ?: Int.MAX_VALUE, f.getOrNull(8)?.toLongOrNull() ?: Long.MAX_VALUE)
    }
}.getOrNull()
/** The words the sports-shows table was built for (every show naming one of them is in it). */
fun EpgDatabase.sportsRowsWords(): Set<String> = runCatching {
    val out = HashSet<String>()
    readableDatabase.rawQuery("SELECT w FROM sports_words", null).use { c -> while (c.moveToNext()) out += c.getString(0) }
    out
}.getOrDefault(emptySet())
fun EpgDatabase.startSportsRows(): SportsRowsWriter = SportsRowsWriter()
