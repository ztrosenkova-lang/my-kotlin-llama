package org.nehuatl.sample

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
class FloatingRobotService : LifecycleService() {

    companion object {
        private const val TAG = "FloatingRobotService"
        private const val CHANNEL_ID = "floating_robot_channel"
        private const val NOTIFICATION_ID = 1001

                const val ACTION_START = "org.nehuatl.sample.START_FLOATING"
        const val ACTION_STOP = "org.nehuatl.sample.STOP_FLOATING"
        const val ACTION_HIDE = "org.nehuatl.sample.HIDE_FLOATING"
        const val ACTION_SHOW = "org.nehuatl.sample.SHOW_FLOATING"

               @Volatile
        var isRunning: Boolean = false
            private set

                       // Амплитуда покачивания окна overlay (bob), в dp.
        private const val BOB_WINDOW_AMPLITUDE_DP = 11
        // Период покачивания окна overlay, в мс.
        private const val BOB_WINDOW_PERIOD_MS = 2400L
        // Амплитуда прыжка окна overlay, в dp.
        private const val JUMP_WINDOW_AMPLITUDE_DP = 80

        // Размеры робота внутри окна при scale = 1.0 (dp).
        // Окно: 340 × 380 dp. Робот: 290 × 0.85 × 290 dp = 246.5 × 290 dp.
        // Поле вокруг робота внутри окна: padX = (340 - 246.5) / 2 = 46.75 dp,
        // padY = (380 - 290) / 2 = 45 dp.
        private const val ROBOT_WIDTH_DP = 246.5f
        private const val ROBOT_HEIGHT_DP = 290f
        private const val WINDOW_WIDTH_DP = 340f
        private const val WINDOW_HEIGHT_DP = 380f
        private const val ROBOT_PAD_X_DP = (WINDOW_WIDTH_DP - ROBOT_WIDTH_DP) / 2f   // 46.75
        private const val ROBOT_PAD_Y_DP = (WINDOW_HEIGHT_DP - ROBOT_HEIGHT_DP) / 2f // 45

        // Насколько робот может уйти за край экрана (доля от размера робота).
        private const val ROBOT_OVERFLOW_X_FRACTION = 0.5f        // половина за левый/правый край
        private const val ROBOT_OVERFLOW_TOP_FRACTION = 0.5f      // половина за верхний край
        private const val ROBOT_OVERFLOW_BOTTOM_FRACTION = 0.75f  // 3/4 за нижний край
    }

    private lateinit var windowManager: WindowManager
    private var robotView: ComposeOverlayView? = null
    private var voiceRecognizer: VoiceRecognizer? = null

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var gravitySensorListener: SensorEventListener? = null
    @Volatile private var smoothedGravityRotation: Float = 0f

        // Флаги для единой анимации окна (bob + jump).
    // Объявлены как поля класса, чтобы обе корутины видели их.
    @Volatile private var jumpActive: Boolean = false
    @Volatile private var jumpElapsedMs: Long = 0L

    // Базовая Y-позиция окна. Обновляется при перетаскивании робота
    // пользователем, чтобы корутина анимации не возвращала окно
    // на старое место.
    @Volatile private var baselineY: Int = -1
    @Volatile private var baselineX: Int = -1

        // Флаг «палец сейчас на роботе». Пока true — корутина анимации
    // пропускает итерации, чтобы не дёргать окно под пальцем.
    @Volatile private var isDragging: Boolean = false

    // Pinch-жест: масштаб робота в overlay.
    // Расстояние между пальцами при ACTION_POINTER_DOWN запоминается как опорное.
    // Текущий масштаб = опорный масштаб * (текущее расстояние / опорное расстояние).
    private var pinchBaseDistance: Float = 0f
    private var pinchBaseScale: Float = 1f
    private var isPinching: Boolean = false

        override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Service created")
        isRunning = true
        MainViewModel.instance?.setFloatingRunning(true)
        // Overlay активен — пользователь онлайн, даже если MainActivity в фоне
        FirebaseChatManager.init()
        FirebaseChatManager.setOnline(true)
    windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

    setupGravitySensor()

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        // Инициализируем распознавание речи
        voiceRecognizer = VoiceRecognizer(
            context = applicationContext,
                                              onResult = { text ->
                Log.d(TAG, "Voice result: $text")
                val vm = MainViewModel.instance
                if (vm == null) {
                    Log.w(TAG, "MainViewModel.instance is null, cannot send message")
                } else {
                    val command = text.trim().lowercase()
                    when (command) {
                        "махни рукой" -> vm.triggerOverlayWave()
                        "медуза" -> vm.setRobotSkin(2)
                        "робот" -> vm.setRobotSkin(1)
                        "расти", "рости" -> vm.triggerAvatarGrow()
                        "сдуйся", "сдуйсь" -> vm.triggerAvatarShrink()
                        "уйди" -> {
                            val stopIntent = Intent(this@FloatingRobotService, FloatingRobotService::class.java).apply {
                                action = ACTION_STOP
                            }
                            startService(stopIntent)

                            try {
                                val intent = Intent(this@FloatingRobotService, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                }
                                startActivity(intent)
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to bring MainActivity to front: ${e.message}")
                            }
                        }
                        "умный режим" -> vm.enableSmartMode()
                        "режим калькулятора" -> vm.disableSmartMode()
                        else -> vm.sendUserMessage(text)
                    }
                }
                MainViewModel.instance?.setOverlayListening(false)
            },
                        onError = { error ->
                Log.w(TAG, "Voice error: $error")
                MainViewModel.instance?.setOverlayListening(false)
            }
        )

                                       // Отдельная корутина: следит за сигналом прыжка и взводит флаг.
        // Стартует ДО корутины анимации, чтобы флаг не терялся, если сигнал
        // придёт в первые миллисекунды. Корректно работает и позже.
        lifecycleScope.launch {
            MainViewModel.instance?.robotJumpSignal?.collect { isJumping ->
                if (isJumping) {
                    jumpActive = true
                    jumpElapsedMs = 0L
                }
            }
        }

        lifecycleScope.launch {
            MainViewModel.instance?.avatarGrowSignal?.collect { grow ->
                if (grow) {
                    animateOverlayScale(target = 3.0f, moveToCenter = true)
                    MainViewModel.instance?.clearAvatarSignal("grow")
                }
            }
        }

        lifecycleScope.launch {
            MainViewModel.instance?.avatarShrinkSignal?.collect { shrink ->
                if (shrink) {
                    animateOverlayScale(target = 0.5f, moveToCenter = false)
                    MainViewModel.instance?.clearAvatarSignal("shrink")
                }
            }
        }

                               // ========== ЕДИНАЯ АНИМАЦИЯ ПОЛОЖЕНИЯ ОКНА ==========
        // Одна корутина управляет params.y, складывая две анимации:
        //  - bob: непрерывное покачивание окна вверх-вниз (амплитуда 11 dp,
        //    период 2400 мс, синус). Внутренний bob канваса отключён
        //    (bobAmplitude = 0f в RobotOverlayContent), чтобы не было наложения.
        //  - jump: прыжок окна вверх при robotJumpSignal (амплитуда 80 dp,
        //    тайминги синхронны с внутренним jumpProgressAnim: подъём 200 мс,
        //    пауза 200 мс, спуск 200 мс).
        // Пока идёт прыжок, bob приостанавливается, чтобы не конфликтовать.
        //
        // baseY определяется ДИНАМИЧЕСКИ: при первом появлении robotView
        // запоминается его текущий params.y. До появления робота цикл просто
        // ждёт. Это решает проблему, что onCreate выполняется раньше
        // onStartCommand (когда robotView ещё null).

                // Горизонтальное покачивание окна overlay — 6 dp, период 3100 мс,
        // чтобы не совпадать с bob по Y (2400 мс). Окно плавно смещается
        // влево-вправо, робот внутри поворачивается по гравитации отдельно.
        lifecycleScope.launch {
            val density = resources.displayMetrics.density
            val swayAmplitudePx = (6 * density).toInt()
            var swayPhaseMs = 0L
            val frameMs = 16L

            while (true) {
                delay(frameMs)

                val currentView = robotView
                val currentParams = currentView?.layoutParams as? WindowManager.LayoutParams
                if (currentView == null || currentParams == null) continue
                if (isDragging) continue

                if (baselineX < 0) {
                    baselineX = currentParams.x
                }

                swayPhaseMs = (swayPhaseMs + frameMs) % 3100L
                val phase = (swayPhaseMs.toFloat() / 3100f) * 2f * PI.toFloat()
                val offsetX = (sin(phase) * swayAmplitudePx).toInt()

                val screenW = resources.displayMetrics.widthPixels
                val scale = MainViewModel.instance?.overlayRobotScale?.value ?: 1f
                val robotW = ROBOT_WIDTH_DP * density * scale
                val padX = ROBOT_PAD_X_DP * density * scale
                val minX = -robotW * ROBOT_OVERFLOW_X_FRACTION - padX
                val maxX = screenW + robotW * ROBOT_OVERFLOW_X_FRACTION - padX - robotW
                val newX = (baselineX + offsetX).coerceIn(minX.toInt(), maxX.toInt())
                if (currentParams.x != newX) {
                    currentParams.x = newX
                    try {
                        windowManager.updateViewLayout(currentView, currentParams)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to update window layout on sway: ${e.message}")
                    }
                }
            }
        }

            lifecycleScope.launch {
            val density = resources.displayMetrics.density
            val bobAmplitudePx = (BOB_WINDOW_AMPLITUDE_DP * density).toInt()
            val jumpAmplitudePx = (JUMP_WINDOW_AMPLITUDE_DP * density).toInt()

                        var bobPhaseMs = 0L
            val frameMs = 16L

            while (true) {
                delay(frameMs)

                val currentView = robotView
                val currentParams = currentView?.layoutParams as? WindowManager.LayoutParams

                                // Если робота ещё нет — ждём.
                if (currentView == null || currentParams == null) {
                    continue
                }

                // Пока палец на роботе — анимация не двигает окно.
                // Позицию задаёт ACTION_MOVE перетаскиванием.
                if (isDragging) {
                    continue
                }

                // При первом появлении робота — запоминаем его текущий Y
                // как базовый. baselineY — поле класса, обновляется при
                // перетаскивании робота пользователем, чтобы анимация
                // не возвращала окно на старое место.
                if (baselineY < 0) {
                    baselineY = currentParams.y
                }
                val baseline = baselineY

                // Пока идёт прыжок — bob не двигаем, ждём окончания.
                if (jumpActive) {
                    jumpElapsedMs += frameMs

                    // Фазы прыжка (синхронно с jumpProgressAnim в ThinkingRobotAnimation):
                    //   0–250    мс — стоим (пламя разгорается)
                    //   250–450  мс — подъём на jumpAmplitudePx
                    //   450–650  мс — стоим в верхней точке
                    //   650–900  мс — спуск
                    //   900–1100 мс — стоим (пламя гаснет)
                    val jumpOffsetPx: Int = when {
                        jumpElapsedMs < 250L -> 0
                        jumpElapsedMs < 450L -> {
                            val t = (jumpElapsedMs - 250L).toFloat() / 200f
                            val eased = t * t * (3f - 2f * t)
                            -(jumpAmplitudePx * eased).toInt()
                        }
                        jumpElapsedMs < 650L -> -jumpAmplitudePx
                        jumpElapsedMs < 900L -> {
                            val t = (jumpElapsedMs - 650L).toFloat() / 250f
                            val eased = t * t * (3f - 2f * t)
                            -(jumpAmplitudePx * (1f - eased)).toInt()
                        }
                        jumpElapsedMs < 1100L -> 0
                        else -> {
                            jumpActive = false
                            jumpElapsedMs = 0L
                            0
                        }
                    }

                    val newY = (baseline + jumpOffsetPx).coerceAtLeast(0)
                    if (currentParams.y != newY) {
                        currentParams.y = newY
                        try {
                            windowManager.updateViewLayout(currentView, currentParams)
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to update window layout on jump: ${e.message}")
                        }
                    }
                } else {
                    // Bob: синус, полный цикл туда-обратно за BOB_WINDOW_PERIOD_MS.
                    bobPhaseMs = (bobPhaseMs + frameMs) % BOB_WINDOW_PERIOD_MS
                    val phase = (bobPhaseMs.toFloat() / BOB_WINDOW_PERIOD_MS.toFloat()) * 2f * PI.toFloat()
                    val bobOffsetPx = -(sin(phase) * bobAmplitudePx).toInt()

                    val newY = (baseline + bobOffsetPx).coerceAtLeast(0)
                    if (currentParams.y != newY) {
                        currentParams.y = newY
                                             try {
                            windowManager.updateViewLayout(currentView, currentParams)
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to update window layout on bob: ${e.message}")
                        }
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        Log.d(TAG, "onStartCommand: action=${intent?.action}")

                when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_HIDE -> {
                robotView?.visibility = android.view.View.GONE
                Log.d(TAG, "Robot overlay hidden (app in foreground)")
            }
                       ACTION_SHOW -> {
                if (robotView == null) {
                    addRobotOverlay()
                }
                robotView?.visibility = android.view.View.VISIBLE
                Log.d(TAG, "Robot overlay shown (app in background)")
            }
            else -> {
                if (robotView == null) addRobotOverlay()
                robotView?.visibility = android.view.View.VISIBLE
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        gravitySensorListener?.let { sensorManager?.unregisterListener(it) }
        gravitySensorListener = null
        sensorManager = null
        removeRobotOverlay()
        voiceRecognizer?.destroy()
        voiceRecognizer = null
        isRunning = false
        MainViewModel.instance?.setFloatingRunning(false)
        // Overlay закрылся — если MainActivity тоже в фоне, ставим офлайн.
        // onDisconnect в setOnline подстрахует, если процесс убьют.
        FirebaseChatManager.setOnline(false)
        Log.d(TAG, "Service destroyed")
    }

    // Пользователь смахнул задачу приложения. MainActivity и MainViewModel
    // умирают, но foreground-сервис живёт. Без этой обработки overlay остаётся
    // висеть с мёртвой ссылкой на ViewModel и не реагирует на тапы.
    // Останавливаем сервис — робот 2 исчезает вместе с приложением.
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        Log.d(TAG, "onTaskRemoved: app task swiped away, stopping service")
        stopSelf()
    }

    // ========== OVERLAY РОБОТА ==========

   private fun addRobotOverlay() {
    val viewModel = MainViewModel.instance
    if (viewModel == null) {
        Log.w(TAG, "MainViewModel.instance is null — robot overlay won't render")
        return
    }

    val view = ComposeOverlayView(this).apply {
        setOverlayContent {
            RobotOverlayContent(viewModel = viewModel)
        }
    }

    val initialScale = MainViewModel.instance?.overlayRobotScale?.value ?: 1f
    val widthPx = (340 * resources.displayMetrics.density * initialScale).toInt()
    val heightPx = (380 * resources.displayMetrics.density * initialScale).toInt()

    val params = WindowManager.LayoutParams(
        widthPx,
        heightPx,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 100
        y = 300
    }

                                      view.setOnTouchListener(object : View.OnTouchListener {
        private var initialX = 0
        private var initialY = 0
        private var touchX = 0f
        private var touchY = 0f
        private var downTime = 0L
        private var lastTapTime = 0L
        // Флаг: тап был обработан как одиночный — если в течение 400 мс придёт
        // второй тап, он будет считаться двойным, но распознавание уже запущено.
        private var singleTapHandled = false

        // Расстояние между двумя пальцами в текущем событии.
        // Возвращает -1, если пальцев меньше двух.
        private fun pinchDistance(e: MotionEvent): Float {
            if (e.pointerCount < 2) return -1f
            val dx = e.getX(0) - e.getX(1)
            val dy = e.getY(0) - e.getY(1)
            return kotlin.math.sqrt(dx * dx + dy * dy)
        }

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    downTime = System.currentTimeMillis()
                    // Пока палец на роботе — корутина анимации не двигает окно.
                    isDragging = true
                    isPinching = false
                    pinchBaseDistance = 0f
                    return true
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Второй палец коснулся экрана — начинаем pinch.
                    // Перетаскивание одним пальцем отключается на время pinch.
                    val dist = pinchDistance(event)
                    if (dist > 0f) {
                        pinchBaseDistance = dist
                        pinchBaseScale = MainViewModel.instance?.overlayRobotScale?.value ?: 1f
                        isPinching = true
                    }
                    return true
                }

                               MotionEvent.ACTION_MOVE -> {
                    if (isPinching && event.pointerCount >= 2) {
                        val dist = pinchDistance(event)
                        if (dist > 0f && pinchBaseDistance > 0f) {
                                                        val ratio = dist / pinchBaseDistance
                            val newScale = (pinchBaseScale * ratio).coerceIn(0.5f, 3.0f)

                            // Запоминаем старые размеры и позицию до изменения.
                            val oldW = params.width
                            val oldH = params.height
                            val oldX = params.x
                            val oldY = params.y

                            // Новые размеры окна — базовые 340 × 380 dp, умноженные на scale.
                            // Но не больше размера экрана: окно останавливается на экране,
                            // а канвас внутри продолжает расти и обрезается краями окна.
                            val density = resources.displayMetrics.density
                            val screenW = resources.displayMetrics.widthPixels
                            val screenH = resources.displayMetrics.heightPixels
                            val wantedW = (340 * density * newScale).toInt()
                            val wantedH = (380 * density * newScale).toInt()
                            val newW = wantedW.coerceAtMost(screenW)
                            val newH = wantedH.coerceAtMost(screenH)

                            // Сдвигаем позицию так, чтобы центр окна остался на месте.
                            val deltaX = (newW - oldW) / 2
                            val deltaY = (newH - oldH) / 2

                            params.width = newW
                            params.height = newH
                            params.x = oldX - deltaX
                            params.y = oldY - deltaY

                            // Не выпускаем центр окна за пределы экрана.
                            // Робот всегда остаётся в видимой части экрана.
                            val centerX = params.x + newW / 2
                            val centerY = params.y + newH / 2
                            val clampedCenterX = centerX.coerceIn(0, screenW)
                            val clampedCenterY = centerY.coerceIn(0, screenH)
                            params.x = clampedCenterX - newW / 2
                            params.y = clampedCenterY - newH / 2

                            // Применяем ограничения по РОБОТУ (не по окну) после pinch.
                            // Иначе в крупном размере окно почти всё занимает экран,
                            // и робот «прилипает» к центру.
                            val robotW = ROBOT_WIDTH_DP * density * newScale
                            val robotH = ROBOT_HEIGHT_DP * density * newScale
                            val padX = ROBOT_PAD_X_DP * density * newScale
                            val padY = ROBOT_PAD_Y_DP * density * newScale
                            val minX = -robotW * ROBOT_OVERFLOW_X_FRACTION - padX
                            val maxX = screenW + robotW * ROBOT_OVERFLOW_X_FRACTION - padX - robotW
                            val minY = -robotH * ROBOT_OVERFLOW_TOP_FRACTION - padY
                            val maxY = screenH + robotH * ROBOT_OVERFLOW_BOTTOM_FRACTION - padY - robotH
                            params.x = params.x.coerceIn(minX.toInt(), maxX.toInt())
                            params.y = params.y.coerceIn(minY.toInt(), maxY.toInt())

                            // Синхронизируем baselineX/baselineY — чтобы bob/sway/jump
                            // не дёрнулись после изменения размера окна.
                            if (baselineY >= 0) {
                                baselineY = baselineY - deltaY
                            }
                            if (baselineX >= 0) {
                                baselineX = baselineX - deltaX
                            }
                            // И сразу пересчитываем baseline под новые границы.
                            baselineX = params.x
                            baselineY = params.y

                            windowManager.updateViewLayout(view, params)
                            MainViewModel.instance?.setOverlayRobotScale(newScale)
                        }
                        return true
                    }

                    // Один палец — перетаскивание.
                    val dxTotal = event.rawX - touchX
                    val dyTotal = event.rawY - touchY
                    val moved = kotlin.math.abs(dxTotal) > 15 || kotlin.math.abs(dyTotal) > 15

                    if (moved) {
                        val density = resources.displayMetrics.density
                        val scale = MainViewModel.instance?.overlayRobotScale?.value ?: 1f
                        val screenW = resources.displayMetrics.widthPixels
                        val screenH = resources.displayMetrics.heightPixels

                        val robotW = ROBOT_WIDTH_DP * density * scale
                        val robotH = ROBOT_HEIGHT_DP * density * scale
                        val padX = ROBOT_PAD_X_DP * density * scale
                        val padY = ROBOT_PAD_Y_DP * density * scale

                        // Границы params.x/params.y, при которых РОБОТ (не окно)
                        // может уйти за край экрана на заданную долю.
                        val minX = -robotW * ROBOT_OVERFLOW_X_FRACTION - padX
                        val maxX = screenW + robotW * ROBOT_OVERFLOW_X_FRACTION - padX - robotW
                        val minY = -robotH * ROBOT_OVERFLOW_TOP_FRACTION - padY
                        val maxY = screenH + robotH * ROBOT_OVERFLOW_BOTTOM_FRACTION - padY - robotH

                        params.x = (initialX + dxTotal.toInt()).coerceIn(minX.toInt(), maxX.toInt())
                        params.y = (initialY + dyTotal.toInt()).coerceIn(minY.toInt(), maxY.toInt())
                        windowManager.updateViewLayout(view, params)
                        baselineY = params.y
                        baselineX = params.x
                    }
                    return true
                }

                MotionEvent.ACTION_POINTER_UP -> {
                    // Один из двух пальцев поднят. Pinch заканчивается.
                    isPinching = false
                    pinchBaseDistance = 0f
                    // Синхронизируем опорные координаты под текущее положение окна
                    // и оставшийся палец. Иначе перетаскивание одним пальцем после
                    // pinch возвращает окно на позицию до pinch.
                    initialX = params.x
                    initialY = params.y
                    val remainingIndex = if (event.actionIndex == 0) 1 else 0
                    if (event.pointerCount > remainingIndex) {
                        touchX = event.getRawX(remainingIndex)
                        touchY = event.getRawY(remainingIndex)
                    }
                    return true
                }

                 MotionEvent.ACTION_UP -> {
                    // Палец отпущен — анимация снова может двигать окно.
                    isDragging = false
                    isPinching = false
                    pinchBaseDistance = 0f

                    val dxSigned = event.rawX - touchX
                    val dySigned = event.rawY - touchY
                    val dx = kotlin.math.abs(dxSigned)
                    val dy = kotlin.math.abs(dySigned)
                    val dt = System.currentTimeMillis() - downTime

                    // СВАЙП ВВЕРХ: быстрое движение (<300 мс), вверх (>50 px),
                    // без большого бокового сноса. Триггерит прыжок.
                    if (dt < 300 && dySigned < -50f && dx < dy * 0.6f) {
                        MainViewModel.instance?.triggerRobotJump()
                        return true
                    }

                    // СВАЙП ВЛЕВО/ВПРАВО: быстрое движение (<300 мс), по X (>50 px),
                    // без большого вертикального сноса. Триггерит наклон головы.
                    if (dt < 300 && dx > 50 && dx > dy * 1.5f) {
                        val direction = if (dxSigned < 0f) -1f else 1f
                        val vm = MainViewModel.instance
                        vm?.triggerOverlayHeadTilt(direction)
                        return true
                    }

                                       // ТАП: не двигались и быстро отпустили
                    if (dx < 15 && dy < 15 && dt < 300) {
                        val now = System.currentTimeMillis()
                        val vm = MainViewModel.instance
                        if (vm == null) {
                            // MainViewModel уже мёртв (приложение закрыто), а сервис
                            // ещё жив. Тап обработать нечем — останавливаем сервис,
                            // чтобы overlay не висел мёртвым.
                            Log.w(TAG, "Tap on overlay but MainViewModel is null — stopping service")
                            val stopIntent = Intent(this@FloatingRobotService, FloatingRobotService::class.java).apply {
                                action = ACTION_STOP
                            }
                            startService(stopIntent)
                            return true
                        }

                        val isListening = vm.overlayListening.value
                        val isDoubleTap = (now - lastTapTime < 400) && singleTapHandled

                        if (isDoubleTap) {
                            // ДВОЙНОЙ ТАП — убираем overlay, поднимаем MainActivity.
                            // Распознавание, если работает, глушим жёстко.
                            singleTapHandled = false
                            lastTapTime = 0L

                            voiceRecognizer?.stop()
                            vm.setOverlayListening(false)

                            val stopIntent = Intent(this@FloatingRobotService, FloatingRobotService::class.java).apply {
                                action = ACTION_STOP
                            }
                            startService(stopIntent)

                            try {
                                val intent = Intent(this@FloatingRobotService, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                }
                                startActivity(intent)
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to bring MainActivity to front: ${e.message}")
                            }
                        } else if (isListening) {
                            // ОДИНОЧНЫЙ ТАП В РЕЖИМЕ СЛУШАНИЯ — отмена.
                            // Жёстко убиваем recognizer, чтобы отменить отложенный onResult,
                            // и сбрасываем флаг, чтобы аура погасла. Overlay остаётся.
                            Log.d(TAG, "Single tap while listening — cancel recognition")
                            singleTapHandled = false
                            lastTapTime = 0L

                            voiceRecognizer?.stop()
                            vm.setOverlayListening(false)
                        } else {
                            // ОДИНОЧНЫЙ ТАП В РЕЖИМЕ ПОКОЯ — запуск распознавания.
                            singleTapHandled = true
                            lastTapTime = now

                            // Не запускаем распознавание, пока робот занят:
                            // говорит, думает, сжимает беседу или загружает модель.
                            // Иначе можно случайным тапом отправить новое сообщение,
                            // пока предыдущее ещё не обработано.
                            if (vm.isSpeaking.value ||
                                vm.state.value.isActive() ||
                                vm.isCompressing.value ||
                                vm.cloudState.value.isActive()) {
                                Log.d(TAG, "Robot busy — skip voice recognition")
                                return true
                            }

                            vm.setOverlayListening(true)
                            if (voiceRecognizer == null) {
                                voiceRecognizer = VoiceRecognizer(
                                    context = applicationContext,
                                    onResult = { text ->
                                        Log.d(TAG, "Voice result: $text")
                                        val innerVm = MainViewModel.instance
                                        if (innerVm == null) {
                                            Log.w(TAG, "MainViewModel.instance is null, cannot send message")
                                        } else {
                                            val command = text.trim().lowercase()
                                            when (command) {
                                                "махни рукой" -> innerVm.triggerOverlayWave()
                                                "медуза" -> innerVm.setRobotSkin(2)
                                                "робот" -> innerVm.setRobotSkin(1)
                                                "расти", "рости" -> innerVm.triggerAvatarGrow()
                                                "сдуйся", "сдуйсь" -> innerVm.triggerAvatarShrink()
                                                "уйди" -> {
                                                    val stopIntent = Intent(this@FloatingRobotService, FloatingRobotService::class.java).apply {
                                                        action = ACTION_STOP
                                                    }
                                                    startService(stopIntent)
                                                    try {
                                                        val intent = Intent(this@FloatingRobotService, MainActivity::class.java).apply {
                                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                                                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                                        }
                                                        startActivity(intent)
                                                    } catch (e: Exception) {
                                                        Log.w(TAG, "Failed to bring MainActivity to front: ${e.message}")
                                                    }
                                                }
                                                "умный режим" -> innerVm.enableSmartMode()
                                                "режим калькулятора" -> innerVm.disableSmartMode()
                                                else -> innerVm.sendUserMessage(text)
                                            }
                                        }
                                        MainViewModel.instance?.setOverlayListening(false)
                                    },
                                    onError = { error ->
                                        Log.w(TAG, "Voice error: $error")
                                        MainViewModel.instance?.setOverlayListening(false)
                                    }
                                )
                            }
                            voiceRecognizer?.start()
                        }
                    }
                    return true
                }
            }
            return false
        }
    })

    try {
        windowManager.addView(view, params)
        robotView = view
        baselineX = params.x
        baselineY = params.y
        Log.d(TAG, "Robot overlay added")
    } catch (e: Exception) {
        Log.e(TAG, "Failed to add robot overlay: ${e.message}", e)
    }
}
    /**
     * Плавно меняет overlayRobotScale от текущего до target за 4 секунды.
     * Обновляет overlayRobotScale И размер окна overlay.
     * Если moveToCenter = true — сохраняет текущую позицию в MainViewModel,
     * и плавно двигает окно к центру экрана (вместе с увеличением).
     * Если moveToCenter = false — двигает к сохранённой позиции
     * (или к центру, если сохранённой нет).
     */
    private fun animateOverlayScale(target: Float, moveToCenter: Boolean) {
        lifecycleScope.launch {
            val vm = MainViewModel.instance ?: return@launch
            val view = robotView ?: return@launch
            val params = view.layoutParams as? WindowManager.LayoutParams ?: return@launch

            val density = resources.displayMetrics.density
            val screenW = resources.displayMetrics.widthPixels
            val screenH = resources.displayMetrics.heightPixels

            // Целевой центр окна
            val targetCenterX: Int
            val targetCenterY: Int
            if (moveToCenter) {
                // Сохраняем текущую позицию перед расти
                vm.saveOverlayPosition(params.x, params.y)
                targetCenterX = screenW / 2
                targetCenterY = screenH / 2
            } else {
                if (vm.hasSavedOverlayPosition()) {
                    // Восстанавливаем позицию. Сохранён x/y — это левый верхний угол окна
                    // ПРИ СТАРОМ размере. Пересчитаем центр из сохранённых x/y и старого размера.
                    // Но старый размер неизвестен — используем текущий (уменьшенный) размер.
                    // Проще: считаем сохранённые x/y центром робота в момент сохранения,
                    // но это не так. Тогда: сохранённые x/y — левый верх окна.
                    // Восстановим левый верх = сохранённые x/y. А центр = x + w/2.
                    val savedX = vm.getSavedOverlayX()
                    val savedY = vm.getSavedOverlayY()
                    targetCenterX = savedX + params.width / 2
                    targetCenterY = savedY + params.height / 2
                } else {
                    targetCenterX = screenW / 2
                    targetCenterY = screenH / 2
                }
            }

            val start = vm.overlayRobotScale.value
            val end = target.coerceIn(0.5f, 3.0f)
            val totalDurationMs = 4000L
            val frameMs = 16L
            val steps = (totalDurationMs / frameMs).toInt().coerceAtLeast(1)
            val delta = (end - start) / steps
            var current = start

            val startCenterX = params.x + params.width / 2
            val startCenterY = params.y + params.height / 2

            repeat(steps) {
                current += delta
                val newScale = current.coerceIn(0.5f, 3.0f)
                vm.setOverlayRobotScale(newScale)

                val newW = (340 * density * newScale).toInt()
                val newH = (380 * density * newScale).toInt()
                params.width = newW
                params.height = newH

                // Интерполируем центр окна от startCenter к targetCenter
                val t = (it + 1).toFloat() / steps
                val cx = (startCenterX + (targetCenterX - startCenterX) * t).toInt()
                val cy = (startCenterY + (targetCenterY - startCenterY) * t).toInt()

                params.x = cx - newW / 2
                params.y = cy - newH / 2

                // Ограничиваем, чтобы окно не ушло слишком далеко за экран
                params.x = params.x.coerceIn(-newW / 2, screenW - newW / 2)
                params.y = params.y.coerceIn(-newH / 2, screenH - newH / 2)

                try {
                    windowManager.updateViewLayout(view, params)
                } catch (e: Exception) {
                    Log.w(TAG, "animateOverlayScale: ${e.message}")
                }
                delay(frameMs)
            }

            // Синхронизируем baseline, чтобы bob/sway не дёрнули окно
            baselineX = params.x
            baselineY = params.y
        }
    }

    private fun removeRobotOverlay() {
        robotView?.let {
            try {
                windowManager.removeView(it)
                Log.d(TAG, "Robot overlay removed")
            } catch (e: Exception) {
                Log.w(TAG, "removeRobotOverlay failed: ${e.message}")
            }
            robotView = null
        }
    }

    // ========== ГРАВИТАЦИЯ (наклон робота 2) ==========

    private fun setupGravitySensor() {
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        // TYPE_GRAVITY даёт уже отфильтрованный гравитационный вектор
        // без шума от движений телефона. Если сенсора нет — fallback на акселерометр.
        val gravitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val fallbackAccel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val sensorToUse = gravitySensor ?: fallbackAccel
        if (sensorToUse == null) {
            Log.w(TAG, "No gravity/accelerometer sensor — gravity rotation disabled")
            return
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type != Sensor.TYPE_GRAVITY &&
                    event.sensor.type != Sensor.TYPE_ACCELEROMETER) return

                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]

                // Телефон лежит плашмя — гравитации в плоскости экрана нет.
                // Плавно ведём угол к 0, чтобы робот не дёргался.
                if (kotlin.math.abs(z) > 8f) {
                    smoothedGravityRotation = smoothedGravityRotation * 0.9f
                    MainViewModel.instance?.setOverlayGravityRotation(smoothedGravityRotation)
                    return
                }

                // Угол наклона телефона в плоскости экрана.
                // atan2(-x, y) даёт угол, на который надо довернуть робота,
                // чтобы его низ смотрел вниз по гравитации.
            var angleDeg = Math.toDegrees(kotlin.math.atan2(x.toDouble(), y.toDouble())).toFloat()
                // Компенсация поворота экрана (ландшафт).
                // Акселерометр всегда в системе координат устройства,
                // поэтому для ландшафта добавляем поворот дисплея.
                val displayRotation = try {
                    @Suppress("DEPRECATION")
                    windowManager.defaultDisplay.rotation
                } catch (e: Exception) {
                    Surface.ROTATION_0
                }
                angleDeg += when (displayRotation) {
                    Surface.ROTATION_90 -> -90f
                    Surface.ROTATION_180 -> 180f
                    Surface.ROTATION_270 -> 90f
                    else -> 0f
                }

                // Нормализуем в диапазон -180..180, чтобы не было скачков.
                if (angleDeg > 180f) angleDeg -= 360f
                if (angleDeg < -180f) angleDeg += 360f

                // Нормализуем delta в диапазон [-180, 180] — кратчайший путь.
                // Без этого при перевороте телефона угол скачет с +180 на -180,
                // и сглаживание дёргается, не зная, куда крутиться.
                var delta = angleDeg - smoothedGravityRotation
                delta = ((delta + 540f) % 360f) - 180f

                // Мёртвая зона: если изменение угла меньше 2.5°, не двигаем робота.
                if (kotlin.math.abs(delta) < 2.5f) {
                    return
                }
                // Low-pass фильтр: сильнее сглаживаем, чтобы не было дрожи.
                smoothedGravityRotation = smoothedGravityRotation * 0.94f + angleDeg * 0.06f
                MainViewModel.instance?.setOverlayGravityRotation(smoothedGravityRotation)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                // не используется
            }
        }

        gravitySensorListener = listener
        sensorManager?.registerListener(
            listener,
            sensorToUse,
            SensorManager.SENSOR_DELAY_GAME
        )
        Log.d(TAG, "Gravity sensor registered")
    }

    // ========== NOTIFICATION ==========

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Плавающий ИИ-Друг",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Робот работает поверх других приложений"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingRobotService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ИИ-Друг работает")
            .setContentText("Робот на экране. Коснитесь робота для вопроса.")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Выключить",
                stopIntent
            )
            .setOngoing(true)
            .build()
    }
}
