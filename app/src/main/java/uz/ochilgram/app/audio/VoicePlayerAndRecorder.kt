package uz.ochilgram.app.audio

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

class VoicePlayerAndRecorder(private val context: Context) {
    private var exoPlayer: ExoPlayer? = null
    private var pausedMessageId: Long? = null
    private var pausedPositionMs: Long = 0L
    private var currentCompletionCb: (() -> Unit)? = null
    private var recorder: MediaRecorder? = null
    private var recordFile: File? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val progressRunnable = object : Runnable {
        override fun run() {
            val p = exoPlayer
            if (p != null && _isActivelyPlaying.value) {
                val pos = p.currentPosition.coerceAtLeast(0L)
                val dur = p.duration.takeIf { it > 0L } ?: _durationMs.value
                _currentPositionMs.value = pos
                if (dur > 0L) _durationMs.value = dur
                mainHandler.postDelayed(this, 300L)
            }
        }
    }

    private val _playingMessageId = MutableStateFlow<Long?>(null)
    val playingMessageId: StateFlow<Long?> = _playingMessageId.asStateFlow()

    private val _activeMediaMessageId = MutableStateFlow<Long?>(null)
    val activeMediaMessageId: StateFlow<Long?> = _activeMediaMessageId.asStateFlow()

    private val _playingChatId = MutableStateFlow<Long?>(null)
    val playingChatId: StateFlow<Long?> = _playingChatId.asStateFlow()

    private val _playingTitle = MutableStateFlow<String?>(null)
    val playingTitle: StateFlow<String?> = _playingTitle.asStateFlow()

    private val _isActivelyPlaying = MutableStateFlow(false)
    val isActivelyPlaying: StateFlow<Boolean> = _isActivelyPlaying.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    fun playStreamUrl(
        messageId: Long,
        url: String,
        chatId: Long = 0L,
        title: String = "Musiqa ijro qilinmoqda",
        onCompleted: () -> Unit = {}
    ) {
        toggleOrStartExo(messageId, Uri.parse(url), chatId, title, onCompleted)
    }

    fun togglePlay(
        messageId: Long,
        filePath: String,
        chatId: Long = 0L,
        title: String = "Ovozli xabar ijro qilinmoqda",
        onCompleted: () -> Unit = {}
    ) {
        val uri = if (filePath.startsWith("http://") || filePath.startsWith("https://")) {
            Uri.parse(filePath)
        } else {
            Uri.fromFile(File(filePath))
        }
        toggleOrStartExo(messageId, uri, chatId, title, onCompleted)
    }

    private fun toggleOrStartExo(
        messageId: Long,
        uri: Uri,
        chatId: Long,
        title: String,
        onCompleted: () -> Unit
    ) {
        val current = exoPlayer
        if (_playingMessageId.value == messageId && current != null && _isActivelyPlaying.value) {
            pausePlaying()
            return
        }
        if (pausedMessageId == messageId && current != null) {
            runCatching {
                current.playbackParameters = PlaybackParameters(_playbackSpeed.value)
                current.play()
                _playingMessageId.value = messageId
                _activeMediaMessageId.value = messageId
                _isActivelyPlaying.value = true
                pausedMessageId = null
                mainHandler.removeCallbacks(progressRunnable)
                mainHandler.post(progressRunnable)
                return
            }
        }
        stopPlaying()
        currentCompletionCb = onCompleted
        val audioAttrs = Media3AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        val mediaSourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(TdlibDataSourceFactory(context))
        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttrs, true)
            .build()
        exoPlayer = player
        _playingMessageId.value = messageId
        _activeMediaMessageId.value = messageId
        _playingChatId.value = chatId
        _playingTitle.value = title
        _isActivelyPlaying.value = true
        _currentPositionMs.value = 0L
        _durationMs.value = 0L

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val dur = player.duration
                    if (dur > 0L) _durationMs.value = dur
                } else if (playbackState == Player.STATE_ENDED) {
                    val cb = currentCompletionCb
                    stopPlaying()
                    cb?.invoke()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (exoPlayer === player && isPlaying) {
                    mainHandler.removeCallbacks(progressRunnable)
                    mainHandler.post(progressRunnable)
                }
            }
        })

        player.playbackParameters = PlaybackParameters(_playbackSpeed.value)
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.playWhenReady = true
        mainHandler.removeCallbacks(progressRunnable)
        mainHandler.post(progressRunnable)
    }

    fun pausePlaying() {
        val current = exoPlayer ?: return
        val msgId = _playingMessageId.value ?: _activeMediaMessageId.value
        runCatching {
            pausedPositionMs = current.currentPosition.coerceAtLeast(0L)
            pausedMessageId = msgId
            current.pause()
        }
        _playingMessageId.value = null
        _isActivelyPlaying.value = false
        mainHandler.removeCallbacks(progressRunnable)
    }

    fun cycleSpeed(): Float {
        val next = when (_playbackSpeed.value) {
            1.0f -> 1.5f
            1.5f -> 2.0f
            2.0f -> 0.5f
            else -> 1.0f
        }
        _playbackSpeed.value = next
        runCatching {
            exoPlayer?.playbackParameters = PlaybackParameters(next)
        }
        return next
    }

    fun seekToMs(targetMs: Long) {
        val p = exoPlayer ?: return
        runCatching {
            val dur = p.duration.takeIf { it > 0L } ?: _durationMs.value.takeIf { it > 0L } ?: Long.MAX_VALUE
            val clamped = targetMs.coerceIn(0L, dur)
            p.seekTo(clamped)
            _currentPositionMs.value = clamped
        }
    }

    fun seekRelative(deltaMs: Int) {
        val p = exoPlayer ?: return
        seekToMs(p.currentPosition + deltaMs.toLong())
    }

    fun stopPlaying() {
        mainHandler.removeCallbacks(progressRunnable)
        runCatching {
            exoPlayer?.stop()
            exoPlayer?.release()
        }
        exoPlayer = null
        currentCompletionCb = null
        pausedMessageId = null
        pausedPositionMs = 0L
        _playingMessageId.value = null
        _activeMediaMessageId.value = null
        _playingChatId.value = null
        _playingTitle.value = null
        _isActivelyPlaying.value = false
        _currentPositionMs.value = 0L
        _durationMs.value = 0L
    }

    fun startRecording(): Boolean {
        if (_isRecording.value) return false
        return runCatching {
            val outFile = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
            recordFile = outFile
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(96000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            recorder = rec
            _isRecording.value = true
            true
        }.getOrDefault(false)
    }

    fun stopRecording(): File? {
        if (!_isRecording.value) return null
        return runCatching {
            recorder?.stop()
            recorder?.release()
            recorder = null
            _isRecording.value = false
            recordFile
        }.getOrElse {
            recorder = null
            _isRecording.value = false
            null
        }
    }

    fun cancelRecording() {
        if (!_isRecording.value) return
        runCatching {
            recorder?.stop()
            recorder?.release()
        }
        recorder = null
        _isRecording.value = false
        runCatching { recordFile?.delete() }
        recordFile = null
    }

    fun startVideoRecording(): Boolean {
        if (_isRecording.value) return false
        return runCatching {
            val outFile = File(context.cacheDir, "videonote_${System.currentTimeMillis()}.mp4")
            recordFile = outFile
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(96000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            recorder = rec
            _isRecording.value = true
            true
        }.getOrDefault(false)
    }
}

data class StreamMeta(
    val fileId: Int,
    val totalSize: Long,
    val mimeType: String,
    val pathProvider: (Int) -> String?,
    val downloadedBytesProvider: (Int) -> Long,
    val downloadedPrefixProvider: (Int, Long) -> Long,
    val isCompletedProvider: (Int) -> Boolean,
    val requestDownloadAt: (Int, Long, Long) -> Unit
)

object LocalStreamProxy {
    private val streams = ConcurrentHashMap<Int, StreamMeta>()

    fun registerStream(meta: StreamMeta): String {
        streams[meta.fileId] = meta
        return "tdlib://stream/${meta.fileId}"
    }

    fun getMeta(fileId: Int): StreamMeta? = streams[fileId]
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TdlibDataSource : androidx.media3.datasource.BaseDataSource(true) {
    private var uri: Uri? = null
    private var meta: StreamMeta? = null
    private var fileId: Int = 0
    private var raf: RandomAccessFile? = null
    private var fileObj: File? = null
    private var currentPos: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false
    @Volatile
    private var closed: Boolean = false

    override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
        uri = dataSpec.uri
        closed = false
        transferInitializing(dataSpec)
        val fid = dataSpec.uri.lastPathSegment?.toIntOrNull()
            ?: throw java.io.IOException("Invalid tdlib stream URI: ${dataSpec.uri}")
        val m = LocalStreamProxy.getMeta(fid)
            ?: throw java.io.IOException("Missing stream metadata for fileId=$fid")
        fileId = fid
        meta = m
        currentPos = dataSpec.position

        val reqLimit = if (dataSpec.length != androidx.media3.common.C.LENGTH_UNSET.toLong() && dataSpec.length in 1L..(1024L * 1024L)) {
            dataSpec.length
        } else {
            0L
        }
        m.requestDownloadAt(fid, currentPos, reqLimit)

        var localPath: String? = null
        var waited = 0
        while (!closed && waited < 20000) {
            localPath = m.pathProvider(fid)
            if (!localPath.isNullOrBlank() && File(localPath).exists()) break
            Thread.sleep(40)
            waited += 40
        }
        val f = localPath?.let { File(it) }
        if (f == null || !f.exists()) {
            throw java.io.IOException("Stream file did not appear for fileId=$fid")
        }
        fileObj = f
        raf = RandomAccessFile(f, "r")

        val total = m.totalSize.takeIf { it > 0L } ?: f.length().coerceAtLeast(1L)
        bytesRemaining = if (dataSpec.length != androidx.media3.common.C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else {
            (total - currentPos).coerceAtLeast(0L)
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return androidx.media3.common.C.RESULT_END_OF_INPUT
        val m = meta ?: return androidx.media3.common.C.RESULT_END_OF_INPUT
        val r = raf ?: return androidx.media3.common.C.RESULT_END_OF_INPUT
        val f = fileObj ?: return androidx.media3.common.C.RESULT_END_OF_INPUT

        var stallMs = 0
        while (!closed) {
            val isCompleted = m.isCompletedProvider(fileId)
            val prefix = if (isCompleted) {
                (f.length() - currentPos).coerceAtLeast(0L)
            } else {
                m.downloadedPrefixProvider(fileId, currentPos)
            }
            if (prefix > 0L) {
                r.seek(currentPos)
                val toRead = minOf(length.toLong(), bytesRemaining, prefix).toInt()
                val n = r.read(buffer, offset, toRead)
                if (n > 0) {
                    currentPos += n
                    bytesRemaining -= n
                    bytesTransferred(n)
                    return n
                }
            }
            if (isCompleted && currentPos >= f.length()) {
                return androidx.media3.common.C.RESULT_END_OF_INPUT
            }
            if (stallMs == 0 || stallMs % 1500 == 0) {
                m.requestDownloadAt(fileId, currentPos, 0L)
            }
            Thread.sleep(40)
            stallMs += 40
            if (stallMs > 45000) {
                throw java.io.IOException("Stream read timed out at pos=$currentPos for fileId=$fileId")
            }
        }
        return androidx.media3.common.C.RESULT_END_OF_INPUT
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        closed = true
        uri = null
        runCatching { raf?.close() }
        raf = null
        fileObj = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TdlibDataSourceFactory(private val context: Context) : androidx.media3.datasource.DataSource.Factory {
    private val defaultFactory = androidx.media3.datasource.DefaultDataSource.Factory(context)
    override fun createDataSource(): androidx.media3.datasource.DataSource {
        val tdSource = TdlibDataSource()
        val fallback = defaultFactory.createDataSource()
        return object : androidx.media3.datasource.DataSource {
            private var active: androidx.media3.datasource.DataSource? = null
            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
                tdSource.addTransferListener(transferListener)
                fallback.addTransferListener(transferListener)
            }
            override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
                val chosen = if (dataSpec.uri.scheme == "tdlib") tdSource else fallback
                active = chosen
                return chosen.open(dataSpec)
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                return active?.read(buffer, offset, length) ?: androidx.media3.common.C.RESULT_END_OF_INPUT
            }
            override fun getUri(): Uri? = active?.uri
            override fun close() {
                active?.close()
                active = null
            }
        }
    }
}
