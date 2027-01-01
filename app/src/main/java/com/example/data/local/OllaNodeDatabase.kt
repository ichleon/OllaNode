package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LocalModelEntity::class,
        TerminalEntryEntity::class,
        PromptSnippetEntity::class,
        RequestLogEntity::class,
        ArtifactEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class OllaNodeDatabase : RoomDatabase() {
    abstract fun localModelDao(): LocalModelDao
    abstract fun terminalDao(): TerminalDao
    abstract fun promptSnippetDao(): PromptSnippetDao
    abstract fun requestLogDao(): RequestLogDao
    abstract fun artifactDao(): ArtifactDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `artifacts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `extension` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `sourceTool` TEXT NOT NULL,
                        `storagePath` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_artifacts_fileName` ON `artifacts` (`fileName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_artifacts_updatedAt` ON `artifacts` (`updatedAt`)")
            }
        }

        @Volatile
        private var INSTANCE: OllaNodeDatabase? = null

        fun getInstance(context: Context): OllaNodeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OllaNodeDatabase::class.java,
                    "ollanode_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

