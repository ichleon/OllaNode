package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LocalModelEntity::class,
        TerminalEntryEntity::class,
        PromptSnippetEntity::class,
        RequestLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class OllaNodeDatabase : RoomDatabase() {
    abstract fun localModelDao(): LocalModelDao
    abstract fun terminalDao(): TerminalDao
    abstract fun promptSnippetDao(): PromptSnippetDao
    abstract fun requestLogDao(): RequestLogDao

    companion object {
        @Volatile
        private var INSTANCE: OllaNodeDatabase? = null

        fun getInstance(context: Context): OllaNodeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OllaNodeDatabase::class.java,
                    "ollanode_local.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
