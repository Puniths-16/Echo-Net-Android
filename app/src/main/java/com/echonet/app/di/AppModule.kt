package com.echonet.app.di

import android.content.Context
import androidx.room.Room
import com.echonet.app.data.local.datastore.PreferencesManager
import com.echonet.app.data.local.db.AppDatabase
import com.echonet.app.data.local.db.dao.*
import com.echonet.app.data.local.identity.IdentityManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun providePreferencesManager(
        @ApplicationContext context: Context
    ): PreferencesManager = PreferencesManager(context)

    @Provides
    @Singleton
    fun provideIdentityManager(
        @ApplicationContext context: Context
    ): IdentityManager = IdentityManager(context)

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context
    ): AppDatabase = Room.databaseBuilder(
        context,
        AppDatabase::class.java,
        AppDatabase.DATABASE_NAME
    )
        .addMigrations(AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4)
        .fallbackToDestructiveMigrationFrom(1)
        .build()

    @Provides
    fun provideMessageDao(db: AppDatabase): MessageDao = db.messageDao()

    @Provides
    fun provideThreadDao(db: AppDatabase): ThreadDao = db.threadDao()

    @Provides
    fun provideDTNPacketDao(db: AppDatabase): DTNPacketDao = db.dtnPacketDao()

    @Provides
    fun provideMeshNodeDao(db: AppDatabase): MeshNodeDao = db.meshNodeDao()

    @Provides
    @Singleton
    fun providePeerIdentityDao(appDatabase: AppDatabase): PeerIdentityDao = appDatabase.peerIdentityDao()

    @Provides
    @Singleton
    fun provideAiMessageDao(appDatabase: AppDatabase): AiMessageDao = appDatabase.aiMessageDao()

    @Provides
    @Singleton
    fun provideForwardingEventDao(appDatabase: AppDatabase): ForwardingEventDao = appDatabase.forwardingEventDao()

    @Provides
    @Singleton
    fun provideResearchLogDao(appDatabase: AppDatabase): ResearchLogDao = appDatabase.researchLogDao()
}
