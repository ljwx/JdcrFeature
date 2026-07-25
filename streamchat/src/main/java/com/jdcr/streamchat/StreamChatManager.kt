package com.jdcr.streamchat

import android.annotation.SuppressLint
import com.jdcr.jdcraudiorecord.JdcrAudioRecorder

class StreamChatManager {

    private val recorder by lazy { JdcrAudioRecorder() }

    @SuppressLint("MissingPermission")
    fun start() {
        recorder.start()
    }

    private fun sendAudioData() {

    }

    private fun sendTextData() {

    }

}