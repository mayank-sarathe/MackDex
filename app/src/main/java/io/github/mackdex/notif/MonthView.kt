package io.github.mackdex.notif

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/** A six-week month grid: weekday initials, day numbers, today highlighted, a dot under days with events. */
class MonthView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var month: YearMonth = YearMonth.now()
        set(value) {
            field = value
            invalidate()
        }

    /** Days of [month] (1-based) that have at least one event. */
    var eventDays: Set<Int> = emptySet()
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val firstDayOfWeek: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 13 * density
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, (ROWS * ROW_HEIGHT_DP * density).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val cellWidth = width / DAYS_IN_WEEK.toFloat()
        val rowHeight = ROW_HEIGHT_DP * density
        val baselineShift = -(text.ascent() + text.descent()) / 2

        text.typeface = Typeface.DEFAULT
        text.color = MUTED
        for (column in 0 until DAYS_IN_WEEK) {
            val label = firstDayOfWeek.plus(column.toLong())
                .getDisplayName(TextStyle.NARROW, Locale.getDefault())
            canvas.drawText(label, cellWidth * (column + 0.5f), rowHeight / 2 + baselineShift, text)
        }

        val first = month.atDay(1)
        val leading = (first.dayOfWeek.value - firstDayOfWeek.value + DAYS_IN_WEEK) % DAYS_IN_WEEK
        val gridStart = first.minusDays(leading.toLong())
        val today = LocalDate.now()

        for (index in 0 until DAYS_IN_WEEK * WEEK_ROWS) {
            val date = gridStart.plusDays(index.toLong())
            val inMonth = YearMonth.from(date) == month
            val centerX = cellWidth * (index % DAYS_IN_WEEK + 0.5f)
            val centerY = rowHeight * (index / DAYS_IN_WEEK + 1.5f) - 2 * density

            if (date == today) {
                fill.color = ACCENT
                canvas.drawCircle(centerX, centerY, 13 * density, fill)
            }
            text.typeface = if (inMonth) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            text.color = when {
                date == today -> ON_ACCENT
                inMonth -> PRIMARY
                else -> MUTED
            }
            canvas.drawText(
                date.dayOfMonth.toString().padStart(2, '0'), centerX, centerY + baselineShift, text
            )
            if (inMonth && date.dayOfMonth in eventDays && date != today) {
                fill.color = MUTED
                canvas.drawCircle(centerX, centerY + 13 * density, 1.5f * density, fill)
            }
        }
    }

    private companion object {
        const val DAYS_IN_WEEK = 7
        const val WEEK_ROWS = 6
        const val ROWS = WEEK_ROWS + 1
        const val ROW_HEIGHT_DP = 34
        const val PRIMARY = 0xFFFFFFFF.toInt()
        const val MUTED = 0xFF8E9AA3.toInt()
        const val ACCENT = 0xFFA9D6F5.toInt()
        const val ON_ACCENT = 0xFF0E1B24.toInt()
    }
}
