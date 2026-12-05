package io.github.mrjohn6774.ezsync.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [CardProfile::class, RemoteFile::class, ImportedFile::class, DownloadTask::class, SyncSession::class, BaselineEntry::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profiles(): CardProfileDao
    abstract fun remoteFiles(): RemoteFileDao
    abstract fun importedFiles(): ImportedFileDao
    abstract fun tasks(): DownloadTaskDao
    abstract fun sessions(): SyncSessionDao
    abstract fun baseline(): BaselineDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "ezsync.db")
                // WAL keeps the DB consistent if the process is killed mid-transfer.
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
