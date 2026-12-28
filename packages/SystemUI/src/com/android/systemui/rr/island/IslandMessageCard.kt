/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.island

import com.android.systemui.rr.island.render.IslandTextRole

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.android.systemui.res.R
import kotlin.math.max

/**
 * A conversation: who wrote and how many are new, the last messages as bubbles, the app's quick
 * replies, Mark as read when the app has it, and a reply box that keeps a half-typed reply. The
 * box takes the keyboard only once tapped, and gives it back when it loses focus or the card goes.
 */
class MessageCard : IslandCard() {
    private lateinit var photo: ImageView
    private lateinit var name: TextView
    private lateinit var count: TextView
    private var appIcon: ImageView? = null
    private var app: TextView? = null
    private lateinit var bubbles: LinearLayout
    private lateinit var otpBar: LinearLayout
    private lateinit var otpValue: TextView
    private lateinit var otpCopy: CardButton
    private lateinit var otpChips: CardFlow
    private lateinit var bigPicture: ImageView
    private lateinit var chips: CardFlow
    private lateinit var reply: LinearLayout
    private lateinit var box: ReplyBox
    private lateinit var send: CardButton
    /** New when the card opened; opening it clears the island's own count. */
    private var unread = 0
    private var shownMessages: List<Any>? = null
    private var shownOtpCodes: List<String>? = null
    private var selectedOtp: String? = null
    private var shownChips: List<String>? = null
    private val resetCopied = Runnable {
        if (::otpCopy.isInitialized) showCopyIdle()
    }

    override fun build(item: IslandItem): View {
        unread = item.unread
        val column = column(12f)
        val top = row(12f)
        photo = picture(round = true)
        top.addView(photo, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        val texts = stack()
        name = text(17f, 700)
        count = text(14f, color = MUTED)
        texts.addView(name)
        texts.addView(count)
        top.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (!named) {
            val chip = row(6f)
            appIcon = picture(round = false, corner = 5f)
            app = text(13f, color = CHIP, role = IslandTextRole.SECONDARY).apply { maxWidth = dp(150f) }
            chip.addView(appIcon, LinearLayout.LayoutParams(dp(18f), dp(18f)))
            chip.addView(app)
            top.addView(chip)
        }
        top.setOnClickListener { window.openItem() }
        column.addView(top)

        bubbles = stack(12f)
        column.addView(bubbles, LinearLayout.LayoutParams(-1, -2))

        otpBar = row(10f).apply {
            setPadding(dp(14f * padScale), dp(10f * padScale), dp(10f * padScale), dp(10f * padScale))
            background = GradientDrawable().apply {
                cornerRadius = dp(18f).toFloat()
                setColor(OTP_SURFACE)
                setStroke(dp(1f), OTP_RIM)
            }
            visibility = View.GONE
        }
        val otpTexts = stack(2f)
        val otpLabel = text(11f, 600, color = OTP_LABEL, role = IslandTextRole.SECONDARY).apply {
            text = context.getString(R.string.rr_island_otp_label)
        }
        otpValue = text(20f, 800, color = OTP_TEXT, role = IslandTextRole.TIMER).apply {
            fontFeatureSettings = "tnum"
            letterSpacing = 0.08f
            setTextIsSelectable(true)
            highlightColor = OTP_SELECT_BG
            setOnFocusChangeListener { _, focused -> window.setSelectionFocusable(focused) }
            setOnClickListener { selectedOtp?.let(::copySelectedOtp) }
        }
        otpTexts.addView(otpLabel)
        otpTexts.addView(otpValue)
        otpBar.addView(otpTexts, LinearLayout.LayoutParams(0, -2, 1f))
        otpCopy = button(
            context.getString(R.string.rr_island_otp_copy),
            CardGlyphs.clipboard,
            fill = OTP_BUTTON,
            tint = Color.WHITE,
            showLabel = true,
        ) { selectedOtp?.let(::copySelectedOtp) }
        otpBar.addView(otpCopy, LinearLayout.LayoutParams(-2, dp(38f)))
        column.addView(otpBar, LinearLayout.LayoutParams(-1, -2))

        otpChips = CardFlow(context, dp(8f)).apply { visibility = View.GONE }
        column.addView(otpChips, LinearLayout.LayoutParams(-1, -2))

        bigPicture = picture(round = false, corner = 14f).apply {
            adjustViewBounds = true
            maxHeight = dp(160f)
            visibility = View.GONE
            setOnClickListener { window.openItem() }
        }
        column.addView(bigPicture, LinearLayout.LayoutParams(-1, -2))
        chips = CardFlow(context, dp(8f))
        column.addView(chips, LinearLayout.LayoutParams(-1, -2))

        reply = row(10f)
        box = ReplyBox(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            styleLabel(this, IslandTextRole.PRIMARY, TEXT)
            setHintTextColor(islandInk.resolve(IslandTextRole.SECONDARY, HINT))
            background = GradientDrawable().apply {
                cornerRadius = dp(23f).toFloat()
                setColor(BUTTON)
            }
            setPadding(dp(18f), 0, dp(18f), 0)
            gravity = Gravity.CENTER_VERTICAL
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setText(window.repository.draft(item.key))
            setSelection(length())
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_SEND) sendTyped()
                id == EditorInfo.IME_ACTION_SEND
            }
            setOnFocusChangeListener { _, focused -> focus(focused) }
        }
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                window.repository.setDraft(this@MessageCard.item.key, s?.toString())
                send.isEnabled = !s.isNullOrBlank()
            }
        })
        val replyH = max(actionHeightPx, dp(40f))
        reply.addView(box, LinearLayout.LayoutParams(0, replyH, 1f))
        send = button(context.getString(R.string.accessibility_send_smart_reply), CardGlyphs.send, BLUE,
            Color.WHITE) { sendTyped() }
        send.isEnabled = !box.text.isNullOrBlank()
        reply.addView(send, LinearLayout.LayoutParams(replyH, replyH))
        column.addView(reply, LinearLayout.LayoutParams(-1, -2))
        return column
    }

    override fun onTextColorsChanged() {
        super.onTextColorsChanged()
        box.setHintTextColor(islandInk.resolve(IslandTextRole.SECONDARY, HINT))
    }

    override fun bind(old: IslandItem?, item: IslandItem) {
        name.text = item.title
        count.text = context.getString(R.string.rr_island_new, unread)
        count.visibility = if (unread > 0) View.VISIBLE else View.GONE
        if (old == null || old.photo !== item.photo || old.title != item.title ||
            old.sensitive != item.sensitive) {
            bindPicture(photo, item, person = true)
        }
        if (old == null || old.appIcon !== item.appIcon) {
            appIcon?.setImageDrawable(item.appIcon?.constantState?.newDrawable())
            appIcon?.visibility = if (item.appIcon != null) View.VISIBLE else View.GONE
        }
        if (old == null || old.packageName != item.packageName || old.at != item.at) bindApp(item)
        bindBubbles(item)
        bindOtp(item)
        val pic = if (item.sensitive) null else item.bigPicture
        if (pic != null) {
            bigPicture.setImageBitmap(pic)
            bigPicture.visibility = View.VISIBLE
        } else {
            bigPicture.setImageDrawable(null)
            bigPicture.visibility = View.GONE
        }
        bindChips(item)
        reply.visibility = if (item.reply != null) View.VISIBLE else View.GONE
        box.hint = item.reply?.label ?: context.getString(R.string.rr_island_reply)
    }

    override fun onClose() {
        box.onFocusChangeListener = null
        if (::otpCopy.isInitialized) otpCopy.removeCallbacks(resetCopied)
        window.setSelectionFocusable(false)
    }

    /** "Messages · now", when the strip beside the camera doesn't say it. */
    private fun bindApp(item: IslandItem) {
        app?.text = listOfNotNull(window.repository.appLabel(item.packageName), time(item)).joinToString(" · ")
    }

    /** When the newest message came. */
    override fun time(item: IslandItem): CharSequence {
        val now = System.currentTimeMillis()
        val time = item.messages.lastOrNull()?.time?.takeIf { it > 0L }
            ?: (now - (SystemClock.elapsedRealtime() - item.at))
        return if (now - time < DateUtils.MINUTE_IN_MILLIS) {
            context.getString(com.android.internal.R.string.now_string_shortest)
        } else {
            DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE)
        }
    }

    /** The last messages, newest last and brightest; the user's own on the other side. */
    private fun bindBubbles(item: IslandItem) {
        val list = item.messages.ifEmpty {
            item.text?.let { listOf(IslandMessage("", it, 0L)) } ?: emptyList()
        }
        val sig = list.map { "${it.time}:${it.sender}:${it.text}:${item.sensitive}:${item.otpCodes.isNotEmpty()}" }
        if (sig == shownMessages) return
        shownMessages = sig
        bubbles.removeAllViews()
        // About three quarters of the card's width.
        val room = context.resources.displayMetrics.widthPixels - 2 * (dp(10f) + sidePadPx)
        val hasOtp = !item.sensitive && item.otpCodes.isNotEmpty()
        list.forEachIndexed { i, m ->
            val bubble = text(15f, color = if (i == list.lastIndex) TEXT else SOFT,
                lines = if (hasOtp) 6 else 4, role = IslandTextRole.SECONDARY).apply {
                maxWidth = (room * 0.78f).toInt()
                setLineSpacing(0f, 1.12f)
                setPadding(dp(14f * padScale), dp(10f * padScale), dp(14f * padScale), dp(10f * padScale))
                val r = dp(18f).toFloat()
                val s = dp(6f).toFloat()
                background = GradientDrawable().apply {
                    setColor(if (m.fromUser) OWN else BUTTON)
                    cornerRadii = if (m.fromUser) floatArrayOf(r, r, r, r, s, s, r, r)
                        else floatArrayOf(r, r, r, r, r, r, s, s)
                }
                if (!item.sensitive) {
                    setTextIsSelectable(true)
                    highlightColor = OTP_SELECT_BG
                    setOnFocusChangeListener { _, focused -> window.setSelectionFocusable(focused) }
                }
                text = formatBubbleText(item, m)
            }
            bubbles.addView(bubble, LinearLayout.LayoutParams(-2, -2).apply {
                gravity = if (m.fromUser) Gravity.END else Gravity.START
            })
        }
        bubbles.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun formatBubbleText(item: IslandItem, m: IslandMessage): CharSequence {
        val builder = SpannableStringBuilder()
        var bodyStart = 0
        if (item.group && !m.fromUser && !m.sender.isNullOrEmpty()) {
            builder.append(m.sender, StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            builder.append('\n')
            bodyStart = builder.length
        }
        builder.append(m.text)
        if (!item.sensitive && !m.fromUser && item.otpCodes.isNotEmpty()) {
            for (match in IslandOtpParser.findMatches(m.text)) {
                val start = bodyStart + match.start
                val end = bodyStart + match.end
                if (start in 0..builder.length && end in start..builder.length) {
                    builder.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    builder.setSpan(ForegroundColorSpan(OTP_TEXT), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        return builder
    }

    /** 1-tap verification code copy bar and multi-code selector chips. */
    private fun bindOtp(item: IslandItem) {
        val codes = if (item.sensitive) emptyList() else item.otpCodes
        if (codes.isEmpty()) {
            shownOtpCodes = emptyList()
            selectedOtp = null
            otpBar.visibility = View.GONE
            otpChips.visibility = View.GONE
            return
        }
        if (selectedOtp == null || selectedOtp !in codes) {
            selectedOtp = codes.first()
        }
        val active = selectedOtp!!
        otpValue.text = IslandOtpParser.formatForDisplay(active)
        otpCopy.contentDescription = context.getString(R.string.rr_island_otp_copy_cd, active)
        otpBar.visibility = View.VISIBLE
        if (codes != shownOtpCodes) {
            shownOtpCodes = codes
            rebuildOtpChips(codes)
        }
    }

    private fun rebuildOtpChips(codes: List<String>) {
        otpChips.removeAllViews()
        if (codes.size <= 1) {
            otpChips.visibility = View.GONE
            return
        }
        for (code in codes) {
            val isSelected = code == selectedOtp
            otpChips.addView(otpChip(code, isSelected) {
                selectedOtp = code
                otpValue.text = IslandOtpParser.formatForDisplay(code)
                otpCopy.contentDescription = context.getString(R.string.rr_island_otp_copy_cd, code)
                rebuildOtpChips(codes)
                copySelectedOtp(code)
            })
        }
        otpChips.visibility = View.VISIBLE
    }

    private fun otpChip(code: String, selected: Boolean, onClick: () -> Unit): View =
        text(13f, 700, if (selected) OTP_TEXT else TEXT, role = IslandTextRole.TIMER).apply {
            fontFeatureSettings = "tnum"
            text = IslandOtpParser.formatForDisplay(code)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), 0, dp(12f), 0)
            layoutParams = ViewGroup.LayoutParams(-2, dp(32f))
            val shape = GradientDrawable().apply {
                cornerRadius = dp(16f).toFloat()
                if (selected) {
                    setColor(OTP_SURFACE)
                    setStroke(dp(1.5f), OTP_RIM)
                } else {
                    setColor(BUTTON)
                }
            }
            val mask = GradientDrawable().apply {
                cornerRadius = dp(16f).toFloat()
                setColor(Color.WHITE)
            }
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, mask)
            setOnClickListener { onClick() }
        }

    private fun copySelectedOtp(code: String) {
        if (!window.repository.copyOtp(code)) return
        otpCopy.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        otpCopy.removeCallbacks(resetCopied)
        otpCopy.fill = GREEN
        otpCopy.tint = Color.WHITE
        otpCopy.set(context.getString(R.string.rr_island_otp_copied), CardGlyphs.check, true)
        otpCopy.postDelayed(resetCopied, OTP_COPIED_MS)
    }

    private fun showCopyIdle() {
        otpCopy.fill = OTP_BUTTON
        otpCopy.tint = Color.WHITE
        otpCopy.set(context.getString(R.string.rr_island_otp_copy), CardGlyphs.clipboard, true)
    }

    /** The app's quick replies, then Mark as read when it has one. */
    private fun bindChips(item: IslandItem) {
        val replies = item.smartReplies
        val read = item.markAsRead
        val sig = replies.map { it.toString() } + listOfNotNull(read?.title?.toString())
        if (sig == shownChips) return
        shownChips = sig
        chips.removeAllViews()
        for (choice in replies) chips.addView(chip(choice, outlined = true) { sendReply(choice, true) })
        if (read != null) {
            chips.addView(chip(read.title, outlined = false) {
                window.repository.markAsRead(this.item)
                window.close()
            })
        }
        chips.visibility = if (chips.childCount == 0) View.GONE else View.VISIBLE
    }

    private fun chip(label: CharSequence, outlined: Boolean, onClick: () -> Unit): View =
        text(14f, 600, if (outlined) CHIP else TEXT).apply {
            text = label
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), 0, dp(14f), 0)
            layoutParams = ViewGroup.LayoutParams(-2, dp(36f))
            val shape = GradientDrawable().apply {
                cornerRadius = dp(18f).toFloat()
                if (outlined) setStroke(dp(1.5f), CHIP_RIM) else setColor(BUTTON)
            }
            val mask = GradientDrawable().apply {
                cornerRadius = dp(18f).toFloat()
                setColor(Color.WHITE)
            }
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, mask)
            setOnClickListener { onClick() }
        }

    /** The keyboard comes with the box's focus and goes with it. */
    private fun focus(focused: Boolean) {
        if (focused) box.showOnConnect = true
        window.setImeFocusable(focused)
        if (!focused) {
            context.getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(box.windowToken, 0)
        }
    }

    private fun sendTyped() {
        val text = box.text?.toString().orEmpty()
        if (text.isNotBlank()) sendReply(text, false)
    }

    private fun sendReply(text: CharSequence, choice: Boolean) {
        if (!window.repository.sendReply(item, text, choice)) {
            // The app took its reply action back: answer in the app.
            window.openItem()
            return
        }
        box.setText("")
        box.clearFocus()
        window.close()
    }

    /**
     * The reply box. The card's window takes the keyboard only after the box is focused, so the
     * keyboard is asked for once the box's input connection exists, as the shade's reply box does.
     */
    private class ReplyBox(context: Context) : EditText(context) {
        var showOnConnect = false

        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
            val connection = super.onCreateInputConnection(outAttrs)
            if (showOnConnect && connection != null) {
                showOnConnect = false
                post {
                    context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, 0)
                }
            }
            return connection
        }
    }

    private companion object {
        const val CHIP = 0xFFBFDBFE.toInt()
        const val CHIP_RIM = 0x8060A5FA.toInt()
        const val HINT = 0xFF8F7F83.toInt()
        const val OWN = 0xFF173A6B.toInt()
        const val OTP_TEXT = 0xFF6EE7B7.toInt()
        const val OTP_LABEL = 0xFFA7F3D0.toInt()
        const val OTP_SURFACE = 0x2610B981
        const val OTP_RIM = 0x6634D399
        const val OTP_BUTTON = 0xFF059669.toInt()
        const val OTP_SELECT_BG = 0x5534D399
        const val OTP_COPIED_MS = 1800L
    }
}
