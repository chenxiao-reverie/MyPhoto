package com.chenxiao.myphoto.data.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import com.chenxiao.myphoto.data.db.CompressTemplateDao
import com.chenxiao.myphoto.data.db.MediaDao
import com.chenxiao.myphoto.data.db.SizeTemplateDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): MyPhotoDatabase =
        Room.databaseBuilder(context, MyPhotoDatabase::class.java, MyPhotoDatabase.NAME)
            .addCallback(SeedCallback)
            .build()

    @Provides
    fun provideMediaDao(db: MyPhotoDatabase): MediaDao = db.mediaDao()

    @Provides
    fun provideSizeTemplateDao(db: MyPhotoDatabase): SizeTemplateDao = db.sizeTemplateDao()

    @Provides
    fun provideCompressTemplateDao(db: MyPhotoDatabase): CompressTemplateDao = db.compressTemplateDao()

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager =
        WorkManager.getInstance(context)
}
