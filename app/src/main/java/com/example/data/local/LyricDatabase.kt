package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [LyricEntity::class], version = 1, exportSchema = false)
abstract class LyricDatabase : RoomDatabase() {
    abstract fun lyricDao(): LyricDao

    companion object {
        @Volatile
        private var INSTANCE: LyricDatabase? = null

        fun getDatabase(context: Context): LyricDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    LyricDatabase::class.java,
                    "lyrics_database"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
