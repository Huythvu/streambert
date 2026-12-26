package tv.streambert

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

internal data class CachedScore(val rating: Rating?, val expires: Long)
internal interface ScoreStore {
    fun read(key: String, now: Long): CachedScore?
    fun write(key: String, score: CachedScore, now: Long)
}

internal fun Film.ratingLifetime(today: LocalDate = LocalDate.now()): Long {
    val recent = if (releaseDate.length == 10) releaseDate >= today.minusDays(90).toString()
        else year == today.year.toString()
    return if (recent) 86_400_000L else 604_800_000L
}

// Public scores only. All calls, including the first database open, run on IO.
internal class RatingCache private constructor(context: Context) :
    SQLiteOpenHelper(context, "ratings.db", null, 1), ScoreStore {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE scores (id TEXT PRIMARY KEY, source TEXT, score REAL, expires INTEGER, used INTEGER)")
        db.execSQL("CREATE INDEX recent ON scores(used)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS scores")
        onCreate(db)
    }

    override fun read(key: String, now: Long): CachedScore? {
        val db = writableDatabase
        val score = db.rawQuery("SELECT source,score,expires FROM scores WHERE id=?", arrayOf(key)).use {
            if (!it.moveToFirst()) return null
            val source = RatingSource.valueOf(it.getString(0))
            CachedScore(Rating(source,it.getDouble(1)),it.getLong(2))
        }
        db.execSQL("UPDATE scores SET used=? WHERE id=?", arrayOf(now,key))
        return score
    }

    override fun write(key: String, score: CachedScore, now: Long) {
        val rating = score.rating ?: return
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR REPLACE INTO scores VALUES(?,?,?,?,?)",
                arrayOf(key,rating.source.name,rating.value,score.expires,now))
            db.execSQL("DELETE FROM scores WHERE rowid IN (SELECT rowid FROM scores ORDER BY used DESC, rowid DESC LIMIT -1 OFFSET 2000)")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    companion object {
        private var instance: RatingCache? = null
        @Synchronized fun shared(context: Context) = instance ?: RatingCache(context.applicationContext).also { instance = it }
    }
}
