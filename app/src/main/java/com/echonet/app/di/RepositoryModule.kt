package com.echonet.app.di

import com.echonet.app.data.local.datastore.PreferencesManager
import com.echonet.app.data.local.db.dao.*
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.repository.MessagesRepository
import com.echonet.app.data.repository.NetworkRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object RepositoryModule {

    @Provides
    @Singleton
    fun provideNetworkRepository(
        preferencesManager: PreferencesManager,
        meshNodeDao: MeshNodeDao,
        dtnPacketDao: DTNPacketDao,
        batteryMonitor: com.echonet.app.data.local.sensors.BatteryMonitor,
        connectivityMonitor: com.echonet.app.data.local.sensors.ConnectivityMonitor,
        wifiDirectDiscoveryManager: com.echonet.app.data.local.mesh.WifiDirectDiscoveryManager,
        wifiDirectTransportManager: com.echonet.app.data.local.mesh.WifiDirectTransportManager,
        identityManager: com.echonet.app.data.local.identity.IdentityManager,
        packetForwardingEngine: com.echonet.app.data.local.mesh.PacketForwardingEngine,
        researchLogDao: com.echonet.app.data.local.db.dao.ResearchLogDao
    ): NetworkRepository = NetworkRepository(
        preferencesManager, 
        meshNodeDao, 
        dtnPacketDao,
        batteryMonitor,
        connectivityMonitor,
        wifiDirectDiscoveryManager,
        wifiDirectTransportManager,
        identityManager,
        packetForwardingEngine,
        researchLogDao
    )

    @Provides
    @Singleton
    fun provideMessagesRepository(
        messageDao: MessageDao,
        threadDao: ThreadDao,
        identityManager: IdentityManager
    ): MessagesRepository = MessagesRepository(messageDao, threadDao, identityManager)
}
