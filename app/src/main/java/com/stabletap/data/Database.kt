package com.stabletap.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

enum class Direction { SENT, RECEIVED }
enum class TxStatus { PENDING, CONFIRMED, FAILED }

@Entity(tableName = "transactions")
data class TxEntity(
    @PrimaryKey val reference: String,
    val direction: Direction,
    val amount: String,
    val counterparty: String?,
    val signature: String?,
    val status: TxStatus,
    val offline: Boolean,
    /** Transação assinada (base64) aguardando envio — só no modo offline. */
    val rawTx: String?,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface TxDao {
    @Query("SELECT * FROM transactions ORDER BY createdAt DESC")
    fun all(): Flow<List<TxEntity>>

    @Query("SELECT * FROM transactions WHERE rawTx IS NOT NULL AND status = 'PENDING'")
    suspend fun pendingBroadcast(): List<TxEntity>

    @Query("SELECT * FROM transactions WHERE reference = :ref")
    suspend fun get(ref: String): TxEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tx: TxEntity)

    @Query("UPDATE transactions SET status = :status, signature = COALESCE(:signature, signature) WHERE reference = :ref")
    suspend fun updateStatus(ref: String, status: TxStatus, signature: String?)
}

@Database(entities = [TxEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun txDao(): TxDao

    companion object {
        fun create(context: Context) = Room.databaseBuilder(context, AppDatabase::class.java, "stabletap.db").build()
    }
}
