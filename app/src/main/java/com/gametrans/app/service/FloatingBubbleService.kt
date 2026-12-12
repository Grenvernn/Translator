package com.gametrans.app.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import com.gametrans.app.MainActivity
import com.gametrans.app.R
import com.gametrans.app.ocr.GameOcrManager
import com.gametrans.app.ocr.GameTextBlock
import com.gametrans.app.translation.TranslationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

class FloatingBubbleService : Service(), TextToSpeech.OnInitListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var windowManager: WindowManager

    // UI Views
    private var bubbleView: View? = null
    private var dialogView: View? = null
    private var removeTargetView: View? = null
    private var inPlaceOverlayView: View? = null

    private lateinit var bubbleParams: WindowManager.LayoutParams
    private lateinit var removeTargetParams: WindowManager.LayoutParams
    private lateinit var inPlaceOverlayParams: WindowManager.LayoutParams

    // Screen Dimensions
    private var screenWidth = 1080
    private var screenHeight = 1920

    // Managers
    private lateinit var screenCaptureManager: ScreenCaptureManager
    private lateinit var ocrManager: GameOcrManager
    private lateinit var translationManager: TranslationManager
    private var tts: TextToSpeech? = null

    // Preferences / State
    private var sourceLang = "ja"
    private val targetLang = "id"
    private var translationJob: Job? = null
    private var bubbleAnimator: ValueAnimator? = null
    private var currentFontSizeSp = 18f

    companion object {
        private val running = MutableStateFlow(false)
        val isRunning = running.asStateFlow()
        const val DEFAULT_DISPLAY_MODE = "subtitle"
        const val ACTION_STOP_SERVICE = "action_stop_service"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val CHANNEL_ID = "GameTransServiceChannel"
        const val NOTIFICATION_ID = 101
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        updateScreenDimensions()

        screenCaptureManager = ScreenCaptureManager(this, ::stopSelf)
        ocrManager = GameOcrManager()
        translationManager = TranslationManager(this)
        try {
            tts = TextToSpeech(this, this)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        createNotificationChannel()
    }

    private fun updateScreenDimensions() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Handle stop action from notification
        if (intent?.action == ACTION_STOP_SERVICE) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (running.value) return START_NOT_STICKY
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        }

        try {
            val notification = createNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            if (resultCode == Activity.RESULT_OK && resultData != null &&
                Settings.canDrawOverlays(this) && screenCaptureManager.initProjection(resultCode, resultData) &&
                initFloatingBubble()
            ) {
                initRemoveTarget()
                running.value = true
            } else {
                showCaptureStartError()
            }
        } catch (e: RuntimeException) {
            Log.w("GameTransService", "Could not start overlay service", e)
            showCaptureStartError()
        }
        return START_NOT_STICKY
    }

    private fun showCaptureStartError() {
        Toast.makeText(this, R.string.capture_start_failed, Toast.LENGTH_LONG).show()
        stopSelf()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val previousWidth = screenWidth
        val previousHeight = screenHeight
        updateScreenDimensions()
        if (previousWidth == screenWidth && previousHeight == screenHeight) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            screenCaptureManager.resize(screenWidth, screenHeight)
        }
        translationJob?.cancel()
        dismissInPlaceOverlay()
        dismissTranslationDialog()
        showRemoveTarget(false)
        bubbleView?.let {
            bubbleParams.y = bubbleParams.y.coerceIn(0, (screenHeight - it.height).coerceAtLeast(0))
            snapBubbleToNearestEdge()
        }
    }

    /**
     * FIX: When the user closes or swipes away MainActivity from Recent Apps,
     * automatically stop this service and remove the floating bubble cleanly!
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val prefs = getSharedPreferences("gametrans_prefs", Context.MODE_PRIVATE)
        val stopOnExit = prefs.getBoolean("auto_stop_on_exit", true)
        if (stopOnExit) {
            stopSelf()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_text)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingBubbleService::class.java).apply {
                action = ACTION_STOP_SERVICE
            },
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("🎮 GameTrans Aktif")
            .setContentText("Ketuk gelembung di layar untuk menerjemahkan game.")
            .setSmallIcon(R.drawable.ic_translate_bubble)
            .setContentIntent(openIntent)
            .addAction(R.drawable.ic_close, "Hentikan", stopIntent)
            .setOngoing(true)
            .build()
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun initFloatingBubble(): Boolean {
        return try {
            bubbleView = LayoutInflater.from(this).inflate(R.layout.layout_floating_bubble, null).apply {
                findViewById<ImageView>(R.id.bubbleIcon).imageTintList =
                    ColorStateList.valueOf(getColor(R.color.bubble_icon_tint))
            }

            val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            bubbleParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.LEFT
                x = (12 * resources.displayMetrics.density).toInt()
                y = screenHeight / 3
            }

            val badgeLang = bubbleView?.findViewById<TextView>(R.id.badgeLang)
            badgeLang?.text = targetLang.uppercase()

            bubbleView?.setOnClickListener { onBubbleTapped() }
            val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
            bubbleView?.setOnTouchListener(object : View.OnTouchListener {
                private var initialX = 0
                private var initialY = 0
                private var initialTouchX = 0f
                private var initialTouchY = 0f
                private var isMoved = false

                override fun onTouch(v: View, event: MotionEvent): Boolean {
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            bubbleAnimator?.cancel()
                            initialX = bubbleParams.x
                            initialY = bubbleParams.y
                            initialTouchX = event.rawX
                            initialTouchY = event.rawY
                            isMoved = false
                            return true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = (event.rawX - initialTouchX).toInt()
                            val dy = (event.rawY - initialTouchY).toInt()

                            if (!isMoved && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) {
                                isMoved = true
                                showRemoveTarget(true)
                            }
                            if (!isMoved) return true

                            bubbleParams.x = (initialX + dx).coerceIn(0, (screenWidth - v.width).coerceAtLeast(0))
                            bubbleParams.y = (initialY + dy).coerceIn(0, (screenHeight - v.height).coerceAtLeast(0))

                            try {
                                windowManager.updateViewLayout(bubbleView, bubbleParams)
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }

                            // Check if hovering over remove target at the bottom
                            checkOverRemoveTarget(event.rawX, event.rawY)
                            return true
                        }
                        MotionEvent.ACTION_UP -> {
                            val shouldRemove = isMoved && isOverRemoveTarget(event.rawX, event.rawY)
                            showRemoveTarget(false)
                            if (shouldRemove) {
                                Toast.makeText(this@FloatingBubbleService, "Layanan GameTrans ditutup", Toast.LENGTH_SHORT).show()
                                stopSelf()
                                return true
                            }

                            if (!isMoved) {
                                v.performClick()
                            } else {
                                snapBubbleToNearestEdge()
                            }
                            return true
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            showRemoveTarget(false)
                            snapBubbleToNearestEdge()
                            return true
                        }
                    }
                    return false
                }
            })

            windowManager.addView(bubbleView, bubbleParams)
            true
        } catch (e: RuntimeException) {
            Log.w("GameTransService", "Could not show floating bubble", e)
            false
        }
    }

    @SuppressLint("InflateParams")
    private fun initRemoveTarget() {
        try {
            removeTargetView = LayoutInflater.from(this).inflate(R.layout.layout_remove_bubble, null)

            val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            removeTargetParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = 60
            }

            removeTargetView?.visibility = View.GONE
            windowManager.addView(removeTargetView, removeTargetParams)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun showRemoveTarget(show: Boolean) {
        removeTargetView?.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun isOverRemoveTarget(rawX: Float, rawY: Float): Boolean {
        val target = removeTargetView?.findViewById<View>(R.id.removeTargetIcon) ?: return false
        if (!target.isShown || target.width == 0) return false
        val location = IntArray(2)
        target.getLocationOnScreen(location)
        return rawX >= location[0] && rawX <= location[0] + target.width &&
            rawY >= location[1] && rawY <= location[1] + target.height
    }

    private fun checkOverRemoveTarget(rawX: Float, rawY: Float) {
        val isOver = isOverRemoveTarget(rawX, rawY)
        val targetIcon = removeTargetView?.findViewById<ImageView>(R.id.removeTargetIcon)
        targetIcon?.scaleX = if (isOver) 1.25f else 1.0f
        targetIcon?.scaleY = if (isOver) 1.25f else 1.0f
    }

    private fun snapBubbleToNearestEdge() {
        updateScreenDimensions()
        val width = bubbleView?.width ?: return
        val margin = (8 * resources.displayMetrics.density).toInt()
        val currentX = bubbleParams.x
        val right = (screenWidth - width - margin).coerceAtLeast(margin)
        val targetX = if (currentX + width / 2 < screenWidth / 2) margin else right

        val animator = ValueAnimator.ofInt(currentX, targetX)
        animator.interpolator = DecelerateInterpolator()
        animator.duration = 220
        animator.addUpdateListener { anim ->
            bubbleParams.x = anim.animatedValue as Int
            try {
                if (bubbleView?.isAttachedToWindow == true) {
                    windowManager.updateViewLayout(bubbleView, bubbleParams)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        bubbleAnimator?.cancel()
        bubbleAnimator = animator
        animator.start()
    }

    private fun setBubbleLoading(loading: Boolean) {
        val progressBar = bubbleView?.findViewById<ProgressBar>(R.id.bubbleLoading)
        val icon = bubbleView?.findViewById<ImageView>(R.id.bubbleIcon)
        progressBar?.visibility = if (loading) View.VISIBLE else View.GONE
        icon?.visibility = if (loading) View.INVISIBLE else View.VISIBLE
    }

    private fun onBubbleTapped() {
        if (translationJob?.isActive == true) return
        setBubbleLoading(true)

        translationJob = serviceScope.launch {
            try {
                val prefs = getSharedPreferences("gametrans_prefs", Context.MODE_PRIVATE)
                sourceLang = prefs.getString("source_lang", "ja") ?: "ja"
                val displayMode = prefs.getString("display_mode", DEFAULT_DISPLAY_MODE)

                bubbleView?.visibility = View.INVISIBLE
                dismissInPlaceOverlay()
                dismissTranslationDialog()
                screenCaptureManager.discardQueuedFrames()
                delay(80)

                val bitmap = screenCaptureManager.captureScreen()
                bubbleView?.visibility = View.VISIBLE
                if (bitmap == null) {
                    Toast.makeText(this@FloatingBubbleService, R.string.capture_frame_unavailable, Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val ocrResult = ocrManager.recognizeText(bitmap, sourceLang)
                val frameWidth = bitmap.width
                val frameHeight = bitmap.height
                bitmap.recycle()
                if (ocrResult.fullText.isBlank()) {
                    Toast.makeText(this@FloatingBubbleService, R.string.no_text_found, Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val canPlaceText = displayMode == "inplace" &&
                    frameWidth == screenWidth && frameHeight == screenHeight
                if (canPlaceText) {
                    val results = translationManager.translateBlocks(ocrResult.blocks, sourceLang, targetLang)
                    if (results.isNotEmpty()) {
                        val translatedBlocks = results.mapNotNull { (block, translated) ->
                            translated?.let { block to it }
                        }
                        if (translatedBlocks.size < results.size) {
                            val message = if (translatedBlocks.isEmpty()) {
                                R.string.translation_unavailable
                            } else {
                                R.string.translation_partial
                            }
                            Toast.makeText(this@FloatingBubbleService, message, Toast.LENGTH_SHORT).show()
                        }
                        if (translatedBlocks.isNotEmpty()) {
                            showInPlaceOverlay(
                                translatedBlocks,
                                ocrResult.fullText,
                                translatedBlocks.joinToString("\n\n") { it.second }
                            )
                        }
                        return@launch
                    }
                }

                val translated = translationManager.translate(ocrResult.fullText, sourceLang, targetLang)
                if (translated == null) {
                    Toast.makeText(this@FloatingBubbleService, R.string.translation_unavailable, Toast.LENGTH_SHORT).show()
                } else {
                    showTranslationDialog(ocrResult.fullText, translated)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                Log.w("GameTransService", "Translation failed", e)
                Toast.makeText(this@FloatingBubbleService, R.string.translation_unavailable, Toast.LENGTH_SHORT).show()
            } finally {
                bubbleView?.visibility = View.VISIBLE
                setBubbleLoading(false)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showInPlaceOverlay(
        translatedBlocks: List<Pair<GameTextBlock, String>>,
        fullOriginalText: String,
        fullTranslatedText: String
    ) {
        dismissInPlaceOverlay()
        dismissTranslationDialog()

        try {
            val overlayRoot = LayoutInflater.from(this).inflate(R.layout.layout_inplace_overlay, null)
            inPlaceOverlayView = overlayRoot
            tintOverlayControls(overlayRoot, R.id.btnOverlayTts, R.id.btnSwitchToSubtitle, R.id.btnCloseOverlay)

            val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            inPlaceOverlayParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.LEFT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            val cardsContainer = overlayRoot.findViewById<FrameLayout>(R.id.overlayCardsContainer)
            val toolbar = overlayRoot.findViewById<View>(R.id.overlayTopBar)
            val tvLang = overlayRoot.findViewById<TextView>(R.id.tvOverlayLang)
            val btnTts = overlayRoot.findViewById<ImageButton>(R.id.btnOverlayTts)
            val btnSwitch = overlayRoot.findViewById<ImageButton>(R.id.btnSwitchToSubtitle)
            val btnClose = overlayRoot.findViewById<ImageButton>(R.id.btnCloseOverlay)

            tvLang.text = translationLanguagePair()

            // Tapping background closes the overlay so the gamer can resume playing immediately
            overlayRoot.setOnClickListener {
                dismissInPlaceOverlay()
            }

            btnSwitch.setOnClickListener {
                dismissInPlaceOverlay()
                showTranslationDialog(fullOriginalText, fullTranslatedText)
            }

            btnClose.setOnClickListener {
                dismissInPlaceOverlay()
            }

            btnTts.setOnClickListener { speakTranslation(fullTranslatedText) }

            val opacity = getSharedPreferences("gametrans_prefs", Context.MODE_PRIVATE)
                .getInt("overlay_opacity", 45).coerceIn(0, 100)
            overlayRoot.doOnLayout {
                if (!addTranslationCards(cardsContainer, toolbar, translatedBlocks, opacity)) {
                    overlayRoot.post {
                        if (inPlaceOverlayView === overlayRoot) {
                            dismissInPlaceOverlay()
                            showTranslationDialog(fullOriginalText, fullTranslatedText)
                        }
                    }
                }
            }
            windowManager.addView(overlayRoot, inPlaceOverlayParams)
        } catch (e: RuntimeException) {
            Log.w("GameTransService", "In-place translation could not be shown", e)
            dismissInPlaceOverlay()
            showTranslationDialog(fullOriginalText, fullTranslatedText)
        }
    }

    private fun addTranslationCards(
        container: FrameLayout,
        toolbar: View,
        translatedBlocks: List<Pair<GameTextBlock, String>>,
        opacity: Int
    ): Boolean {
        val screenOrigin = IntArray(2)
        container.getLocationOnScreen(screenOrigin)
        val windowInsets = ViewCompat.getRootWindowInsets(container)
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val margin = dp(8)
        val usableArea = Rect(
            maxOf(margin, (windowInsets?.left ?: 0) - screenOrigin[0] + margin),
            maxOf(margin, (windowInsets?.top ?: 0) - screenOrigin[1] + margin),
            minOf(container.width, screenWidth - (windowInsets?.right ?: 0) - screenOrigin[0]) - margin,
            minOf(container.height, screenHeight - (windowInsets?.bottom ?: 0) - screenOrigin[1]) - margin
        )
        if (usableArea.width() < dp(84) || usableArea.height() < dp(44)) return false

        val toolbarLocation = IntArray(2)
        toolbar.getLocationOnScreen(toolbarLocation)
        val toolbarLeft = toolbarLocation[0] - screenOrigin[0]
        val toolbarTop = toolbarLocation[1] - screenOrigin[1]
        val occupied = mutableListOf(
            Rect(toolbarLeft, toolbarTop, toolbarLeft + toolbar.width, toolbarTop + toolbar.height)
        )
        val placements = mutableListOf<Pair<TextView, Rect>>()
        val maximumWidth = minOf(dp(360), usableArea.width())
        val maximumHeight = maxOf(dp(44), usableArea.height() / 3).coerceAtMost(usableArea.height())

        for ((block, translatedText) in translatedBlocks) {
            val sourceBounds = Rect(block.boundingBox ?: continue)
            sourceBounds.offset(-screenOrigin[0], -screenOrigin[1])
            if (!Rect.intersects(usableArea, sourceBounds)) continue

            val widthLimit = (sourceBounds.width() + dp(48)).coerceIn(dp(84), maximumWidth)
            val card = TextView(this).apply {
                text = translatedText
                minimumWidth = (sourceBounds.width() + dp(12)).coerceIn(dp(84), widthLimit)
                setPadding(dp(8), dp(5), dp(8), dp(5))
                setTextColor(Color.WHITE)
                setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                textSize = 14f
                includeFontPadding = false
                setLineSpacing(dp(2).toFloat(), 1f)
                gravity = Gravity.START
                if (opacity > 0) {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(8).toFloat()
                        setColor(Color.argb(opacity * 255 / 100, 12, 20, 24))
                    }
                }
                setOnClickListener { dismissInPlaceOverlay() }
                setOnLongClickListener {
                    copyTranslation(translatedText)
                    speakTranslation(translatedText)
                    true
                }
            }
            card.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            if (card.measuredHeight > maximumHeight) return false

            val left = (sourceBounds.left - dp(8))
                .coerceIn(usableArea.left, usableArea.right - card.measuredWidth)
            val top = (sourceBounds.centerY() - card.measuredHeight / 2)
                .coerceIn(usableArea.top, usableArea.bottom - card.measuredHeight)
            val bounds = Rect(left, top, left + card.measuredWidth, top + card.measuredHeight)
            val paddedBounds = Rect(bounds).apply { inset(-dp(3), -dp(3)) }
            if (occupied.any { Rect.intersects(it, paddedBounds) }) return false

            placements.add(card to bounds)
            occupied.add(bounds)
        }

        for ((card, bounds) in placements) {
            container.addView(
                card,
                FrameLayout.LayoutParams(bounds.width(), bounds.height(), Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = bounds.left
                    topMargin = bounds.top
                }
            )
        }
        return placements.isNotEmpty()
    }

    private fun dismissInPlaceOverlay() {
        try {
            if (inPlaceOverlayView != null && inPlaceOverlayView?.isAttachedToWindow == true) {
                windowManager.removeView(inPlaceOverlayView)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            inPlaceOverlayView = null
        }
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun showTranslationDialog(originalText: String, translatedText: String) {
        dismissTranslationDialog()
        try {
            val dialog = LayoutInflater.from(this).inflate(R.layout.layout_translation_dialog, null)
            tintOverlayControls(dialog, R.id.btnFontSize, R.id.btnTts, R.id.btnCopy, R.id.btnClose)

            val params = WindowManager.LayoutParams(
                (screenWidth - dp(24)).coerceIn(1, dp(560)),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = dp(14)
            }

            val resultScroll = dialog.findViewById<ResultScrollView>(R.id.resultScroll)
            resultScroll.maximumHeight = minOf(screenHeight / 2, screenHeight - dp(144))
                .coerceAtLeast(dp(48))

            val translatedView = dialog.findViewById<TextView>(R.id.tvTranslated)
            translatedView.text = translatedText
            translatedView.textSize = currentFontSizeSp
            dialog.findViewById<TextView>(R.id.tvOriginal).text = originalText
            dialog.findViewById<TextView>(R.id.tvLangPairBadge).text = translationLanguagePair()

            val originalSection = dialog.findViewById<View>(R.id.originalSection)
            val toggleOriginal = dialog.findViewById<Button>(R.id.btnToggleOriginal)
            toggleOriginal.visibility = if (originalText.isBlank()) View.INVISIBLE else View.VISIBLE
            toggleOriginal.setOnClickListener {
                val showOriginal = originalSection.visibility != View.VISIBLE
                originalSection.visibility = if (showOriginal) View.VISIBLE else View.GONE
                toggleOriginal.setText(
                    if (showOriginal) R.string.translation_hide_original else R.string.translation_show_original
                )
                if (showOriginal) {
                    originalSection.doOnLayout {
                        resultScroll.post {
                            if (originalSection.visibility == View.VISIBLE) {
                                resultScroll.smoothScrollTo(0, originalSection.top)
                            }
                        }
                    }
                } else {
                    resultScroll.smoothScrollTo(0, 0)
                }
            }

            dialog.findViewById<View>(R.id.dialogDragHandle).setOnTouchListener(
                object : View.OnTouchListener {
                    private var initialOffset = 0
                    private var initialTouchY = 0f

                    override fun onTouch(view: View, event: MotionEvent): Boolean {
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                initialOffset = params.y
                                initialTouchY = event.rawY
                            }
                            MotionEvent.ACTION_MOVE -> {
                                val maximumOffset = (screenHeight - dialog.height - dp(16)).coerceAtLeast(0)
                                params.y = (initialOffset + (initialTouchY - event.rawY).toInt())
                                    .coerceIn(0, maximumOffset)
                                if (dialog.isAttachedToWindow) windowManager.updateViewLayout(dialog, params)
                            }
                        }
                        return true
                    }
                }
            )

            dialog.findViewById<ImageButton>(R.id.btnFontSize).setOnClickListener {
                currentFontSizeSp = when (currentFontSizeSp) {
                    18f -> 22f
                    22f -> 26f
                    else -> 18f
                }
                translatedView.textSize = currentFontSizeSp
            }
            dialog.findViewById<ImageButton>(R.id.btnClose).setOnClickListener { dismissTranslationDialog() }
            dialog.findViewById<ImageButton>(R.id.btnCopy).setOnClickListener { copyTranslation(translatedText) }
            dialog.findViewById<ImageButton>(R.id.btnTts).setOnClickListener { speakTranslation(translatedText) }

            dialogView = dialog
            windowManager.addView(dialog, params)
        } catch (e: RuntimeException) {
            Log.w("GameTransService", "Subtitle could not be shown", e)
            dismissTranslationDialog()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun translationLanguagePair(): String = getString(
        R.string.translation_language_pair,
        sourceLang.uppercase(Locale.ROOT),
        targetLang.uppercase(Locale.ROOT)
    )

    private fun copyTranslation(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("GameTrans", text))
        Toast.makeText(this, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
    }

    private fun speakTranslation(text: String) {
        if (text.isNotBlank()) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "GameTransTTS")
    }

    private fun tintOverlayControls(view: View, vararg buttonIds: Int) {
        val tint = ColorStateList.valueOf(getColor(R.color.overlay_control_tint))
        buttonIds.forEach { view.findViewById<ImageButton>(it).imageTintList = tint }
    }

    private fun dismissTranslationDialog() {
        try {
            if (dialogView != null && dialogView?.isAttachedToWindow == true) {
                windowManager.removeView(dialogView)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            dialogView = null
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            try {
                tts?.language = Locale("id", "ID")
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        running.value = false
        bubbleAnimator?.cancel()
        serviceScope.cancel()
        dismissInPlaceOverlay()
        dismissTranslationDialog()

        try {
            if (removeTargetView != null && removeTargetView?.isAttachedToWindow == true) {
                windowManager.removeView(removeTargetView)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            removeTargetView = null
        }

        try {
            if (bubbleView != null && bubbleView?.isAttachedToWindow == true) {
                windowManager.removeView(bubbleView)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            bubbleView = null
        }

        screenCaptureManager.release()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
