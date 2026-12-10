package com.cyphera.chillaxe.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.cyphera.chillaxe.policy.AppRule
import com.cyphera.chillaxe.policy.Bucket
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "app_rules")
data class AppRuleEntity(
    @PrimaryKey val pkg: String,
    val bucket: String,
    val limitMinutes: Int?,
) {
    fun toRule(): AppRule? {
        val b = Bucket.entries.firstOrNull { it.name == bucket } ?: return null
        return try {
            AppRule(pkg, b, if (b == Bucket.LIMITED) limitMinutes else null)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        fun of(rule: AppRule) = AppRuleEntity(rule.pkg, rule.bucket.name, rule.limitMinutes)
    }
}

@Entity(tableName = "banned_sites")
data class BannedSiteEntity(
    @PrimaryKey val domain: String,
    val addedAtMs: Long,
)

/** One applied loosening action: when, what, and the reason the owner typed. */
@Entity(tableName = "reasons")
data class ReasonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMs: Long,
    val change: String,
    val reason: String,
)

/** One passphrase submission in the Unlock flow. */
@Entity(tableName = "attempts")
data class AttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMs: Long,
    val success: Boolean,
)

@Dao
interface RuleDao {
    @Query("SELECT * FROM app_rules")
    suspend fun all(): List<AppRuleEntity>

    @Query("SELECT * FROM app_rules")
    fun observe(): Flow<List<AppRuleEntity>>

    @Upsert
    suspend fun upsert(rules: List<AppRuleEntity>)

    @Query("DELETE FROM app_rules WHERE pkg = :pkg")
    suspend fun delete(pkg: String)
}

@Dao
interface SiteDao {
    @Query("SELECT * FROM banned_sites ORDER BY domain")
    fun observe(): Flow<List<BannedSiteEntity>>

    @Query("SELECT * FROM banned_sites")
    suspend fun all(): List<BannedSiteEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(site: BannedSiteEntity)

    @Query("DELETE FROM banned_sites WHERE domain = :domain")
    suspend fun delete(domain: String)
}

@Dao
interface LogDao {
    @Insert
    suspend fun addReason(entry: ReasonEntity)

    @Query("SELECT * FROM reasons ORDER BY timeMs DESC")
    fun observeReasons(): Flow<List<ReasonEntity>>

    @Insert
    suspend fun addAttempt(entry: AttemptEntity)

    @Query("SELECT COUNT(*) FROM attempts WHERE timeMs >= :sinceMs")
    fun observeAttemptsSince(sinceMs: Long): Flow<Int>
}

@Database(
    entities = [AppRuleEntity::class, BannedSiteEntity::class, ReasonEntity::class, AttemptEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class ChillaxeDb : RoomDatabase() {
    abstract fun rules(): RuleDao
    abstract fun sites(): SiteDao
    abstract fun logs(): LogDao

    companion object {
        const val NAME = "chillaxe.db"
    }
}
