package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [DubbedItemEntity::class], version = 1, exportSchema = false)
abstract class DubifyDatabase : RoomDatabase() {
    abstract fun dubbedItemDao(): DubbedItemDao

    companion object {
        @Volatile
        private var INSTANCE: DubifyDatabase? = null

        fun getInstance(context: Context): DubifyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DubifyDatabase::class.java,
                    "dubify_library.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
