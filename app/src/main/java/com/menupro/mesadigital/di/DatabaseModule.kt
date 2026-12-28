package com.menupro.mesadigital.di

import android.content.Context
import androidx.room.Room
import com.menupro.mesadigital.data.local.MesaDigitalDatabase
import com.menupro.mesadigital.data.local.dao.CourierOfflineDao
import com.menupro.mesadigital.data.local.dao.MenuDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context
    ): MesaDigitalDatabase {
        return Room.databaseBuilder(
            context,
            MesaDigitalDatabase::class.java,
            "mesadigital.db"
        )
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideMenuDao(database: MesaDigitalDatabase): MenuDao = database.menuDao()

    @Provides
    fun provideCourierOfflineDao(database: MesaDigitalDatabase): CourierOfflineDao =
        database.courierOfflineDao()
}
