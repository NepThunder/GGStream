package com.livestream.dual

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ChatOverlay(private val context: Context) {
    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var adapter: ChatAdapter? = null
    private var recyclerView: RecyclerView? = null
    private var statusView: TextView? = null
    private var collectJob: Job? = null
    private var statusJob: Job? = null
    private val scopeJob = Job()
    private val scope = CoroutineScope(Dispatchers.Main + scopeJob)
    private var bubbleView: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var fullHeightPx = 0
    private var chatInput: EditText? = null
    private var pollCount = 0
    private var isDragging = false
    private var keyboardListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    private val keyboardHandler = Handler(Looper.getMainLooper())
    private val keyboardCheck = object : Runnable {
        override fun run() {
            val r = root
            val p = params
            if (r == null || p == null || !isShowing) {
                Log.d("ChatOverlay", "poll stopped: root/params/showing invalid")
                return
            }
            pollCount++
            if (pollCount % 5 == 0) {
                val rect = Rect()
                r.getWindowVisibleDisplayFrame(rect)
                val dm = context.resources.displayMetrics
                val keyboardH = dm.heightPixels - rect.bottom
                Log.d("ChatOverlay", "poll alive count=$pollCount height=${p.height} visibleBottom=${rect.bottom} keyboardH=$keyboardH windowFocus=${r.hasWindowFocus()} inputFocus=${chatInput?.hasFocus()}")
            }
            adjustHeightForKeyboard("periodic")
            if (isShowing) {
                keyboardHandler.postDelayed(this, 400)
            }
        }
    }

    val isShowing: Boolean get() = root != null
    val isMinimized: Boolean get() = bubbleView != null

    private fun adjustHeightForKeyboard(source: String) {
        if (isDragging) return
        val p2 = params
        val r = root
        if (p2 != null && r != null) {
            val rect = Rect()
            r.getWindowVisibleDisplayFrame(rect)
            val dm2 = context.resources.displayMetrics
            val screenH = dm2.heightPixels
            fullHeightPx = computeFullHeightPx(screenH, dm2.density)
            val targetH = computeTargetHeight(rect.bottom, screenH, p2.y, fullHeightPx, dm2.density)
            if (p2.height != targetH) {
                Log.i("ChatOverlay", "$source resizing ${p2.height} -> $targetH (visibleBottom=${rect.bottom} keyboardH=${screenH - rect.bottom})")
                p2.height = targetH
                try { windowManager.updateViewLayout(r, p2) } catch (_: Exception) {}
            }
        }
    }

    fun show() {
        hideBubble()
        if (root != null) return
        val dm = context.resources.displayMetrics
        val screenWidthDp = dm.widthPixels / dm.density
        val widthPx = (minOf(340, (screenWidthDp - 32).toInt()) * dm.density).toInt()
        val heightPx = computeFullHeightPx(dm.heightPixels, dm.density)
        val p = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (16 * dm.density).toInt()
            y = (80 * dm.density).toInt()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        params = p
        fullHeightPx = heightPx
        val layout = buildView(dm.density)
        root = layout
        windowManager.addView(layout, p)
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            adjustHeightForKeyboard("layout")
        }
        keyboardListener = listener
        layout.viewTreeObserver.addOnGlobalLayoutListener(listener)
        keyboardHandler.removeCallbacks(keyboardCheck)
        keyboardHandler.postDelayed(keyboardCheck, 400)
        collectJob = scope.launch {
            ChatManager.messages.collectLatest { list ->
                val rv = recyclerView ?: return@collectLatest
                val atBottom = !rv.canScrollVertically(1)
                adapter?.submit(list)
                if (atBottom && list.isNotEmpty()) {
                    rv.scrollToPosition(list.size - 1)
                }
            }
        }
        statusJob = scope.launch {
            ChatManager.status.collectLatest { s ->
                statusView?.text = s
                statusView?.visibility = if (s.isBlank()) View.GONE else View.VISIBLE
            }
        }
    }

    fun hide() {
        collectJob?.cancel()
        statusJob?.cancel()
        collectJob = null
        statusJob = null
        scopeJob.cancel()
        keyboardHandler.removeCallbacks(keyboardCheck)
        keyboardListener?.let { listener ->
            root?.viewTreeObserver?.removeOnGlobalLayoutListener(listener)
        }
        keyboardListener = null
        root?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        root = null
        params = null
        adapter = null
        recyclerView = null
        statusView = null
        hideBubble()
    }

    fun minimize() {
        collectJob?.cancel()
        statusJob?.cancel()
        collectJob = null
        statusJob = null
        root?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        root = null
        params = null
        adapter = null
        recyclerView = null
        statusView = null
        showBubble()
    }

    private fun showBubble() {
        if (bubbleView != null) return
        val dm = context.resources.displayMetrics
        val density = dm.density
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (16 * density).toInt()
            y = (80 * density).toInt()
        }
        bubbleParams = p
        val bubble = TextView(context).apply {
            text = "Chat"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(density, 16), dp(density, 10), dp(density, 16), dp(density, 10))
            background = roundedBg(Color.parseColor("#FF3B30"), 24f, density)
        }
        bubble.setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f
            private var startParamX = 0
            private var startParamY = 0
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val bp = bubbleParams ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        startParamX = bp.x
                        startParamY = bp.y
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downX).toInt()
                        val dy = (event.rawY - downY).toInt()
                        if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) moved = true
                        if (moved) {
                            bp.x = startParamX - dx
                            bp.y = startParamY + dy
                            try {
                                windowManager.updateViewLayout(bubble, bp)
                            } catch (_: Exception) {
                            }
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) show()
                        return true
                    }
                }
                return false
            }
        })
        bubbleView = bubble
        try {
            windowManager.addView(bubble, p)
        } catch (_: Exception) {
            bubbleView = null
            bubbleParams = null
        }
    }

    private fun hideBubble() {
        bubbleView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        bubbleView = null
        bubbleParams = null
    }

    private fun dp(density: Float, v: Int): Int = (v * density).toInt()

    private fun roundedBg(color: Int, radiusDp: Float, density: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * density
        }

    private fun buildView(density: Float): LinearLayout {
        val rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.argb(235, 18, 18, 18), 16f, density)
            setPadding(dp(density, 10), dp(density, 8), dp(density, 10), dp(density, 10))
            isFocusableInTouchMode = true
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "Live chat"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val close = Button(context).apply {
            text = "✕"
            setTextColor(Color.parseColor("#9A9A9A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = null
            setPadding(dp(density, 8), 0, dp(density, 8), 0)
            setOnClickListener { minimize() }
        }
        header.addView(title)
        header.addView(close)
        rootLayout.addView(header)

        val status = TextView(context).apply {
            setTextColor(Color.parseColor("#9A9A9A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            visibility = View.GONE
            setPadding(0, dp(density, 2), 0, dp(density, 4))
        }
        statusView = status
        rootLayout.addView(status)

        val rv = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context).apply { stackFromEnd = true }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val ad = ChatAdapter()
        rv.adapter = ad
        adapter = ad
        recyclerView = rv
        rootLayout.addView(rv)

        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(density, 8), 0, 0)
        }
        var focusMoveRunnable: Runnable? = null
        var conditionalRestoreRunnable: Runnable? = null
        val input = EditText(context).apply {
            hint = "Chat…"
            setHintTextColor(Color.parseColor("#666666"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = roundedBg(Color.argb(255, 32, 32, 32), 10f, density)
            setPadding(dp(density, 10), dp(density, 8), dp(density, 10), dp(density, 8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setSingleLine(true)
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_UP && !v.hasFocus()) {
                    focusMoveRunnable?.let { v.removeCallbacks(it) }
                    conditionalRestoreRunnable?.let { rootLayout.removeCallbacks(it) }
                    v.requestFocus()
                    v.post {
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                        imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
                false
            }
        }
        val send = Button(context).apply {
            text = "Send"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = roundedBg(Color.parseColor("#FF3B30"), 10f, density)
            setPadding(dp(density, 12), dp(density, 6), dp(density, 12), dp(density, 6))
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.leftMargin = dp(density, 8)
            layoutParams = lp
        }
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        focusMoveRunnable = Runnable {
            input.clearFocus()
            rootLayout.requestFocus()
            Log.i("ChatOverlay", "IME_HIDE_FOCUS_MOVED inputFocus=${input.hasFocus()} rootFocus=${rootLayout.hasFocus()} time=${SystemClock.uptimeMillis()}")
        }
        conditionalRestoreRunnable = Runnable {
            val p2 = params
            val r = root
            if (p2 != null && r != null) {
                val dm = context.resources.displayMetrics
                val screenH = dm.heightPixels
                val rect = Rect()
                r.getWindowVisibleDisplayFrame(rect)
                val keyboardH = screenH - rect.bottom
                if (!shouldRestoreHeight(input.hasFocus(), keyboardH, dm.density)) {
                    if (input.hasFocus()) {
                        Log.i("ChatOverlay", "Conditional restore skipped: input has focus (user typing again)")
                    } else {
                        Log.i("ChatOverlay", "Conditional restore aborted: keyboard is still open (keyboardH=$keyboardH)")
                    }
                    return@Runnable
                }
                val targetH = computeFullHeightPx(screenH, dm.density)
                if (p2.height != targetH) {
                    Log.i("ChatOverlay", "Conditional restore: keyboard closed, resizing ${p2.height} -> $targetH")
                    p2.height = targetH
                    try {
                        windowManager.updateViewLayout(r, p2)
                    } catch (_: Exception) {}
                }
            }
        }
        val sendAndDismissIme = {
            val message = input.text.toString().trim()
            if (message.isNotEmpty()) {
                input.text.clear()
                scope.launch(Dispatchers.IO) {
                    val ok = ChatManager.send(context, message)
                    if (!ok) {
                        scope.launch {
                            Toast.makeText(context, "Message failed to send", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            val token = input.windowToken
            if (token == null) {
                Log.w("ChatOverlay", "IME hide skipped: EditText has no window token")
            } else {
                val focusedBeforeHide = input.hasFocus()
                val windowFocused = rootLayout.hasWindowFocus()
                Log.i("ChatOverlay", "IME_HIDE_BEGIN inputFocus=$focusedBeforeHide windowFocus=$windowFocused token=${token.hashCode()} textLength=${input.text.length}")
                val requested = imm.hideSoftInputFromWindow(token, 0)
                Log.i("ChatOverlay", "IME_HIDE_REQUEST_RETURNED result=$requested inputFocus=${input.hasFocus()} windowFocus=${rootLayout.hasWindowFocus()}")
                focusMoveRunnable?.let { input.removeCallbacks(it) }
                conditionalRestoreRunnable?.let { rootLayout.removeCallbacks(it) }
                focusMoveRunnable?.let { input.postDelayed(it, 120) }
                conditionalRestoreRunnable?.let { rootLayout.postDelayed(it, 350) }
            }
        }
        send.setOnClickListener { sendAndDismissIme() }
        input.setOnEditorActionListener { _, actionId, event ->
            val isEnter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_NULL || isEnter) {
                sendAndDismissIme()
                true
            } else {
                false
            }
        }
        inputRow.addView(input)
        inputRow.addView(send)
        rootLayout.addView(inputRow)
        chatInput = input
        input.onFocusChangeListener = View.OnFocusChangeListener { _, hasFocus ->
            Log.i("ChatOverlay", "INPUT_FOCUS hasFocus=$hasFocus windowFocus=${rootLayout.hasWindowFocus()} time=${SystemClock.uptimeMillis()}")
        }
        rootLayout.onFocusChangeListener = View.OnFocusChangeListener { _, hasFocus ->
            Log.i("ChatOverlay", "ROOT_FOCUS hasFocus=$hasFocus inputFocus=${input.hasFocus()} time=${SystemClock.uptimeMillis()}")
        }
        rootLayout.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
            Log.i("ChatOverlay", "WINDOW_FOCUS hasFocus=$hasFocus inputFocus=${input.hasFocus()} time=${SystemClock.uptimeMillis()}")
        }

        header.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0f
            private var startY = 0f
            private var startParamX = 0
            private var startParamY = 0

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val p = params ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = event.rawX
                        startY = event.rawY
                        startParamX = p.x
                        startParamY = p.y
                        isDragging = true
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val (newX, newY) = computeDragPosition(
                            startParamX, startParamY, startX, startY, event.rawX, event.rawY
                        )
                        p.x = newX
                        p.y = newY
                        try {
                            windowManager.updateViewLayout(root, p)
                        } catch (_: Exception) {
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isDragging = false
                        adjustHeightForKeyboard("drag-end")
                        return true
                    }
                }
                return false
            }
        })

        return rootLayout
    }

}

private class ChatAdapter : RecyclerView.Adapter<ChatAdapter.VH>() {
    private var items: List<ChatManager.ChatMessage> = emptyList()

    fun submit(list: List<ChatManager.ChatMessage>) {
        val oldSize = items.size
        items = list
        if (list.size > oldSize) {
            notifyItemRangeInserted(oldSize, list.size - oldSize)
        } else {
            notifyDataSetChanged()
        }
    }

    class VH(val layout: LinearLayout, val author: TextView, val body: TextView) :
        RecyclerView.ViewHolder(layout)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val density = ctx.resources.displayMetrics.density
        val layout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
        }
        val author = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val body = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.parseColor("#F5F5F5"))
        }
        layout.addView(author)
        layout.addView(body)
        return VH(layout, author, body)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val m = items[position]
        holder.author.text = m.author
        holder.author.setTextColor(
            when {
                m.isOwner -> Color.parseColor("#FF3B30")
                m.isModerator -> Color.parseColor("#5B9BD5")
                else -> Color.parseColor("#9A9A9A")
            }
        )
        holder.body.text = m.text
    }

    override fun getItemCount(): Int = items.size
}
