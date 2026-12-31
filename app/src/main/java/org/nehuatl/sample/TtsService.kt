package org.nehuatl.sample

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream

class TtsService : Service() {
    companion object {
        private const val TAG = "TtsService"
        private const val CHANNEL_ID = "tts_channel"
        private const val NOTIFICATION_ID = 1
        const val ACTION_SPEAK = "org.nehuatl.sample.action.SPEAK"
        const val ACTION_STOP = "org.nehuatl.sample.action.STOP"
        const val ACTION_TTS_READY = "org.nehuatl.sample.action.TTS_READY"
        const val ACTION_TTS_ERROR = "org.nehuatl.sample.action.TTS_ERROR"
        const val ACTION_SPEAK_START = "org.nehuatl.sample.action.SPEAK_START"
        const val ACTION_SYNTHESIZE_START = "org.nehuatl.sample.action.SYNTHESIZE_START"
        const val ACTION_SPEAK_END = "org.nehuatl.sample.action.SPEAK_END"
        const val ACTION_SYNTHESIZE_TO_FILE = "org.nehuatl.sample.action.SYNTHESIZE_TO_FILE"
        const val ACTION_SYNTHESIZE_DONE = "org.nehuatl.sample.action.SYNTHESIZE_DONE"
        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_MESSAGE = "extra_message"
        const val EXTRA_FILE_PATH = "extra_file_path"
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val ttsMutex = Mutex()
    private var offlineTts: OfflineTts? = null
    private var audioTrack: AudioTrack? = null
    private var isTtsInitialized = false

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, createNotification())
        initTts()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SPEAK -> {
                val text = intent.getStringExtra(EXTRA_TEXT) ?: ""
                if (text.isNotBlank()) {
                    serviceScope.launch {
                        waitForTts()
                        speakText(text)
                    }
                }
            }
            ACTION_SYNTHESIZE_TO_FILE -> {
                val text = intent.getStringExtra(EXTRA_TEXT) ?: ""
                val filePath = intent.getStringExtra(EXTRA_FILE_PATH) ?: ""
                if (text.isNotBlank() && filePath.isNotBlank()) {
                    serviceScope.launch {
                        waitForTts()
                        synthesizeToFile(text, filePath)
                    }
                }
            }
                       ACTION_STOP -> {
                stopSpeaking()
                // Снимаем foreground и полностью останавливаем сервис,
                // чтобы уведомление «Озвучка активна» исчезло.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

        override fun onDestroy() {
        stopSpeaking()
        offlineTts?.release()
        offlineTts = null
        serviceScope.cancel()
        // Снимаем foreground, чтобы уведомление точно исчезло
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        super.onDestroy()
    }

    private fun createNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TTS Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ИИ-Друг")
            .setContentText("Озвучка активна")
            .setSmallIcon(R.mipmap.ic_launcher)
            .build()
    }

    private fun initTts() {
        serviceScope.launch {
            ttsMutex.withLock {
                try {
                    val dataDir = copyDataDir("tts-model")

                    val modelConfig = OfflineTtsVitsModelConfig(
                        model = "tts-model/ru_RU-ruslan-medium.onnx",
                        tokens = "tts-model/tokens.txt",
                        dataDir = dataDir,
                        noiseScale = 0.35f,
                        noiseScaleW = 0.667f,
                        lengthScale = 1.0f,
                    )

            val ttsConfig = OfflineTtsConfig(
                        model = OfflineTtsModelConfig(
                            vits = modelConfig,
                numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 8),
                            debug = false,
                        ),
                        ruleFsts = "",
                        maxNumSentences = 1,
                        silenceScale = 0.05f,
                    )

                    offlineTts = OfflineTts(assets, ttsConfig)
                    isTtsInitialized = true
                    Log.d(TAG, "VITS TTS initialized in separate process")

                    val readyIntent = Intent(ACTION_TTS_READY).apply {
                        setPackage(packageName)
                        putExtra(EXTRA_MESSAGE, "✅ Офлайн голосовой движок успешно загружен")
                    }
                    sendBroadcast(readyIntent)
                } catch (e: Exception) {
                    Log.e(TAG, "TTS init error: ${e.message}", e)
                    isTtsInitialized = false

                    val errorIntent = Intent(ACTION_TTS_ERROR).apply {
                        setPackage(packageName)
                        putExtra(EXTRA_MESSAGE, "❌ Ошибка инициализации офлайн TTS: ${e.message}")
                    }
                    sendBroadcast(errorIntent)
                }
            }
        }
    }

    private suspend fun waitForTts() {
        var attempts = 0
        while (!isTtsInitialized && attempts < 100) {
            delay(100)
            attempts++
        }
    }

    private suspend fun synthesizeToFile(text: String, filePath: String) {
        ttsMutex.withLock {
            try {
                val tts = offlineTts ?: return
                val filtered = text.replace(Regex("[^\\p{L}\\p{N}\\s.,!?]"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (filtered.isBlank()) {
                    sendBroadcast(Intent(ACTION_SYNTHESIZE_DONE).apply {
                        setPackage(packageName)
                        putExtra(EXTRA_FILE_PATH, filePath)
                    })
                    return
                }
                val audio = tts.generate(filtered, sid = 0, speed = 0.85f)
                // Гарантируем, что родительская директория существует
                val file = java.io.File(filePath)
                file.parentFile?.mkdirs()
                audio.save(filename = filePath)
                sendBroadcast(Intent(ACTION_SYNTHESIZE_DONE).apply {
                    setPackage(packageName)
                    putExtra(EXTRA_FILE_PATH, filePath)
                })
            } catch (e: Exception) {
                Log.e(TAG, "synthesizeToFile error: ${e.message}", e)
                sendBroadcast(Intent(ACTION_SYNTHESIZE_DONE).apply {
                    setPackage(packageName)
                    putExtra(EXTRA_FILE_PATH, "")
                })
            }
        }
    }

    private suspend fun speakText(text: String) {
        ttsMutex.withLock {
            try {
                val tts = offlineTts ?: return
                val filtered = text.replace(Regex("[^\\p{L}\\p{N}\\s.,!?]"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (filtered.isBlank()) return

                val synthStartIntent = Intent(ACTION_SYNTHESIZE_START).apply {
                    setPackage(packageName)
                }
                sendBroadcast(synthStartIntent)

                val audio = tts.generate(filtered, sid = 0, speed = 0.85f)

                if (audio.samples.isNotEmpty()) {
                    val sampleRate = audio.sampleRate
                    val bufferSize = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_FLOAT
                    )
                    audioTrack = AudioTrack(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                        bufferSize,
                        AudioTrack.MODE_STREAM,
                        0
                    )
                    audioTrack?.play()

                    val startIntent = Intent(ACTION_SPEAK_START).apply {
                        setPackage(packageName)
                    }
                    sendBroadcast(startIntent)
                    Log.d(TAG, "SPEAK_START broadcast sent")

                    val chunkSize = 4096
                    var offset = 0
                    while (offset < audio.samples.size && audioTrack != null) {
                        val count = minOf(chunkSize, audio.samples.size - offset)
                        audioTrack?.write(audio.samples, offset, count, AudioTrack.WRITE_BLOCKING)
                        offset += count
                    }
                    audioTrack?.stop()
                    audioTrack?.release()
                    audioTrack = null
                }

                val endIntent = Intent(ACTION_SPEAK_END).apply {
                    setPackage(packageName)
                }
                sendBroadcast(endIntent)
                Log.d(TAG, "SPEAK_END broadcast sent")
            } catch (e: Exception) {
                Log.e(TAG, "TTS playback error: ${e.message}", e)
                // ГАРАНТИРОВАННО освобождаем ресурсы при ошибке
                audioTrack?.let {
                    try {
                        if (it.playState == AudioTrack.PLAYSTATE_PLAYING) it.stop()
                        it.release()
                    } catch (ex: Exception) {
                        Log.e(TAG, "Error releasing audioTrack: ${ex.message}")
                    }
                }
                audioTrack = null

                val endIntent = Intent(ACTION_SPEAK_END).apply {
                    setPackage(packageName)
                }
                sendBroadcast(endIntent)
            }
        }
    }

        private fun stopSpeaking() {
        try {
            audioTrack?.let { track ->
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING || track.playState == AudioTrack.PLAYSTATE_PAUSED) {
                    track.pause()
                    track.flush()
                }
                track.release()
            }
            audioTrack = null
        } catch (e: Exception) {
            Log.e(TAG, "Stop error: ${e.message}", e)
        }
    }

    private fun copyDataDir(dataDir: String): String {
        Log.i(TAG, "data dir is $dataDir")
        copyAssets(dataDir)

        val newDataDir = getExternalFilesDir(null)!!.absolutePath
        Log.i(TAG, "newDataDir: $newDataDir")
        return "$newDataDir/$dataDir"
    }

    private fun copyAssets(path: String) {
        try {
            val assets = application.assets.list(path)
            if (assets.isNullOrEmpty()) {
                copyFile(path)
            } else {
                val fullPath = "${getExternalFilesDir(null)}/$path"
                val dir = File(fullPath)
                dir.mkdirs()
                for (asset in assets) {
                    val p = if (path.isEmpty()) "" else "$path/"
                    copyAssets("$p$asset")
                }
            }
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to copy $path. $ex")
        }
    }

    private fun copyFile(filename: String) {
        try {
            val istream = application.assets.open(filename)
            val newFilename = "${getExternalFilesDir(null)}/$filename"
            // Гарантируем, что родительская папка существует
            File(newFilename).parentFile?.mkdirs()
            val ostream = FileOutputStream(newFilename)
            val buffer = ByteArray(8192)
            var read: Int
            while (istream.read(buffer).also { read = it } != -1) {
                ostream.write(buffer, 0, read)
            }
            istream.close()
            ostream.flush()
            ostream.close()
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to copy $filename, $ex")
        }
    }
}
