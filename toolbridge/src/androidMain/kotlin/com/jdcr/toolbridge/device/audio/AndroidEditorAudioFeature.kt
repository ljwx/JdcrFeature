package com.jdcr.toolbridge.device.audio

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import com.jdcr.jdcraudiorecord.PcmSource
import com.jdcr.jdcraudiorecord.recordMicrophone
import com.jdcr.jdcrmediaplayer.stream.JdcrAudioStreamPlayer
import com.jdcr.jdcrpermission.Permission
import com.jdcr.jdcrpermission.PermissionClient
import com.jdcr.toolbridge.device.EditorDeviceFeature

internal fun createEditorAudioFeature(
    activity: ComponentActivity,
    permissions: PermissionClient,
): EditorDeviceFeature {
    val context = activity.applicationContext
    return EditorAudioFeature(
        requestMicrophone = { permissions.request(Permission.MICROPHONE).granted },
        source = PcmSource { sink ->
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                throw SecurityException("录音权限已撤销")
            }
            recordMicrophone(sink)
        },
        playClip = { clip, onPlaying -> clip.play(onPlaying) { spec -> JdcrAudioStreamPlayer(context, spec) } },
    )
}
