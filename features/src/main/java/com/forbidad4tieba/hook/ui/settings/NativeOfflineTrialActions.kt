package com.forbidad4tieba.hook.ui.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.forbidad4tieba.hook.feature.ui.NativeOfflineTrial
import com.forbidad4tieba.hook.feature.ui.NativeOfflineArchiveActions
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.showSettingsDialog
import com.forbidad4tieba.hook.ui.UiStyle
import com.forbidad4tieba.hook.ui.UiStyle.applyTabularNumerals
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.MaxHeightScrollView
import com.forbidad4tieba.hook.ui.applySettingsMessageStyle
import com.forbidad4tieba.hook.ui.applySettingsRowTitleStyle
import com.forbidad4tieba.hook.ui.applySettingsRowDescriptionStyle
import com.forbidad4tieba.hook.ui.applySettingsSectionTitleStyle
import com.forbidad4tieba.hook.ui.createSettingsDialogTitleView
import com.forbidad4tieba.hook.ui.settingsDialogContentTopPadding
import com.forbidad4tieba.hook.ui.settingsDialogPadding
import com.forbidad4tieba.hook.ui.setSettingsTitle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object NativeOfflineTrialActions {
    private val numericThread = Regex("[1-9][0-9]{0,23}")
    private val unsafeFileNameCharacters = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")
    private val whitespace = Regex("\\s+")
    private val archiveTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

    fun show(context: Context) {
        val activity = owner(context) ?: return
        showSavedThreads(activity)
    }

    private fun showSavedThreads(activity: Activity) {
        val density = activity.resources.displayMetrics.density
        val tokens = UiStyle.tokens(activity)
        fun dp(value: Int) = (value * density).toInt()
        val summary = TextView(activity).apply {
            applySettingsRowTitleStyle(tokens, density)
            applyTabularNumerals()
            text = Text.LOADING
            setPadding(dp(24), dp(8), dp(24), dp(6))
        }
        val hint = TextView(activity).apply {
            applySettingsRowDescriptionStyle(tokens, density)
            text = Text.LIBRARY_HINT
            setPadding(dp(24), 0, dp(24), dp(14))
        }
        val empty = TextView(activity).apply {
            applySettingsRowDescriptionStyle(tokens, density)
            text = Text.NO_COPY
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(28), dp(24), dp(28))
            visibility = View.GONE
        }
        val list = ListView(activity).apply {
            divider = android.graphics.drawable.ColorDrawable(tokens.divider)
            dividerHeight = dp(1)
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(summary)
            addView(hint)
            addView(empty)
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(360)))
        }
        val dialog = AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setCustomTitle(FrameLayout(activity).apply {
                addView(createSettingsDialogTitleView(activity, Text.TITLE).apply {
                    setPadding(paddingLeft, paddingTop, paddingRight + dp(48), paddingBottom)
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(ImageButton(activity).apply {
                    contentDescription = Text.HELP_TITLE
                    setImageDrawable(ArchiveHelpDrawable(tokens.accent, dp(24)))
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    val background = android.util.TypedValue()
                    activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, background, true)
                    setBackgroundResource(background.resourceId)
                    setOnClickListener {
                        UiStyle.animateActionPress(this)
                        isEnabled = false
                        showHelp(activity).setOnDismissListener { isEnabled = true }
                    }
                }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(8)
                    marginEnd = dp(8)
                })
            })
            .setView(content)
            .setPositiveButton(Text.MORE) { _, _ -> showMore(activity) }
            .setNegativeButton(Text.CANCEL, null)
            .create()
        var items = emptyList<NativeOfflineArchiveActions.SavedThreadItem>()
        lateinit var refresh: () -> Unit
        val adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = convertView as? LinearLayout ?: LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(24), dp(14), dp(12), dp(14))
                    val labels = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(activity).apply {
                            applySettingsRowTitleStyle(tokens, density)
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                        })
                        addView(TextView(activity).apply { applySettingsRowDescriptionStyle(tokens, density); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                        addView(TextView(activity).apply { applySettingsRowDescriptionStyle(tokens, density); applyTabularNumerals() })
                        addView(TextView(activity).apply { applySettingsRowDescriptionStyle(tokens, density); applyTabularNumerals() })
                    }
                    addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(TextView(activity).apply {
                        text = UiText.Settings.ACTION_ICON_SETTINGS
                        textSize = 18f
                        setTextColor(tokens.accent)
                        gravity = Gravity.CENTER
                        isFocusable = false
                        val out = android.util.TypedValue()
                        activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
                        setBackgroundResource(out.resourceId)
                    }, LinearLayout.LayoutParams(dp(48), dp(48)))
                }
                val item = getItem(position)
                val labels = row.getChildAt(0) as LinearLayout
                (labels.getChildAt(0) as TextView).text = Text.savedThreadTitle(item.title, item.threadId)
                (labels.getChildAt(1) as TextView).text = item.forumName.takeIf { it.isNotBlank() }?.let(Text::portableForum) ?: Text.UNKNOWN_FORUM
                (labels.getChildAt(2) as TextView).text = Text.libraryRow(item.replyCount, item.mediaCount, formatBytes(item.occupiedBytes))
                (labels.getChildAt(3) as TextView).text = Text.libraryUpdatedTime(formatTime(item.updatedAt))
                row.getChildAt(1).apply {
                    contentDescription = Text.threadActions(item.title, item.threadId)
                    setOnClickListener {
                        UiStyle.animateActionPress(this)
                        showThreadActions(activity, item, refresh)
                    }
                }
                return row
            }
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            dialog.dismiss()
            NativeOfflineTrial.archiveActions.openPortable(activity, items[position])
        }
        refresh = {
            NativeOfflineTrial.archiveActions.listSavedLibrary(activity) { library ->
                if (dialog.isShowing) {
                    items = library.items
                    summary.text = Text.librarySummary(items.size, formatBytes(library.occupiedBytes))
                    empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                    list.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
                    adapter.notifyDataSetChanged()
                }
            }
        }
        dialog.showSettingsDialog(density)
        refresh()
    }

    private fun showHelp(activity: Activity): AlertDialog {
        val density = activity.resources.displayMetrics.density
        val tokens = UiStyle.tokens(activity)
        val padding = settingsDialogPadding(density)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, settingsDialogContentTopPadding(padding), padding, padding)
            Text.helpSections().forEachIndexed { index, (title, description) ->
                addView(TextView(activity).apply {
                    text = title
                    applySettingsSectionTitleStyle(tokens, density)
                    setPadding(0, if (index == 0) 0 else padding, 0, (6 * density).toInt())
                })
                addView(TextView(activity).apply {
                    text = description
                    applySettingsMessageStyle(tokens, density, primary = false)
                })
            }
        }
        val scroll = MaxHeightScrollView(activity, (activity.resources.displayMetrics.heightPixels * 0.55f).toInt()).apply {
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setSettingsTitle(activity, Text.HELP_TITLE)
            .setView(scroll)
            .setPositiveButton(UiText.Settings.DONE, null)
            .create()
            .also { it.showSettingsDialog(density) }
    }

    private fun showThreadActions(activity: Activity, item: NativeOfflineArchiveActions.SavedThreadItem, refresh: () -> Unit) {
        val choices = buildList<Pair<String, () -> Unit>> {
            add(Text.OPEN_ORIGINAL to { NativeOfflineTrial.archiveActions.openOriginal(activity, item) })
            if (item.canExport) add(Text.EXPORT_ZIP to { exportThread(activity, item) })
            add(Text.DELETE_SINGLE to { confirmDeleteSingle(activity, item, refresh) })
        }
        AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setTitle(Text.savedThreadTitle(item.title, item.threadId))
            .setItems(choices.map { it.first }.toTypedArray()) { _, selection ->
                choices[selection].second()
            }
            .setNegativeButton(Text.CANCEL, null)
            .create()
            .showSettingsDialog(activity.resources.displayMetrics.density)
    }

    private fun confirmDeleteSingle(activity: Activity, item: NativeOfflineArchiveActions.SavedThreadItem, refresh: () -> Unit) {
        AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setTitle(Text.DELETE_SINGLE)
            .setMessage(Text.CONFIRM_DELETE_SINGLE)
            .setPositiveButton(Text.DELETE_SINGLE) { _, _ -> NativeOfflineTrial.archiveActions.deleteThread(activity, item, refresh) }
            .setNegativeButton(Text.CANCEL, null)
            .create()
            .showSettingsDialog(activity.resources.displayMetrics.density)
    }

    private fun exportThread(activity: Activity, item: NativeOfflineArchiveActions.SavedThreadItem) {
        try {
            BackupDocumentPicker.create(activity, exportFileName(item)) { uri ->
                try {
                    NativeOfflineTrial.archiveActions.export(activity, item, uri)
                } catch (failure: Throwable) {
                    XposedCompat.logW("[NativeOfflineTrial] export start failed: ${failure.javaClass.simpleName}")
                    Toast.makeText(activity, Text.EXPORT_FAILED, Toast.LENGTH_LONG).show()
                }
            }
        } catch (failure: Throwable) {
            XposedCompat.logW("[NativeOfflineTrial] export picker failed: ${failure.javaClass.simpleName}")
            Toast.makeText(activity, Text.EXPORT_PICKER_FAILED, Toast.LENGTH_LONG).show()
        }
    }

    private fun importThread(activity: Activity) {
        runCatching { BackupDocumentPicker.openArchive(activity) { NativeOfflineTrial.archiveActions.import(activity, it) } }
            .onFailure { failure ->
                XposedCompat.logW("[NativeOfflineTrial] import picker failed: ${failure.javaClass.simpleName}")
                Toast.makeText(activity, Text.IMPORT_PICKER_FAILED, Toast.LENGTH_LONG).show()
            }
    }

    private fun exportFileName(item: NativeOfflineArchiveActions.SavedThreadItem): String {
        val safeThreadId = item.threadId.takeIf(numericThread::matches) ?: "thread"
        val safeTitle = item.title
            .replace(unsafeFileNameCharacters, "_")
            .replace(whitespace, " ")
            .trim()
            .take(80)
            .trimEnd('.', ' ')
            .ifBlank { Text.EXPORT_FILENAME_FALLBACK }
        return "$safeThreadId-$safeTitle.zip"
    }

    private fun showMore(activity: Activity) {
        AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setTitle(Text.TITLE)
            .setItems(
                arrayOf(
                    Text.IMPORT_ZIP,
                    Text.DELETE,
                ),
            ) { _, selection ->
                when (selection) {
                    0 -> importThread(activity)
                    1 -> confirmDelete(activity)
                }
            }
            .setNegativeButton(Text.CANCEL, null)
            .create()
            .showSettingsDialog(activity.resources.displayMetrics.density)
    }

    private fun confirmDelete(activity: Activity) {
        AlertDialog.Builder(activity, dialogThemeFor(activity))
            .setTitle(Text.DELETE)
            .setMessage(Text.CONFIRM_DELETE)
            .setPositiveButton(Text.DELETE) { _, _ -> NativeOfflineTrial.archiveActions.delete(activity) }
            .setNegativeButton(Text.CANCEL, null)
            .create()
            .showSettingsDialog(activity.resources.displayMetrics.density)
    }

    private fun formatTime(time: Long): String = if (time > 0L) {
        archiveTimeFormat.format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))
    } else Text.UNKNOWN_ARCHIVE_TIME

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "${bytes}B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1fKB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    private fun owner(context: Context): Activity? {
        var cursor = context
        while (cursor is ContextWrapper) {
            if (cursor is Activity) return cursor
            val base = cursor.baseContext
            if (base === cursor) return null
            cursor = base
        }
        return null
    }
}

/** The user's question-circle-svgrepo-com.svg paths, drawn without an SVG runtime or bitmap. */
private class ArchiveHelpDrawable(color: Int, private val size: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        strokeWidth = 1.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val question = Path().apply {
        moveTo(10.125f, 8.875f)
        cubicTo(10.125f, 7.83947f, 10.9645f, 7f, 12f, 7f)
        cubicTo(13.0355f, 7f, 13.875f, 7.83947f, 13.875f, 8.875f)
        cubicTo(13.875f, 9.56245f, 13.505f, 10.1635f, 12.9534f, 10.4899f)
        cubicTo(12.478f, 10.7711f, 12f, 11.1977f, 12f, 11.75f)
        lineTo(12f, 13f)
    }
    private val circle = Path().apply {
        moveTo(7f, 3.33782f)
        cubicTo(8.47087f, 2.48697f, 10.1786f, 2f, 12f, 2f)
        cubicTo(17.5228f, 2f, 22f, 6.47715f, 22f, 12f)
        cubicTo(22f, 17.5228f, 17.5228f, 22f, 12f, 22f)
        cubicTo(6.47715f, 22f, 2f, 17.5228f, 2f, 12f)
        cubicTo(2f, 10.1786f, 2.48697f, 8.47087f, 3.33782f, 7f)
    }

    override fun draw(canvas: Canvas) {
        val side = minOf(bounds.width(), bounds.height()).toFloat()
        val saved = canvas.save()
        canvas.translate(bounds.left + (bounds.width() - side) / 2f, bounds.top + (bounds.height() - side) / 2f)
        canvas.scale(side / 24f, side / 24f)
        paint.style = Paint.Style.STROKE
        canvas.drawPath(circle, paint)
        canvas.drawPath(question, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(12f, 16f, 1f, paint)
        canvas.restoreToCount(saved)
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
