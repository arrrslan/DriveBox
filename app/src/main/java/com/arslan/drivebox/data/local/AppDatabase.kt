package com.arslan.drivebox.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.arslan.drivebox.domain.model.DownloadStatus
import com.arslan.drivebox.domain.model.MediaType

class DriveBoxConverters {
    @TypeConverter
    fun fromMediaType(value: MediaType): String = value.name

    @TypeConverter
    fun toMediaType(value: String): MediaType = MediaType.valueOf(value)

    @TypeConverter
    fun fromDownloadStatus(value: DownloadStatus): String = value.name

    @TypeConverter
    fun toDownloadStatus(value: String): DownloadStatus = DownloadStatus.valueOf(value)
}

@Database(
    entities = [
        MediaItemEntity::class,
        MediaVersionEntity::class,
        SubtitleFileEntity::class,
        WatchProgressEntity::class,
        DownloadEntity::class,
        DriveFolderEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(DriveBoxConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun mediaDao(): MediaDao
    abstract fun downloadDao(): DownloadDao
    abstract fun driveFolderDao(): DriveFolderDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "drivebox.db"
            ).fallbackToDestructiveMigration().build()
    }
}
