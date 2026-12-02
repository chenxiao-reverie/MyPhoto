package com.chenxiao.myphoto.data.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import com.chenxiao.myphoto.data.db.CompressTemplateDao
import com.chenxiao.myphoto.data.db.MediaDao
import com.chenxiao.myphoto.data.db.SizeTemplateDao
import com.chenxiao.myphoto.data.db.StatsDao
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.SharedPrefsAppSettings
import com.chenxiao.myphoto.data.trash.SystemTrashNotifier
import com.chenxiao.myphoto.data.trash.TrashNotifier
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
    fun provideStatsDao(db: MyPhotoDatabase): StatsDao = db.statsDao()

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager =
        WorkManager.getInstance(context)

    // ---- 设置 / 回收站保留期（M4-T2）----
    @Provides
    @Singleton
    fun provideAppSettings(impl: SharedPrefsAppSettings): AppSettings = impl

    @Provides
    @Singleton
    fun provideTrashNotifier(impl: SystemTrashNotifier): TrashNotifier = impl
}
