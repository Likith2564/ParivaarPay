package com.parivaarpay.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.parivaarpay.shared.data.OutboxOperation
import com.parivaarpay.shared.data.OutboxStore

/**
 * Durable on-device outbox backed by SQLite (PRODUCT §8.6). Only request
 * creation payloads, stable idempotency keys and retry counts are stored;
 * pending operations survive process death.
 */
class SqliteOutboxStore(context: Context) : OutboxStore {

    private val helper = object : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE (
                    id TEXT PRIMARY KEY NOT NULL,
                    kind TEXT NOT NULL,
                    idempotency_key TEXT NOT NULL,
                    payload_json TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    attempts INTEGER NOT NULL
                )
                """.trimIndent(),
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS $TABLE")
            onCreate(db)
        }
    }

    @Synchronized
    override fun loadAll(): List<OutboxOperation> {
        val items = mutableListOf<OutboxOperation>()
        helper.readableDatabase.query(
            TABLE,
            arrayOf("id", "kind", "idempotency_key", "payload_json", "created_at", "attempts"),
            null,
            null,
            null,
            null,
            "created_at ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                items += OutboxOperation(
                    id = cursor.getString(0),
                    kind = cursor.getString(1),
                    idempotencyKey = cursor.getString(2),
                    payloadJson = cursor.getString(3),
                    createdAtMillis = cursor.getLong(4),
                    attempts = cursor.getInt(5),
                )
            }
        }
        return items
    }

    @Synchronized
    override fun save(operation: OutboxOperation) {
        val values = ContentValues().apply {
            put("id", operation.id)
            put("kind", operation.kind)
            put("idempotency_key", operation.idempotencyKey)
            put("payload_json", operation.payloadJson)
            put("created_at", operation.createdAtMillis)
            put("attempts", operation.attempts)
        }
        helper.writableDatabase.insertWithOnConflict(
            TABLE,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    override fun delete(id: String) {
        helper.writableDatabase.delete(TABLE, "id = ?", arrayOf(id))
    }

    private companion object {
        const val DB_NAME = "parivaarpay_outbox.db"
        const val DB_VERSION = 1
        const val TABLE = "outbox"
    }
}
