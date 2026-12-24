@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jdcr.toolbridge.device.audio

import com.jdcr.jdcraudiorecord.PcmSource
import com.jdcr.jdcraudiorecord.recordMicrophone
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer
import com.jdcr.jdcrpermission.Permission
import com.jdcr.jdcrpermission.PermissionClient
import com.jdcr.toolbridge.device.EditorDeviceFeature
import com.jdcr.toolbridge.logging.defaultToolBridgeLogger
import com.jdcr.toolbridge.logging.warn
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive

internal fun createEditorAudioFeature(permissions: PermissionClient): EditorDeviceFeature =
    EditorAudioFeature(
        requestMicrophone = { permissions.request(Permission.MICROPHONE).granted },
        source = PcmSource { sink ->
            withAudioSession(AVAudioSessionCategoryRecord) { recordMicrophone(sink) }
        },
        playClip = { clip, onPlaying ->
            withAudioSession(AVAudioSessionCategoryPlayback) {
                clip.play(onPlaying) { spec -> JdcrAudioStreamPlayer(spec) }
            }
        },
    )

/** 宿主已有录放会话时沿用。临时接管时只还原本次改动，避免覆盖后续的其他音频业务。 */
private suspend fun <T> withAudioSession(category: String?, block: suspend () -> T): T {
    val session = AVAudioSession.sharedInstance()
    val previous = session.category
    if (previous == category || previous == AVAudioSessionCategoryPlayAndRecord) return block()

    val mode = session.mode
    val options = session.categoryOptions
    val policy = session.routeSharingPolicy
    check(session.setCategory(category, AVAudioSessionModeDefault, 0uL, null))
    try {
        check(session.setActive(true, null))
        return block()
    } finally {
        if (session.category == category && session.mode == AVAudioSessionModeDefault) {
            val deactivated = session.setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
            val restored = session.setCategory(previous, mode, policy, options, null)
            if (!deactivated || !restored) defaultToolBridgeLogger.warn("editor_audio_session_restore_failed")
        }
    }
}
