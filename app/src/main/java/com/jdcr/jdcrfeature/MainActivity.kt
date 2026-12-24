package com.jdcr.jdcrfeature

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.jdcr.jdcraudiorecord.PcmSource
import com.jdcr.jdcraudiorecord.config.JdcrPcmFormat
import com.jdcr.jdcraudiorecord.data.JdcrPcmFrame
import com.jdcr.jdcraudiorecord.recordMicrophone
import com.jdcr.jdcraudiorecord.state.JdcrRecordingState
import com.jdcr.jdcrfeature.ui.theme.JdcrFeatureTheme
import com.jdcr.streamchat.StreamChatManager
import com.jdcr.streamchat.StreamChatTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JdcrFeatureTheme {
                Scaffold { padding ->
                    Column(
                        Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text("功能演示", style = MaterialTheme.typography.headlineMedium)
                        Button(
                            onClick = { startActivity(Intent(this@MainActivity, KnDemoActivity::class.java)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("KN 作品调试") }
                        OutlinedButton(
                            onClick = { startActivity(Intent(this@MainActivity, StreamChatDemoActivity::class.java)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("流式会话实验") }
                    }
                }
            }
        }
    }
}

class StreamChatDemoActivity : ComponentActivity() {
    private var session by mutableStateOf<StreamChatManager?>(null)
    private var status by mutableStateOf("等待开始")
    private val counter = LocalCounter()
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status = if (granted) "已授权，点击开始录音" else "未取得麦克风权限，可在系统设置中授权"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JdcrFeatureTheme {
                val packets by counter.packets.collectAsState()
                val texts by counter.texts.collectAsState()
                val active = session
                val state = active?.state?.collectAsState()?.value
                Scaffold { padding ->
                    Column(
                        Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text("流式会话实验", style = MaterialTheme.typography.headlineMedium)
                        Text("仅在本机统计音频包和测试文本数量。离开页面即停止，不保存或上传内容。")
                        Text(
                            when (state) {
                                is JdcrRecordingState.Recording -> "录音中"
                                JdcrRecordingState.Starting -> "正在打开麦克风"
                                JdcrRecordingState.Stopping -> "正在释放资源"
                                else -> status
                            },
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text("音频 $packets 包   ·   文本 $texts 条", style = MaterialTheme.typography.titleLarge)
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = state != JdcrRecordingState.Stopping,
                            onClick = { if (active == null) startSession() else active.stop() }
                        ) { Text(if (active == null) "开始录音" else "停止录音") }
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = state is JdcrRecordingState.Recording,
                            onClick = {
                                lifecycleScope.launch {
                                    try {
                                        active?.sendText("本地测试")
                                    } catch (_: IllegalStateException) {
                                        // 点击排队期间会话可能已停止，旧消息不转入新会话。
                                    }
                                }
                            }
                        ) { Text("发送一条测试文本") }
                    }
                }
            }
        }
    }

    private fun startSession() {
        if (session != null) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val microphone = PcmSource { sink ->
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                throw SecurityException("麦克风授权已撤销")
            }
            recordMicrophone(sink)
        }
        val current = StreamChatManager(microphone, counter)
        session = current
        lifecycleScope.launch {
            try {
                val failure = current.start().exceptionOrNull()
                status = if (failure == null) "已停止" else "会话失败，${failure.javaClass.simpleName}"
            } finally {
                session = null
            }
        }
    }

    override fun onStop() {
        session?.stop()
        super.onStop()
    }
}

private class LocalCounter : StreamChatTransport {
    val packets = MutableStateFlow(0L)
    val texts = MutableStateFlow(0L)

    override suspend fun open(format: JdcrPcmFormat) {
        packets.value = 0
        texts.value = 0
    }

    override suspend fun sendAudio(frame: JdcrPcmFrame) {
        packets.value++
    }

    override suspend fun sendText(text: String) {
        texts.value++
    }

    override suspend fun close(cause: Throwable?) = Unit
}
