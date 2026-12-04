package com.noxideus.visionclaude.core.data.di

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import com.noxideus.visionclaude.core.data.KeystoreSecretCipher
import com.noxideus.visionclaude.core.data.SecretCipher
import com.noxideus.visionclaude.core.data.modes.DataStoreModesRepository
import com.noxideus.visionclaude.core.data.modes.StoredModes
import com.noxideus.visionclaude.core.data.modes.StoredModesSerializer
import com.noxideus.visionclaude.core.data.settings.DataStoreSettingsRepository
import com.noxideus.visionclaude.core.data.settings.StoredSettings
import com.noxideus.visionclaude.core.data.settings.StoredSettingsSerializer
import com.noxideus.visionclaude.core.model.ModesRepository
import com.noxideus.visionclaude.core.model.SettingsRepository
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
    fun secretCipher(): SecretCipher = KeystoreSecretCipher()

    @Provides
    @Singleton
    fun settingsRepository(
        @ApplicationContext context: Context,
        cipher: SecretCipher,
    ): SettingsRepository = DataStoreSettingsRepository(
        dataStore = DataStoreFactory.create(
            serializer = StoredSettingsSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler { StoredSettings() },
            produceFile = { context.dataStoreFile(SETTINGS_FILE) },
        ),
        cipher = cipher,
    )

    @Provides
    @Singleton
    fun modesRepository(@ApplicationContext context: Context): ModesRepository = DataStoreModesRepository(
        DataStoreFactory.create(
            serializer = StoredModesSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler { StoredModes() },
            produceFile = { context.dataStoreFile(MODES_FILE) },
        ),
    )

    private const val SETTINGS_FILE = "settings.json"
    private const val MODES_FILE = "modes.json"
}
