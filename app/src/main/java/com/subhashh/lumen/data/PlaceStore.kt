package com.subhashh.lumen.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Where each photo and video was taken, read from the files once so Places opens at once. An item
 * without a location is kept too, so it isn't read again until it changes. Only a copy of what the
 * files say: losing it costs another read, nothing more.
 */
class PlaceStore private constructor(context: Context) : SQLiteOpenHelper(context, "places.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE locations (media_id INTEGER PRIMARY KEY, modified INTEGER NOT NULL, lat REAL, lon REAL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** An item's file version ([MediaItem.modified]) when it was read, and where it was taken, if it said. */
    data class Entry(val modified: Long, val point: GeoPoint?)

    fun all(): Map<Long, Entry> =
        readableDatabase.rawQuery("SELECT media_id, modified, lat, lon FROM locations", null).use { c ->
            HashMap<Long, Entry>(c.count * 2).apply {
                while (c.moveToNext()) {
                    put(c.getLong(0), Entry(c.getLong(1), if (c.isNull(2) || c.isNull(3)) null else GeoPoint(c.getDouble(2), c.getDouble(3))))
                }
            }
        }

    fun put(entries: Map<Long, Entry>) = inTransaction { db ->
        for ((id, entry) in entries) {
            val row = ContentValues(4).apply {
                put("media_id", id)
                put("modified", entry.modified)
                put("lat", entry.point?.latitude)
                put("lon", entry.point?.longitude)
            }
            db.insertWithOnConflict("locations", null, row, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun remove(ids: Collection<Long>) = inTransaction { db ->
        for (id in ids) db.delete("locations", "media_id = ?", arrayOf(id.toString()))
    }

    private inline fun inTransaction(work: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            work(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        @Volatile private var open: PlaceStore? = null

        fun of(context: Context): PlaceStore =
            open ?: synchronized(this) { open ?: PlaceStore(context.applicationContext).also { open = it } }
    }
}
