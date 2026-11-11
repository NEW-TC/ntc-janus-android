package org.linhome.utils

import android.app.ActivityManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import org.linhome.LinhomeApplication
import org.linhome.LinhomeApplication.Companion.coreContext

/**
 * Диагностика «микрофон молчит» (тишина в RTP после приёма вызова). Пишет в logcat (тег NtcMic, всегда, без включения
 * журнала отладки): состояние приложения и записывающих клиентов, в том числе isClientSilenced(). Первые 10 секунд
 * каждые 2 с после приёма вызова. Данные только о состоянии, без аудио и без личной информации.
 */
object MicDiagnostics {
    private const val TAG = "NtcMic"
    private val handler = Handler(Looper.getMainLooper())
    private var runningFor: String? = null

    /** Состояние приложения одной строкой. */
    fun appState(context: Context): String {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        val importance = when (info.importance) {
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "FOREGROUND"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "FOREGROUND_SERVICE"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "VISIBLE"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "PERCEPTIBLE"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "SERVICE"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> "CACHED"
            else -> info.importance.toString()
        }
        val lifecycleStarted = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        return "importance=$importance, ui_started=$lifecycleStarted, activity_running=${LinhomeApplication.someActivityRunning}"
    }

    /** Строка о записывающих клиентах: сколько и какие «заглушены» системой. */
    private fun recordingState(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return "n/a"
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val configs = am.activeRecordingConfigurations
        if (configs.isEmpty()) return "записей нет"
        return configs.joinToString("; ") {
            val silenced = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) it.isClientSilenced.toString() else "n/a"
            "source=${it.clientAudioSource},session=${it.clientAudioSessionId},silenced=$silenced"
        }
    }

    /** Лог момента приёма вызова (откуда принят и в каком состоянии приложение). */
    fun logAccept(source: String) {
        android.util.Log.i(TAG, "приём вызова: $source; ${appState(LinhomeApplication.instance)}")
    }

    /** Запустить серию замеров (по одному вызову один раз). */
    fun start(callId: String) {
        if (runningFor == callId) return
        runningFor = callId
        val context = LinhomeApplication.instance.applicationContext
        val started = System.currentTimeMillis()
        val tick = object : Runnable {
            override fun run() {
                val t = (System.currentTimeMillis() - started) / 1000
                val fgService = coreContext.notificationsManager.service != null
                android.util.Log.i(
                    TAG,
                    "t=${t}с ${appState(context)}, foreground_service=$fgService, запись: ${recordingState(context)}"
                )
                if (t < 10 && runningFor == callId) handler.postDelayed(this, 2000)
            }
        }
        handler.post(tick)
    }

    fun stop() {
        runningFor = null
    }
}
