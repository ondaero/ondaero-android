// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ondaero.android.R
import com.ondaero.android.TaskPrefs.CalendarMode
import java.time.LocalDate

@Composable
internal fun CalendarNavigation(
    day: LocalDate, today: LocalDate, words: Words, step: Long,
    jump: (LocalDate) -> Unit, page: (LocalDate) -> Unit,
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val iconOnly = LocalDensity.current.fontScale > 1.25f || LocalConfiguration.current.screenWidthDp < 340
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.weight(1f).clip(Ui.rowShape).clickable(role = Role.Button,
            onClickLabel = stringResource(R.string.pl_cal_pick)) {
            DatePickerDialog(context, { _, year, month, date -> jump(LocalDate.of(year, month + 1, date)) },
                day.year, day.monthValue - 1, day.dayOfMonth).show()
        }.heightIn(min = 48.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(words.calendarDate(day), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(20.dp), tint = palette.secondary)
        }
        Box(Modifier.clip(Ui.rowShape)
            .background(palette.accent.copy(alpha = if (day == today) 0.08f else 0.16f))
            .clickable(role = Role.Button) { jump(today) }
            .heightIn(min = 48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            val label = stringResource(R.string.pl_cal_today)
            if (iconOnly) Icon(Icons.Rounded.Today, label, tint = palette.accent)
            else Text(label, style = MaterialTheme.typography.labelLarge, color = palette.accent)
        }
        Row(Modifier.glass(Ui.rowShape)) {
            IconButton({ page(day.minusDays(step)) }) { Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.pl_previous)) }
            IconButton({ page(day.plusDays(step)) }) { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.pl_next)) }
        }
    }
}

/** Share the available space between tabs. With enlarged text, scroll the selected tab into view. */
@Composable
private fun CalendarTabs(
    widths: List<Dp>, selected: Int, modifier: Modifier = Modifier,
    tab: @Composable (Int, Modifier) -> Unit,
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val extra = (maxWidth - widths.fold(0.dp, Dp::plus)).coerceAtLeast(0.dp) / widths.size
        val left = widths.take(selected).fold(0.dp, Dp::plus) + extra * selected
        val center = left + (widths[selected] + extra) / 2
        LaunchedEffect(center, maxWidth, density) {
            scroll.scrollTo(with(density) { (center - maxWidth / 2).roundToPx().coerceAtLeast(0) })
        }
        Row(Modifier.horizontalScroll(scroll).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            widths.forEachIndexed { i, width -> tab(i, Modifier.width(width + extra).heightIn(min = 48.dp)) }
        }
    }
}

@Composable
internal fun CalendarModes(mode: CalendarMode, choose: (CalendarMode) -> Unit) {
    val labels = listOf(stringResource(R.string.pl_cal_schedule), stringResource(R.string.pl_cal_day),
        stringResource(R.string.pl_cal_3days), stringResource(R.string.pl_cal_week))
    PlannerSegments(labels, mode.ordinal) { choose(CalendarMode.entries[it]) }
}

@Composable
internal fun PlannerSegments(labels: List<String>, selectedIndex: Int, choose: (Int) -> Unit) {
    val palette = LocalPalette.current
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val widths = with(LocalDensity.current) {
        labels.map { (measurer.measure(it, style).size.width.toDp() + 12.dp).coerceAtLeast(48.dp) }
    }
    CalendarTabs(widths, selectedIndex, Modifier.glass(RoundedCornerShape(16.dp)).padding(3.dp)) { i, modifier ->
        val selected = i == selectedIndex
        Box(modifier.clip(RoundedCornerShape(13.dp))
            .background(if (selected) palette.accent else Color.Transparent)
            .selectable(selected, role = Role.Tab) { choose(i) },
            contentAlignment = Alignment.Center) {
            Text(labels[i], style = style, color = if (selected) palette.onAccent else palette.secondary)
        }
    }
}

@Composable
internal fun CalendarDays(
    days: List<LocalDate>, day: LocalDate, today: LocalDate, words: Words,
    busy: Set<LocalDate>, select: (LocalDate) -> Unit,
) {
    val palette = LocalPalette.current
    val width = with(LocalDensity.current) { (MaterialTheme.typography.titleMedium.fontSize.toDp() * 2.25f).coerceAtLeast(40.dp) }
    CalendarTabs(List(days.size) { width }, days.indexOf(day)) { i, modifier ->
        val date = days[i]
        val selected = date == day
        val label = words.longDay(date)
        val description = if (date in busy) stringResource(R.string.pl_cal_busy, label) else label
        val color = if (selected) palette.onAccent else palette.text
        Column(modifier.clip(Ui.rowShape)
            .background(if (selected) palette.accent else Color.Transparent)
            .then(if (!selected && date == today) Modifier.border(1.dp, palette.accent, Ui.rowShape) else Modifier)
            .selectable(selected, role = Role.Tab) { select(date) }
            .semantics { contentDescription = description }
            .padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(words.weekday(date), style = MaterialTheme.typography.labelSmall,
                color = if (selected) color else palette.secondary)
            Text(date.dayOfMonth.toString(), color = color, style = MaterialTheme.typography.titleMedium)
            val dot = if (selected) color else palette.accent
            Box(Modifier.size(4.dp).background(if (date in busy) dot else Color.Transparent, CircleShape))
        }
    }
}

@Composable
internal fun PhoneCalendarSwitch(enabled: Boolean, toggle: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().clip(Ui.rowShape).toggleable(enabled, role = Role.Switch, onValueChange = toggle)
        .heightIn(min = 48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(20.dp), tint = palette.secondary)
        Text(stringResource(R.string.pl_phone_calendars), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(enabled, onCheckedChange = null)
    }
}
