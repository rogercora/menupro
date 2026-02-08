package com.menupro.mesadigital.di

import android.content.Context
import androidx.room.Room
import com.menupro.mesadigital.data.local.MesaDigitalDatabase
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

    // DAOs will be provided here as they are created
    // @Provides
    // fun provideProdutoDao(database: MesaDigitalDatabase) = database.produtoDao()
}
