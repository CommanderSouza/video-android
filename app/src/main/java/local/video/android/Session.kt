package local.video.android

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import local.video.core.Video

/** Tells Android what plays: headset buttons, the lock screen and the launcher's music widget work through it. */
@SuppressLint("StaticFieldLeak") // the application's own context
internal object Session {
    private var session: MediaSession? = null
    private lateinit var context: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var shown: Video? = null
    private var art: Bitmap? = null
    private var loading: Job? = null

    val token: MediaSession.Token? get() = session?.sessionToken
    val picture: Bitmap? get() = art

    fun start(context: Context) {
        this.context = context
        session = MediaSession(context, "Video").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = Player.play()
                override fun onPause() = Player.pause()
                override fun onStop() = Player.pause()
                override fun onSeekTo(position: Long) = Player.seek(position, exact = true)
                override fun onSkipToNext() = Player.next()
                override fun onSkipToPrevious() = Player.previous()
                override fun onFastForward() = Player.jump(jump())
                override fun onRewind() = Player.jump(-jump())
                override fun onSetPlaybackSpeed(speed: Float) = Player.speed(speed.toDouble())
                override fun onCustomAction(action: String, extras: Bundle?) {
                    if (action == CLOSE) PlaybackService.close()
                }
            })
            setSessionActivity(screen(context))
            isActive = true
        }
        update()
    }

    private fun jump() = Store.state.value.settings.jump * 1000L

    fun screen(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, PlayerActivity::class.java).setAction(PlayerActivity.BACK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun update() {
        val session = session ?: return
        val state = Player.state.value
        val video = state.video
        if (video != shown) {
            shown = video
            art = null
            loading?.cancel()
            if (video != null) loading = scope.launch {
                art = Thumbs.load(context, video)
                describe()
                PlaybackService.refresh()
            }
        }
        describe()
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SET_PLAYBACK_SPEED
        if (state.canSeek) actions = actions or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
        if (state.queue.next() != null) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        val now = when {
            state.failure != null -> PlaybackState.STATE_ERROR
            state.waiting -> PlaybackState.STATE_BUFFERING
            state.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setPlaybackState(
            PlaybackState.Builder().setActions(actions).setState(now, Player.position.value, if (state.playing) state.speed.toFloat() else 0f)
                .addCustomAction(PlaybackState.CustomAction.Builder(CLOSE, context.getString(R.string.close), R.drawable.sym_close).build()).build()
        )
        PlaybackService.refresh()
    }

    private fun describe() {
        val state = Player.state.value
        session?.setMetadata(
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, state.title).putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, state.title)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (state.duration > 0) state.duration else -1).apply { art?.let { putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }.build()
        )
    }

    fun stop() {
        loading?.cancel()
        shown = null
        art = null
        session?.isActive = false
        session?.release()
        session = null
        PlaybackService.stop()
    }

    const val CLOSE = "local.video.CLOSE"
}

/** Keeps the app alive while the sound goes on without the player's screen. */
class PlaybackService : Service() {
    // A stream that has to fill up again makes no sound, which is all that would keep a dark phone awake
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "video:sound").apply { setReferenceCounted(false) } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CLOSE -> {
                // Also when nothing runs any more, as after Android has stopped the app
                Player.close()
                stopSelf()
                return START_NOT_STICKY
            }
            TOGGLE -> Player.toggle()
            NEXT -> Player.next()
            PREVIOUS -> Player.previous()
        }
        running = this
        // Android insists on a notification for whatever [start] has started, even when it is over already
        if (Player.isOpen || intent?.action == null) show()
        if (!Player.isOpen || intent?.action == null && !wanted) stop()
        return START_NOT_STICKY
    }

    @SuppressLint("WakelockTimeout") // as long as a film may be; it ends with the sound
    private fun show() {
        if (Player.state.value.playing || Player.state.value.waiting) awake.acquire() else awake.release()
        val notification = notification()
        try {
            startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            // Paused, it may be swiped away, which closes it
            if (!Player.state.value.playing && !Player.state.value.waiting) stopForeground(STOP_FOREGROUND_DETACH)
        } catch (e: IllegalStateException) { // Android does not let an app start this from the background
            Log.w("Video", "No service", e)
            getSystemService(NotificationManager::class.java).notify(ID, notification)
        }
    }

    private fun notification(): Notification {
        val state = Player.state.value
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.playing), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
        )
        fun action(icon: Int, text: Int, action: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), getString(text), intent(action)).build()
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.sym_movie).setContentTitle(state.title).setLargeIcon(Session.picture)
            .setContentIntent(Session.screen(this)).setDeleteIntent(intent(CLOSE)).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(state.playing)
            .addAction(action(R.drawable.sym_skip_previous_fill1, R.string.previous, PREVIOUS))
            .addAction(if (state.playing) action(R.drawable.sym_pause_fill1, R.string.pause, TOGGLE) else action(R.drawable.sym_play_arrow_fill1, R.string.play, TOGGLE))
            .addAction(action(R.drawable.sym_skip_next_fill1, R.string.next, NEXT)).addAction(action(R.drawable.sym_close, R.string.close, CLOSE))
            .setStyle(Notification.MediaStyle().setMediaSession(Session.token).setShowActionsInCompactView(0, 1, 2)).build()
    }

    private fun intent(action: String) =
        PendingIntent.getService(this, 0, Intent(this, PlaybackService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!Player.state.value.playing) Player.close()
    }

    override fun onDestroy() {
        if (running == this) running = null
        awake.release()
        super.onDestroy()
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "playing"
        private const val CLOSE = "close"
        private const val TOGGLE = "toggle"
        private const val NEXT = "next"
        private const val PREVIOUS = "previous"

        @SuppressLint("StaticFieldLeak") // only while it runs
        private var running: PlaybackService? = null

        /** False once the screen is back, which can be sooner than Android has started the service. */
        private var wanted = false

        /** Starts it from the player's screen. False when Android does not allow that. */
        fun start(context: Context): Boolean = if (!Player.isOpen) false else try {
            wanted = true
            context.startForegroundService(Intent(context, PlaybackService::class.java))
            true
        } catch (e: IllegalStateException) {
            Log.w("Video", "No service", e)
            false
        }

        fun refresh() {
            running?.show()
        }

        fun stop() {
            wanted = false
            val service = running ?: return
            running = null
            service.stopForeground(STOP_FOREGROUND_REMOVE)
            service.getSystemService(NotificationManager::class.java).cancel(ID)
            service.stopSelf()
        }

        fun close() {
            Player.close()
            stop()
        }
    }
}
