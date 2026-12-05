package com.noxideus.visionclaude.media.audio.di

import com.noxideus.visionclaude.core.model.AudioRouter
import com.noxideus.visionclaude.core.model.SpeechOutput
import com.noxideus.visionclaude.core.model.SpeechToText
import com.noxideus.visionclaude.core.model.WakeTone
import com.noxideus.visionclaude.core.model.WakeWordListener
import com.noxideus.visionclaude.core.network.ElevenLabsClient
import com.noxideus.visionclaude.media.audio.AndroidAudioRouter
import com.noxideus.visionclaude.media.audio.AndroidSpeechOutput
import com.noxideus.visionclaude.media.audio.AndroidSpeechToText
import com.noxideus.visionclaude.media.audio.SherpaWakeWordListener
import com.noxideus.visionclaude.media.audio.ToneWakeTone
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
    abstract fun wakeTone(impl: ToneWakeTone): WakeTone

    companion object {
        @Provides
        @Singleton
        fun elevenLabsClient(client: OkHttpClient): ElevenLabsClient = ElevenLabsClient(client)
    }
}
