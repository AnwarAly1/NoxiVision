package com.noxideus.noxivision.media.audio.di

import com.noxideus.noxivision.core.model.AudioRouter
import com.noxideus.noxivision.core.model.Earcons
import com.noxideus.noxivision.core.model.SpeechOutput
import com.noxideus.noxivision.core.model.SpeechToText
import com.noxideus.noxivision.core.model.WakeWordListener
import com.noxideus.noxivision.core.network.ElevenLabsClient
import com.noxideus.noxivision.media.audio.AndroidAudioRouter
import com.noxideus.noxivision.media.audio.AndroidSpeechOutput
import com.noxideus.noxivision.media.audio.AndroidSpeechToText
import com.noxideus.noxivision.media.audio.ChimeEarcons
import com.noxideus.noxivision.media.audio.SherpaWakeWordListener
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AudioModule {
    @Binds
    abstract fun speechToText(impl: AndroidSpeechToText): SpeechToText

    @Binds
    abstract fun speechOutput(impl: AndroidSpeechOutput): SpeechOutput

    @Binds
    abstract fun audioRouter(impl: AndroidAudioRouter): AudioRouter

    @Binds
    abstract fun wakeWordListener(impl: SherpaWakeWordListener): WakeWordListener

    @Binds
    abstract fun earcons(impl: ChimeEarcons): Earcons

    companion object {
        @Provides
        @Singleton
        fun elevenLabsClient(client: OkHttpClient): ElevenLabsClient = ElevenLabsClient(client)
    }
}
