package pl.karteczki

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

// Tyle z API bazy Androida, ile używa Repo, na sterowniku JDBC.

abstract class SQLiteOpenHelper(context: Context, name: String, @Suppress("UNUSED_PARAMETER") factory: Nothing?, version: Int) : AutoCloseable {
    abstract fun onCreate(db: SQLiteDatabase)
    abstract fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int)

    private val open = lazy {
        SQLiteDatabase(DriverManager.getConnection("jdbc:sqlite:" + File(context.filesDir, name))).also { db ->
            val old = db.rawQuery("PRAGMA user_version", null).use { it.moveToNext(); it.getInt(0) }
            if (old != version) db.transaction {
                if (old == 0) onCreate(db) else onUpgrade(db, old, version)
                execSQL("PRAGMA user_version=$version")
            }
        }
    }
    val writableDatabase by open

    override fun close() { if (open.isInitialized()) writableDatabase.close() }
}

class SQLiteDatabase(val connection: Connection) : AutoCloseable by connection {
    fun execSQL(sql: String) { connection.createStatement().use { it.execute(sql) } }
    fun compileStatement(sql: String) = SQLiteStatement(connection.prepareStatement(sql))

    fun rawQuery(sql: String, args: Array<out String>?): Cursor {
        val s = connection.prepareStatement(sql)
        args?.forEachIndexed { i, a -> s.setString(i + 1, a) }
        return Cursor(s, s.executeQuery())
    }

    inline fun <T> transaction(body: SQLiteDatabase.() -> T): T {
        connection.autoCommit = false
        try {
            return body().also { connection.commit() }
        } catch (e: Throwable) {
            connection.rollback()
            throw e
        } finally {
            connection.autoCommit = true
        }
    }
}

class SQLiteStatement(private val s: PreparedStatement) : AutoCloseable by s {
    fun bindNull(i: Int) = s.setNull(i, Types.NULL)
    fun bindString(i: Int, v: String) = s.setString(i, v)
    fun bindLong(i: Int, v: Long) = s.setLong(i, v)
    fun executeUpdateDelete() = s.executeUpdate()
}

/** Kolumny od zera, jak w Androidzie. */
class Cursor(private val s: PreparedStatement, private val r: ResultSet) : AutoCloseable {
    fun moveToNext() = r.next()
    fun getString(i: Int): String = r.getString(i + 1)
    fun getInt(i: Int) = r.getInt(i + 1)
    fun getLong(i: Int) = r.getLong(i + 1)
    fun isNull(i: Int) = r.getObject(i + 1) == null
    override fun close() = s.close()
}
