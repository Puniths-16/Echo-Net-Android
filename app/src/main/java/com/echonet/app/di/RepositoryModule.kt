package com.echonet.app.di

import com.echonet.app.data.local.datastore.PreferencesManager
import com.echonet.app.data.local.db.dao.*
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.PeerPairingStore
import com.echonet.app.data.local.identity.ResponderAuthManager
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.ble.BleAdvertiserManager
import com.echonet.app.data.local.mesh.ble.BleDiscoveryManager
import com.echonet.app.data.local.mesh.ble.BlePeerAgingEngine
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
        identityManager: IdentityManager,
        packetForwardingEngine: PacketForwardingEngine,
        researchLogDao: ResearchLogDao,
        bleDiscoveryManager: BleDiscoveryManager,
        bleAdvertiserManager: BleAdvertiserManager,
        blePeerAgingEngine: BlePeerAgingEngine,
        responderAuthManager: ResponderAuthManager,
        peerPairingStore: PeerPairingStore
    ): NetworkRepository = NetworkRepository(
        preferencesManager = preferencesManager,
        meshNodeDao = meshNodeDao,
        dtnPacketDao = dtnPacketDao,
        batteryMonitor = batteryMonitor,
        connectivityMonitor = connectivityMonitor,
        wifiDirectDiscoveryManager = wifiDirectDiscoveryManager,
        wifiDirectTransportManager = wifiDirectTransportManager,
        identityManager = identityManager,
        packetForwardingEngine = packetForwardingEngine,
        researchLogDao = researchLogDao,
        bleDiscoveryManager = bleDiscoveryManager,
        bleAdvertiserManager = bleAdvertiserManager,
        blePeerAgingEngine = blePeerAgingEngine,
        responderAuthManager = responderAuthManager,
        peerPairingStore = peerPairingStore
    )

    @Provides
    @Singleton
    fun provideMessagesRepository(
        messageDao: MessageDao,
        threadDao: ThreadDao,
        identityManager: IdentityManager,
        dtnPacketDao: DTNPacketDao,
        packetForwardingEngine: PacketForwardingEngine,
        responderAuthManager: ResponderAuthManager
    ): MessagesRepository = MessagesRepository(
        messageDao = messageDao,
        threadDao = threadDao,
        identityManager = identityManager,
        dtnPacketDao = dtnPacketDao,
        packetForwardingEngine = packetForwardingEngine,
        responderAuthManager = responderAuthManager
    )
}
