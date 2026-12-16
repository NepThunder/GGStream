package com.ggstream

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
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
import android.widget.EditText
import android.widget.ImageButton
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
    private var watchingView: TextView? = null
    private var collectJob: Job? = null
    private var statusJob: Job? = null
    private var viewerJob: Job? = null
    private var opacityJob: Job? = null
    private var panelBg: GradientDrawable? = null
    private var bubbleBg: GradientDrawable? = null
    private val scopeJob = Job()
    private val scope = CoroutineScope(Dispatchers.Main + scopeJob)
    private var bubbleView: LinearLayout? = null
    private var bubbleText: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var fullHeightPx = 0
    private var chatInput: EditText? = null
    private var isDragging = false
    private var restY = 0
    private var keyboardListener: ViewTreeObserver.OnGlobalLayoutListener? = null

    val isShowing: Boolean get() = root != null
    val isMinimized: Boolean get() = bubbleView != null
    val isVisible: Boolean get() = root != null || bubbleView != null

    private fun adjustPositionForKeyboard(source: String) {
        if (isDragging) return
        val p2 = params
        val r = root
        if (p2 != null && r != null) {
            val rect = Rect()
            r.getWindowVisibleDisplayFrame(rect)
            val dm2 = context.resources.displayMetrics
            val screenH = dm2.heightPixels
            val keyboardH = screenH - rect.bottom
            var changed = false
            if (keyboardH <= (100 * dm2.density).toInt()) {
                val newFullH = computeFullHeightPx(screenH, dm2.density)
                if (newFullH != p2.height) {
                    fullHeightPx = newFullH
                    Log.i("ChatOverlay", "$source rotation height ${p2.height} -> $newFullH")
                    p2.height = newFullH
                    changed = true
                }
            }
            val targetY = computePanY(rect.bottom, screenH, p2.height, restY, p2.y, dm2.density, chatInput?.hasFocus() == true)
            if (p2.y != targetY) {
                Log.i("ChatOverlay", "$source panning y ${p2.y} -> $targetY (visibleBottom=${rect.bottom} keyboardH=$keyboardH height=${p2.height})")
                p2.y = targetY
                changed = true
            }
            if (changed) {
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
        restY = p.y
        val layout = buildView(dm.density)
        root = layout
        windowManager.addView(layout, p)
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            adjustPositionForKeyboard("layout")
        }
        keyboardListener = listener
        layout.viewTreeObserver.addOnGlobalLayoutListener(listener)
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
        viewerJob = scope.launch {
            ChatManager.viewerCount.collectLatest { count ->
                watchingView?.text = watchingLabel(count)
            }
        }
        opacityJob = scope.launch {
            ChatManager.chatOpacity.collectLatest { percent ->
                panelBg?.alpha = percent * 255 / 100
            }
        }
    }

    fun hide() {
        cancelPanelJobs()
        scopeJob.cancel()
        removePanel()
        hideBubble()
    }

    // Hide panel and bubble without ending the overlay, so the
    // notification Show chat button can bring it back. Chat polling
    // keeps running in ChatManager either way.
    fun hideUi() {
        cancelPanelJobs()
        removePanel()
        hideBubble()
    }

    fun minimize() {
        cancelPanelJobs()
        removePanel()
        showBubble()
    }

    private fun cancelPanelJobs() {
        collectJob?.cancel()
        statusJob?.cancel()
        viewerJob?.cancel()
        opacityJob?.cancel()
        collectJob = null
        statusJob = null
        viewerJob = null
        opacityJob = null
    }

    private fun removePanel() {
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
        watchingView = null
        panelBg = null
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
        val label = TextView(context).apply {
            text = bubbleLabel(ChatManager.viewerCount.value)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
        }
        bubbleText = label
        val bubble = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(density, 12), dp(density, 8), dp(density, 14), dp(density, 8))
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                alpha = bubbleAlpha(ChatManager.chatOpacity.value)
                cornerRadius = 24f * density
                setStroke(dp(density, 1), Color.argb(56, 255, 255, 255))
            }.also { bubbleBg = it }
            addView(liveDot(density, 7))
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.leftMargin = dp(density, 7)
            addView(label, lp)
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
            bubbleText = null
            bubbleParams = null
            return
        }
        viewerJob = scope.launch {
            ChatManager.viewerCount.collectLatest { count ->
                bubbleText?.text = bubbleLabel(count)
            }
        }
        opacityJob = scope.launch {
            ChatManager.chatOpacity.collectLatest { percent ->
                bubbleBg?.alpha = bubbleAlpha(percent)
            }
        }
    }

    // The bubble sits a little more opaque than the panel so the
    // count stays easy to spot over bright gameplay.
    private fun bubbleAlpha(percent: Int): Int =
        minOf(100, percent + 10) * 255 / 100

    private fun formatCount(count: Int): String =
        if (count >= 10000) "${count / 1000}K" else count.toString()

    private fun bubbleLabel(count: Int?): String =
        if (count == null) "Chat" else formatCount(count)

    private fun watchingLabel(count: Int?): String =
        if (count == null) "Live" else "${formatCount(count)} watching"

    private fun liveDot(density: Float, sizeDp: Int): View = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#FF3B30"))
        }
        layoutParams = LinearLayout.LayoutParams(dp(density, sizeDp), dp(density, sizeDp))
    }

    private fun hideBubble() {
        viewerJob?.cancel()
        viewerJob = null
        opacityJob?.cancel()
        opacityJob = null
        bubbleBg = null
        bubbleView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        bubbleView = null
        bubbleText = null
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
            background = roundedBg(Color.BLACK, 12f, density).also {
                it.alpha = ChatManager.chatOpacity.value * 255 / 100
                panelBg = it
            }
            setPadding(dp(density, 10), dp(density, 8), dp(density, 10), dp(density, 8))
            isFocusableInTouchMode = true
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val watching = TextView(context).apply {
            text = watchingLabel(ChatManager.viewerCount.value)
            setTextColor(Color.parseColor("#E5E5E5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setShadowLayer(3f, 0f, 1f, Color.argb(230, 0, 0, 0))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        watchingView = watching
        val watchingLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        watchingLp.leftMargin = dp(density, 6)
        watching.layoutParams = watchingLp
        val minimize = android.widget.ImageView(context).apply {
            setImageResource(R.drawable.ic_chevron_down)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(41, 255, 255, 255))
                setStroke(dp(density, 1), Color.argb(89, 255, 255, 255))
            }
            setPadding(dp(density, 8), dp(density, 8), dp(density, 8), dp(density, 8))
            layoutParams = LinearLayout.LayoutParams(dp(density, 34), dp(density, 34))
            contentDescription = "Minimize chat"
            setOnClickListener { minimize() }
        }
        header.addView(liveDot(density, 7))
        header.addView(watching)
        header.addView(minimize)
        rootLayout.addView(header)

        val status = TextView(context).apply {
            setTextColor(Color.parseColor("#BDBDBD"))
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

        val divider = View(context).apply {
            setBackgroundColor(Color.argb(46, 255, 255, 255))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(density, 1)
            ).apply { topMargin = dp(density, 6) }
        }
        rootLayout.addView(divider)

        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(density, 4), 0, 0)
        }
        var focusMoveRunnable: Runnable? = null
        val input = EditText(context).apply {
            hint = "Chat…"
            setHintTextColor(Color.parseColor("#BDBDBD"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            inputType = InputType.TYPE_CLASS_TEXT
            background = null
            setPadding(0, dp(density, 6), dp(density, 8), dp(density, 6))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setSingleLine(true)
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_UP && !v.hasFocus()) {
                    focusMoveRunnable?.let { v.removeCallbacks(it) }
                    v.requestFocus()
                    v.post {
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                        imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
                false
            }
        }
        val send = ImageButton(context).apply {
            setImageResource(R.drawable.ic_send)
            background = null
            setPadding(dp(density, 8), dp(density, 6), dp(density, 2), dp(density, 6))
            contentDescription = "Send"
        }
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        focusMoveRunnable = Runnable {
            input.clearFocus()
            rootLayout.requestFocus()
            Log.i("ChatOverlay", "IME_HIDE_FOCUS_MOVED inputFocus=${input.hasFocus()} rootFocus=${rootLayout.hasFocus()} time=${SystemClock.uptimeMillis()}")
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
                focusMoveRunnable?.let { input.postDelayed(it, 120) }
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
                        restY = newY
                        try {
                            windowManager.updateViewLayout(root, p)
                        } catch (_: Exception) {
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isDragging = false
                        adjustPositionForKeyboard("drag-end")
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

    class VH(val line: TextView) : RecyclerView.ViewHolder(line)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val density = ctx.resources.displayMetrics.density
        val line = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.WHITE)
            setLineSpacing(0f, 1.15f)
            setShadowLayer(3f, 0f, 1f, Color.argb(230, 0, 0, 0))
            setPadding(0, (2 * density).toInt(), 0, (2 * density).toInt())
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        return VH(line)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val m = items[position]
        val nameColor = when {
            m.isOwner -> Color.parseColor("#FF6B61")
            m.isModerator -> Color.parseColor("#60A5FA")
            else -> NAME_COLORS[Math.floorMod(m.author.hashCode(), NAME_COLORS.size)]
        }
        val text = SpannableStringBuilder()
        text.append(m.author)
        text.setSpan(
            ForegroundColorSpan(nameColor), 0, m.author.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        text.setSpan(
            StyleSpan(Typeface.BOLD), 0, m.author.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        text.append(": ").append(m.text)
        holder.line.text = text
    }

    override fun getItemCount(): Int = items.size

    companion object {
        private val NAME_COLORS = listOf(
            "#C084FC", "#4ADE80", "#F472B6", "#FACC15", "#FB923C",
            "#2DD4BF", "#F87171", "#A3E635", "#38BDF8", "#E879F9"
        ).map { Color.parseColor(it) }
    }
}
