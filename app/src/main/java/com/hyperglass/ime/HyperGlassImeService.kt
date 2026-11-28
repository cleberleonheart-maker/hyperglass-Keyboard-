package com.hyperglass.ime

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.inputmethodservice.Keyboard
import android.inputmethodservice.KeyboardView
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.Surface
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class HyperGlassImeService : InputMethodService(), KeyboardView.OnKeyboardActionListener {

    private enum class ShiftState { OFF, ON, LOCK }
    private enum class PanelState { NONE, EMOJI, CLIPBOARD }

    private data class Palette(
        val dark: Boolean,
        val top: Int,
        val bottom: Int,
        val stroke: Int,
        val background: Int
    )

    private lateinit var prefs: SharedPreferences
    private lateinit var suggestionEngine: SuggestionEngine

    private var rootView: LinearLayout? = null
    private var wrapperView: FrameLayout? = null
    private var keyboardView: GlassKeyboardView? = null
    private var panelContainer: FrameLayout? = null
    private val suggestionViews = arrayOfNulls<TextView>(3)
    private val toolbarViews = mutableListOf<TextView>()
    private var currentKeyboard: Keyboard? = null
    private var currentKeyboardRes: Int = R.xml.keyboard_qwerty

    private var shift = ShiftState.OFF
    private var symbolsPage = 0
    private var panel = PanelState.NONE
    private var darkTheme = false
    private lateinit var palette: Palette
    private var enterLabel = "Enter"
    private var termuxActive = false
    private var reshowAttempts = 0
    private val handler = Handler(Looper.getMainLooper())
    private val reshowTermux = object : Runnable {
        override fun run() {
            if (!termuxActive) return
            if (isInputViewShown) {
                reshowAttempts = 0
                return
            }
            if (reshowAttempts < 3) {
                reshowAttempts++
                showWindow(true)
                handler.postDelayed(this, 300L)
            } else {
                reshowAttempts = 0
            }
        }
    }

    private val clipHistory = LinkedHashSet<String>()
    private val clipboard: ClipboardManager by lazy { getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PrefKeys.LANDSCAPE_HEIGHT || key == PrefKeys.KEY_HEIGHT) {
            refreshKeyboardSize()
        }
    }

    override fun onCreate() {
        prefs = glassPrefs()
        applyTheme()
        setTheme(if (darkTheme) R.style.GlassImeTheme_Dark else R.style.GlassImeTheme_Light)
        super.onCreate()
        suggestionEngine = SuggestionEngine(this)
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        prefs.getStringSet(PrefKeys.CLIPS, emptySet())?.let { clipHistory.addAll(it.take(12)) }
    }

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onDestroy()
    }

    private fun refreshKeyboardSize() {
        setKeyboard(currentKeyboardRes)
        window?.window?.let(::applyWindowLayout)
    }

    override fun onCreateInputView(): View {
        val view = LayoutInflater.from(this).inflate(R.layout.input_view, null) as LinearLayout
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        view.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        rootView = view
        keyboardView = view.findViewById(R.id.keyboardView)
        panelContainer = view.findViewById(R.id.panelContainer)

        suggestionViews[0] = view.findViewById(R.id.suggestion1)
        suggestionViews[1] = view.findViewById(R.id.suggestion2)
        suggestionViews[2] = view.findViewById(R.id.suggestion3)

        suggestionViews.forEach { textView ->
            textView?.setOnClickListener {
                val word = textView.text.toString()
                if (word.isNotBlank()) {
                    currentInputConnection?.deleteSurroundingText(word.length, 0)
                    currentInputConnection?.commitText("$word ", 1)
                    suggestionEngine.learn(word)
                    updateSuggestions()
                }
            }
            textView?.isFocusable = false
        }

        val emojiButton = view.findViewById<TextView>(R.id.btnEmoji)
        val clipboardButton = view.findViewById<TextView>(R.id.btnClipboard)
        val settingsButton = view.findViewById<TextView>(R.id.btnSettings)
        val themeButton = view.findViewById<TextView>(R.id.btnTheme)
        val oneHandButton = view.findViewById<TextView>(R.id.btnOneHand)
        val translateButton = view.findViewById<TextView>(R.id.btnTranslate)

        toolbarViews.clear()
        toolbarViews.addAll(listOf(emojiButton, clipboardButton, settingsButton, themeButton, oneHandButton, translateButton))
        emojiButton.setOnClickListener { togglePanel(PanelState.EMOJI) }
        clipboardButton.setOnClickListener { togglePanel(PanelState.CLIPBOARD) }
        settingsButton.setOnClickListener { openSettings() }
        themeButton.setOnClickListener { cycleTheme() }
        oneHandButton.setOnClickListener { cycleOneHand() }
        translateButton.setOnClickListener { openTranslator() }

        keyboardView?.let {
            it.setOnKeyboardActionListener(this)
            it.isPreviewEnabled = prefs.getBoolean(PrefKeys.KEY_PREVIEW, false)
            it.setTextColor(if (darkTheme) Color.WHITE else 0xFF1B2733.toInt())
            it.setPalette(darkTheme, palette.top, palette.bottom, palette.stroke)
        }

        applyWindowBackground()
        applyLandscapeLayout()
        switchToLetters()
        applyNavigationBarInsets()
        applyOneHand()
        val wrapper = FrameLayout(this)
        wrapperView = wrapper
        wrapper.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        wrapper.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        return wrapper
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigureWindow(win: Window?, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly)
        win?.let(::applyWindowLayout)
    }

    private fun applyWindowLayout(win: Window) {
        val lp = win.attributes
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT
        lp.height = if (isLandscape()) {
            (resources.displayMetrics.heightPixels * landscapeHeightRatio()).toInt()
        } else {
            ViewGroup.LayoutParams.WRAP_CONTENT
        }
        lp.gravity = Gravity.BOTTOM
        lp.y = 0
        win.attributes = lp
        win.setGravity(Gravity.BOTTOM)
    }

    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        val wrapper = wrapperView ?: return
        val content = rootView ?: return
        val visibleHeight = content.height
        if (visibleHeight > 0 && wrapper.height > visibleHeight) {
            val top = wrapper.height - visibleHeight
            outInsets.contentTopInsets = top
            outInsets.visibleTopInsets = top
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        handler.removeCallbacks(reshowTermux)
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        if (termuxActive) scheduleTermuxReshow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateFullscreenMode()
        applyLandscapeLayout()
        setKeyboard(currentKeyboardRes)
        applyNavigationBarInsets()
        applyOneHand()
        if (termuxActive) scheduleTermuxReshow(250L)
    }

    private fun scheduleTermuxReshow(delay: Long = 150L) {
        handler.removeCallbacks(reshowTermux)
        reshowAttempts = 0
        handler.postDelayed(reshowTermux, delay)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        panel = PanelState.NONE
        panelContainer?.removeAllViews()
        panelContainer?.visibility = View.GONE
        keyboardView?.visibility = View.VISIBLE
        keyboardView?.isPreviewEnabled = prefs.getBoolean(PrefKeys.KEY_PREVIEW, false)
        symbolsPage = 0

        val editorInfo = info ?: EditorInfo()
        termuxActive = editorInfo.packageName == "com.termux"
        enterLabel = when (editorInfo.imeOptions and ACTION_MASK) {
            EditorInfo.IME_ACTION_SEARCH -> resources.getString(R.string.action_search)
            EditorInfo.IME_ACTION_SEND -> resources.getString(R.string.action_send)
            EditorInfo.IME_ACTION_GO -> resources.getString(R.string.action_go)
            EditorInfo.IME_ACTION_NEXT -> resources.getString(R.string.action_next)
            EditorInfo.IME_ACTION_DONE -> resources.getString(R.string.action_done)
            else -> resources.getString(R.string.action_enter)
        }

        when (editorInfo.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> setKeyboard(R.xml.keyboard_numbers)
            InputType.TYPE_CLASS_PHONE -> setKeyboard(R.xml.keyboard_numeric)
            else -> switchToLetters()
        }
        applyEnterLabel()

        if (editorInfo.packageName != "com.termux") {
            if (prefs.getBoolean(PrefKeys.AUTO_CAP, true)) {
                val before = currentInputConnection?.getTextBeforeCursor(3, 0)?.toString().orEmpty()
                if (before.isEmpty() || before.endsWith(". ") || before.endsWith("! ") || before.endsWith("? ")) {
                    shift = ShiftState.ON
                    switchToLetters()
                }
            }
            updateSuggestions()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        hidePanel()
        super.onFinishInputView(finishingInput)
    }

    override fun onKey(primaryCode: Int, keyCodes: IntArray?) {
        Log.d(TAG, "onKey: $primaryCode")
        val connection = currentInputConnection ?: return
        when (primaryCode) {
            Keyboard.KEYCODE_DELETE -> {
                Log.d(TAG, "delete pressed")
                if (connection.getSelectedText(0).isNullOrEmpty()) {
                    connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                    connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                } else {
                    connection.commitText("", 0)
                }
                updateSuggestions()
            }

            Keyboard.KEYCODE_SHIFT -> toggleShift()

            Keyboard.KEYCODE_MODE_CHANGE -> {
                symbolsPage = 0
                switchToLetters()
            }

            KEYCODE_NUMBERS -> {
                symbolsPage = 0
                setKeyboard(R.xml.keyboard_numbers)
            }

            KEYCODE_SYMBOLS -> {
                symbolsPage = 1
                setKeyboard(R.xml.keyboard_symbols)
            }

            KEYCODE_NEXT_SYMBOLS -> {
                val target = if (symbolsPage == 1) R.xml.keyboard_symbols2 else R.xml.keyboard_symbols
                symbolsPage = if (symbolsPage == 1) 2 else 1
                setKeyboard(target)
            }

            KEYCODE_ENTER -> {
                val action = currentInputEditorInfo?.imeOptions?.and(ACTION_MASK)
                    ?: EditorInfo.IME_ACTION_UNSPECIFIED
                if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    connection.performEditorAction(action)
                } else {
                    connection.commitText("\n", 1)
                }
                updateSuggestions()
            }

            KEYCODE_SPACE -> {
                connection.commitText(" ", 1)
                updateSuggestions()
            }

            KEYCODE_EMOJI -> togglePanel(PanelState.EMOJI)
            KEYCODE_CLIPBOARD -> togglePanel(PanelState.CLIPBOARD)
            KEYCODE_SETTINGS -> openSettings()
            KEYCODE_THEME -> cycleTheme()
            KEYCODE_ONE_HAND -> cycleOneHand()

            else -> {
                val character = primaryCode.toChar().toString()
                val text = if (shift != ShiftState.OFF) character.uppercase() else character
                connection.commitText(text, 1)
                if (shift == ShiftState.ON) {
                    shift = ShiftState.OFF
                    switchToLetters()
                }
                updateSuggestions()
            }
        }
    }

    override fun onPress(primaryCode: Int) {
        playClickSound()
        vibrate()
    }

    override fun onRelease(primaryCode: Int) = Unit

    override fun swipeLeft() = Unit

    override fun swipeRight() = Unit

    override fun swipeUp() = Unit

    override fun swipeDown() = Unit

    override fun onText(text: CharSequence?) {
        text?.let { currentInputConnection?.commitText(it, 1) }
    }

    private fun setKeyboard(resourceId: Int) {
        currentKeyboardRes = resourceId
        val keyboard = Keyboard(this, resourceId)
        scaleKeyboard(keyboard)
        currentKeyboard = keyboard
        keyboardView?.keyboard = keyboard
        applyKeyboardHeight()
        applyEnterLabel()
        applyShiftVisual()
    }

    private fun scaleKeyboard(keyboard: Keyboard) {
        val keyboardHeight = keyboard.keys.maxOf { it.y + it.height }.toFloat()
        val factor = if (isLandscape()) {
            val toolbarHeight = 36f * resources.displayMetrics.density
            val targetHeight = resources.displayMetrics.heightPixels * landscapeHeightRatio() - toolbarHeight
            targetHeight / keyboardHeight
        } else {
            keyHeightFactor()
        }

        val rows = mutableListOf<MutableList<Keyboard.Key>>()
        var lastY = -1
        for (key in keyboard.keys) {
            if (key.y != lastY) {
                rows.add(mutableListOf())
                lastY = key.y
            }
            rows.last().add(key)
        }
        if (rows.isEmpty()) return

        val originalY = rows.map { it.first().y }
        for ((index, row) in rows.withIndex()) {
            val y = (originalY[index] * factor).toInt()
            for (key in row) {
                key.height = (key.height * factor).toInt()
                key.y = y
            }
        }
    }

    private fun switchToLetters() {
        val numberRow = prefs.getBoolean(PrefKeys.NUMBER_ROW, false)
        val resourceId = when {
            shift == ShiftState.OFF && numberRow -> R.xml.keyboard_qwerty_numbers
            shift == ShiftState.OFF -> R.xml.keyboard_qwerty
            numberRow -> R.xml.keyboard_qwerty_upper_numbers
            else -> R.xml.keyboard_qwerty_upper
        }
        setKeyboard(resourceId)
    }

    private fun toggleShift() {
        shift = when (shift) {
            ShiftState.OFF -> ShiftState.ON
            ShiftState.ON -> ShiftState.LOCK
            ShiftState.LOCK -> ShiftState.OFF
        }
        switchToLetters()
    }

    private fun applyShiftVisual() {
        for (key in currentKeyboard?.keys.orEmpty()) {
            if (key.codes.firstOrNull() == Keyboard.KEYCODE_SHIFT) {
                key.label = when (shift) {
                    ShiftState.OFF -> "⇧"
                    ShiftState.ON -> "↑"
                    ShiftState.LOCK -> "⇪"
                }
            }
        }
        keyboardView?.invalidateAllKeys()
    }

    private fun applyEnterLabel() {
        for (key in currentKeyboard?.keys.orEmpty()) {
            if (key.codes.firstOrNull() == KEYCODE_ENTER) key.label = enterLabel
        }
        keyboardView?.invalidateAllKeys()
    }

    private fun updateSuggestions() {
        if (!prefs.getBoolean(PrefKeys.SUGGESTIONS, true)) {
            suggestionViews.forEach { it?.visibility = View.INVISIBLE }
            return
        }

        val before = currentInputConnection?.getTextBeforeCursor(60, 0)?.toString().orEmpty()
        val word = before.takeLastWhile { it.isLetterOrDigit() || it == '\'' }
        val words = suggestionEngine.suggest(word)

        suggestionViews.forEachIndexed { index, textView ->
            if (index < words.size) {
                textView?.text = words[index]
                textView?.visibility = View.VISIBLE
            } else {
                textView?.visibility = View.INVISIBLE
            }
        }
    }

    private fun togglePanel(target: PanelState) {
        if (panel == target) {
            hidePanel()
            return
        }
        panel = target
        keyboardView?.visibility = View.GONE
        panelContainer?.visibility = View.VISIBLE
        panelContainer?.removeAllViews()

        val view = if (target == PanelState.EMOJI) buildEmojiPanel() else buildClipboardPanel()
        panelContainer?.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun hidePanel() {
        panel = PanelState.NONE
        panelContainer?.removeAllViews()
        panelContainer?.visibility = View.GONE
        keyboardView?.visibility = View.VISIBLE
    }

    private fun buildEmojiPanel(): View {
        val view = LayoutInflater.from(this).inflate(R.layout.view_emoji_panel, panelContainer, false)
        val categories = view.findViewById<LinearLayout>(R.id.emojiCategories)
        val grid = view.findViewById<GridView>(R.id.emojiGrid)

        val arrays = intArrayOf(
            R.array.emoji_smileys,
            R.array.emoji_people,
            R.array.emoji_gestures,
            R.array.emoji_hearts,
            R.array.emoji_animals,
            R.array.emoji_food,
            R.array.emoji_objects,
            R.array.emoji_flags
        )
        val labels = resources.getStringArray(R.array.emoji_category_labels)

        fun select(index: Int) {
            grid.adapter = EmojiAdapter(resources.getStringArray(arrays[index]).toList())
            for (i in 0 until categories.childCount) {
                (categories.getChildAt(i) as TextView).alpha = if (i == index) 1f else 0.5f
            }
        }

        for (index in labels.indices) {
            val chip = TextView(this).apply {
                text = labels[index]
                textSize = 14f
                setTextColor(if (darkTheme) Color.WHITE else 0xFF1B2733.toInt())
                setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                setOnClickListener { select(index) }
            }
            categories.addView(chip)
        }
        select(0)
        return view
    }

    private fun buildClipboardPanel(): View {
        captureClipboard()
        val view = LayoutInflater.from(this).inflate(R.layout.view_clipboard_panel, panelContainer, false)
        val list = view.findViewById<ListView>(R.id.clipboardList)
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, clipHistory.toList())
        list.adapter = adapter
        list.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            currentInputConnection?.commitText(adapter.getItem(position).orEmpty(), 1)
            hidePanel()
        }
        view.findViewById<View>(R.id.clearClips).setOnClickListener {
            clipHistory.clear()
            saveClips()
            adapter.clear()
            adapter.notifyDataSetChanged()
        }
        return view
    }

    private fun captureClipboard() {
        if (!prefs.getBoolean(PrefKeys.CLIPBOARD, true)) return
        val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty() || text.length > 500) return
        clipHistory.add(text)
        while (clipHistory.size > 12) clipHistory.remove(clipHistory.first())
        saveClips()
    }

    private fun saveClips() {
        prefs.edit().putStringSet(PrefKeys.CLIPS, clipHistory).apply()
    }

    private inner class EmojiAdapter(private val items: List<String>) : BaseAdapter() {

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): String = items[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = (convertView as? TextView) ?: TextView(this@HyperGlassImeService).apply {
                textSize = 26f
                gravity = Gravity.CENTER
                setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            }
            view.text = items[position]
            view.setOnClickListener { currentInputConnection?.commitText(items[position], 1) }
            return view
        }
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openTranslator() {
        val connection = currentInputConnection ?: return
        val selected = connection.getSelectedText(0)?.toString().orEmpty()
        val before = connection.getTextBeforeCursor(200, 0)?.toString().orEmpty()
        val currentWord = before.takeLastWhile { it.isLetterOrDigit() || it == '\'' }.trim('\'')
        val text = selected.ifBlank { currentWord }.trim()
        val target = if (prefs.getString(PrefKeys.LANGUAGE, "pt") == "en") "pt" else "en"
        val query = if (text.isBlank()) "" else "&text=${Uri.encode(text)}"
        val url = "https://translate.google.com/?sl=auto&tl=$target$query"
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }

    private fun cycleTheme() {
        val themes = resources.getStringArray(R.array.theme_values)
        val index = themes.indexOf(prefs.getString(PrefKeys.THEME, "system") ?: "system")
        val next = themes[(if (index < 0) 0 else index + 1) % themes.size]
        prefs.edit().putString(PrefKeys.THEME, next).apply()
        applyTheme()
        keyboardView?.setPalette(darkTheme, palette.top, palette.bottom, palette.stroke)
        keyboardView?.setTextColor(if (darkTheme) Color.WHITE else 0xFF1B2733.toInt())
        applyWindowBackground()
    }

    private fun cycleOneHand() {
        val current = prefs.getString(PrefKeys.ONE_HAND, "off") ?: "off"
        val next = when (current) {
            "off" -> "left"
            "left" -> "right"
            else -> "off"
        }
        prefs.edit().putString(PrefKeys.ONE_HAND, next).apply()
        applyOneHand()
    }

    private fun applyTheme() {
        palette = paletteFor(prefs.getString(PrefKeys.THEME, "system") ?: "system")
        darkTheme = palette.dark
    }

    private fun paletteFor(theme: String): Palette {
        val light = Palette(
            false, 0x66B7D7FF.toInt(), 0x3A8FB6F2.toInt(), 0x88FFFFFF.toInt(),
            R.drawable.ime_background_light
        )
        val dark = Palette(
            true, 0x4A6FA8FF.toInt(), 0x2E4E86E6.toInt(), 0x55B9D6FF.toInt(),
            R.drawable.ime_background_dark
        )
        return when (theme) {
            "light" -> light
            "dark" -> dark
            "ocean" -> Palette(true, 0x3A8FD0FF.toInt(), 0x1A5FA8EE.toInt(), 0x66D0FFFF.toInt(), R.drawable.ime_background_dark)
            "violet" -> Palette(true, 0x7A5AD8FF.toInt(), 0x4A2E9EE6.toInt(), 0xB59BFFFF.toInt(), R.drawable.ime_background_dark)
            "emerald" -> Palette(true, 0x2FA88BFF.toInt(), 0x146B5AE6.toInt(), 0x7BE0C6FF.toInt(), R.drawable.ime_background_dark)
            "sunset" -> Palette(true, 0xD8814AFF.toInt(), 0xA24A2EE6.toInt(), 0xFFC19BFF.toInt(), R.drawable.ime_background_dark)
            else -> if ((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) dark else light
        }
    }

    private fun applyWindowBackground() {
        rootView?.setBackgroundResource(palette.background)

        val textColor = if (darkTheme) Color.WHITE else 0xFF1B2733.toInt()
        suggestionViews.forEach { it?.setTextColor(textColor) }
        toolbarViews.forEach { it.setTextColor(textColor) }
    }

    private fun isLandscape(): Boolean {
        val rotation = (getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
            ?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        return rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    }

    private fun applyLandscapeLayout() {
        val topBar = rootView?.findViewById<View>(R.id.topBar) ?: return
        val landscape = isLandscape()
        topBar.visibility = View.VISIBLE
        topBar.layoutParams.height = (
            (if (landscape) 36f else 46f) * resources.displayMetrics.density
            ).toInt()
        suggestionViews.forEach { it?.visibility = if (landscape) View.GONE else View.VISIBLE }
        toolbarViews.forEach {
            it.visibility = if (landscape && it.id != R.id.btnTranslate) View.GONE else View.VISIBLE
        }
    }

    private fun applyKeyboardHeight() {
        val view = keyboardView ?: return
        val height = currentKeyboard?.keys?.maxOf { it.y + it.height }
            ?: (4 * 54f * resources.displayMetrics.density).toInt()
        val params = view.layoutParams
        params.height = height
        view.layoutParams = params
        panelContainer?.let { panel ->
            val panelParams = panel.layoutParams
            panelParams.height = height
            panel.layoutParams = panelParams
        }
    }

    private fun applyNavigationBarInsets() {
        val view = rootView ?: return
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bottom = if (isLandscape()) 0 else insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bottom)
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }

    private fun landscapeHeightRatio(): Float =
        (prefs.getString(PrefKeys.LANDSCAPE_HEIGHT, "48")?.toFloatOrNull() ?: 48f) / 100f

    private fun keyHeightFactor(): Float = when (prefs.getString(PrefKeys.KEY_HEIGHT, "54")) {
        "48" -> 48f / 54f
        "62" -> 62f / 54f
        else -> 1f
    }

    private fun applyOneHand() {
        val view = rootView ?: return
        view.post {
            val mode = prefs.getString(PrefKeys.ONE_HAND, "off") ?: "off"
            val params = view.layoutParams
            if (params is FrameLayout.LayoutParams) {
                if (mode == "off") {
                    params.width = ViewGroup.LayoutParams.MATCH_PARENT
                    params.gravity = Gravity.BOTTOM
                } else {
                    params.width = (resources.displayMetrics.widthPixels * 0.88f).toInt()
                    params.gravity = Gravity.BOTTOM or if (mode == "left") Gravity.START else Gravity.END
                }
                view.layoutParams = params
            } else {
                params.width = if (mode == "off") {
                    ViewGroup.LayoutParams.MATCH_PARENT
                } else {
                    (resources.displayMetrics.widthPixels * 0.88f).toInt()
                }
                view.layoutParams = params
            }
        }
    }

    private fun playClickSound() {
        if (!prefs.getBoolean(PrefKeys.SOUND, true)) return
        val manager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        @Suppress("DEPRECATION")
        manager?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, -1f)
    }

    private fun vibrate() {
        if (!prefs.getBoolean(PrefKeys.VIBRATE, true)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(VibratorManager::class.java)
            manager?.defaultVibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            return
        }
        val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(12, 45))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(12)
        }
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val TAG = "HyperGlassIme"
        const val ACTION_MASK = 0xff
        const val KEYCODE_EMOJI = -10
        const val KEYCODE_CLIPBOARD = -11
        const val KEYCODE_SETTINGS = -12
        const val KEYCODE_THEME = -13
        const val KEYCODE_ONE_HAND = -14
        const val KEYCODE_NEXT_SYMBOLS = -15
        const val KEYCODE_NUMBERS = -16
        const val KEYCODE_SYMBOLS = -17
        const val KEYCODE_SPACE = 32
        const val KEYCODE_ENTER = -9
    }
}
