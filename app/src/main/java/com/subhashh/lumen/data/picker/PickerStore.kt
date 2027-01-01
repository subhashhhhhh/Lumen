package com.subhashh.lumen.data.picker

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID

/**
 * Keeps [PickerLog] between runs. [collectionId] names this copy of it: when the database is lost, the
 * new one has another name, and the picker starts its own list over.
 */
internal class PickerStore(context: Context) : SQLiteOpenHelper(context, "picker.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE items (id INTEGER PRIMARY KEY, state INTEGER NOT NULL, generation INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE gone (id INTEGER PRIMARY KEY, generation INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE about (collection TEXT NOT NULL, generation INTEGER NOT NULL)")
        db.execSQL("INSERT INTO about VALUES (?, 0)", arrayOf(UUID.randomUUID().toString()))
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    val collectionId: String by lazy {
        readableDatabase.rawQuery("SELECT collection FROM about", null).use { c ->
            c.moveToFirst()
            c.getString(0)
        }
    }

    fun load(): PickerLog {
        val db = readableDatabase
        val items = HashMap<Long, PickerLog.Entry>()
        db.rawQuery("SELECT id, state, generation FROM items", null).use { c ->
            while (c.moveToNext()) items[c.getLong(0)] = PickerLog.Entry(c.getInt(1), c.getLong(2))
        }
        val gone = HashMap<Long, Long>()
        db.rawQuery("SELECT id, generation FROM gone", null).use { c ->
            while (c.moveToNext()) gone[c.getLong(0)] = c.getLong(1)
        }
        val generation = db.rawQuery("SELECT generation FROM about", null).use { c -> if (c.moveToFirst()) c.getLong(0) else 0 }
        return PickerLog(items, gone, generation)
    }

    fun save(changes: PickerLog.Changes, generation: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((id, entry) in changes.put) {
                val row = ContentValues(3).apply {
                    put("id", id)
                    put("state", entry.state)
                    put("generation", entry.generation)
                }
                db.insertWithOnConflict("items", null, row, SQLiteDatabase.CONFLICT_REPLACE)
                db.delete("gone", "id = ?", arrayOf(id.toString()))
            }
            for (id in changes.removed) {
                db.delete("items", "id = ?", arrayOf(id.toString()))
                val row = ContentValues(2).apply {
                    put("id", id)
                    put("generation", generation)
                }
                db.insertWithOnConflict("gone", null, row, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.execSQL("UPDATE about SET generation = ?", arrayOf<Any>(generation))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
