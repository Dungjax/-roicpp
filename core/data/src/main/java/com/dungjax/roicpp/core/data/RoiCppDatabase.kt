package com.dungjax.roicpp.core.data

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
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import javax.inject.Singleton

@Entity(tableName = "recent_projects")
data class RecentProjectEntity(
    @PrimaryKey val path: String,
    val name: String,
    val lastOpenedEpochMs: Long
)

@Entity(tableName = "installed_packages")
data class InstalledPackageEntity(
    @PrimaryKey val id: String,
    val name: String,
    val version: String,
    val sha256: String,
    val installedAtEpochMs: Long
)

@Dao
interface RecentProjectDao {
    @Query("SELECT * FROM recent_projects ORDER BY lastOpenedEpochMs DESC")
    fun observeAll(): Flow<List<RecentProjectEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: RecentProjectEntity)

    @Query("DELETE FROM recent_projects WHERE path = :path")
    suspend fun deleteByPath(path: String)
}

@Dao
interface InstalledPackageDao {
    @Query("SELECT * FROM installed_packages ORDER BY id ASC")
    fun observeAll(): Flow<List<InstalledPackageEntity>>

    @Query("SELECT * FROM installed_packages WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): InstalledPackageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pkg: InstalledPackageEntity)

    @Query("DELETE FROM installed_packages WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [RecentProjectEntity::class, InstalledPackageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class RoiCppDatabase : RoomDatabase() {
    abstract fun recentProjectDao(): RecentProjectDao
    abstract fun installedPackageDao(): InstalledPackageDao
}

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): RoiCppDatabase {
        return Room.databaseBuilder(
            context,
            RoiCppDatabase::class.java,
            "roicpp.db"
        ).fallbackToDestructiveMigration().build()
    }

    @Provides
    fun provideRecentProjectDao(db: RoiCppDatabase): RecentProjectDao = db.recentProjectDao()

    @Provides
    fun provideInstalledPackageDao(db: RoiCppDatabase): InstalledPackageDao = db.installedPackageDao()
}
