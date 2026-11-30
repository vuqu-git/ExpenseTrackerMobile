@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.expensetracker.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expensetracker.app.data.HOME_LEDGER
import com.expensetracker.app.data.Tx
import com.expensetracker.app.util.Currencies
import com.expensetracker.app.util.Dates
import java.time.LocalDate

@Composable
fun TransactionsScreen(vm: AppViewModel) {
    val d = vm.data.collectAsState().value
    val ui = vm.ui.collectAsState().value
    val filtered = filteredTx(d, ui)
    var showLedger by remember { mutableStateOf(false) }
    var showCatSheet by remember { mutableStateOf(false) }
    var showRangeSheet by remember { mutableStateOf(false) }
    var showMonthPicker by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Tx?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, top = 10.dp)) {
            LedgerChipButton(ledgerLabel(d, ui.ledgerId), ledgerCurrency(d, ui.ledgerId),
                ui.ledgerId == HOME_LEDGER) { showLedger = true }
        }
        if (ui.ledgerId != HOME_LEDGER) TripNote()
        Seg(
            options = listOf(true to "Month", false to "All"),
            value = ui.monthMode,
            onSelect = { vm.setMode(it) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        if (ui.monthMode) {
            MonthNav(ui.month, { vm.monthShift(-1) }, { vm.monthShift(1) }, { showMonthPicker = true })
        }
        SearchBarField(ui.search, { vm.setSearch(it) }, { vm.clearFilters() })
        FilterChipsRow(vm, d, ui, { showCatSheet = true }, { showRangeSheet = true })

        val hasFilter = ui.search.isNotBlank() || ui.dirFilter != null || ui.catFilter != null ||
            ui.uncatFilter || ui.rangeStart != null || ui.rangeEnd != null
        if (filtered.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(
                    if (hasFilter) Icons.Rounded.SearchOff else Icons.AutoMirrored.Rounded.ReceiptLong,
                    if (hasFilter) "No transactions match your filters." else "No transactions yet. Tap + to add one."
                )
            }
        } else {
            // v1.8: cumulative sum of the filtered transactions, shown in "All" mode.
            if (!ui.monthMode) CumulativeCard(filtered, ledgerCurrency(d, ui.ledgerId))
            LazyColumn(Modifier.weight(1f)) {
                val groups: Map<String, List<Tx>> = if (ui.monthMode)
                    filtered.groupBy { it.date }.toSortedMap(compareByDescending { it })
                else
                    filtered.groupBy { it.date.substring(0, 7) }.toSortedMap(compareByDescending { it })
                groups.forEach { (key, list) ->
                    stickyHeader(key = key) {
                        GroupHeader(if (ui.monthMode) Dates.fmtDayLong(key) else Dates.fmtMonth(key))
                    }
                    items(list, key = { it.id }) { t ->
                        TxRow(
                            tx = t,
                            cat = catOf(d, t.categoryId),
                            currency = txCurrency(d, t),
                            showDate = !ui.monthMode,
                            onClick = { vm.openTxForm(t.id) },
                            onLongClick = { deleteTarget = t }
                        )
                    }
                }
                item { Spacer(Modifier.height(96.dp)) }
            }
        }
    }

    if (showLedger) LedgerSheet(vm, ui.ledgerId, { vm.setLedger(it); showLedger = false }, { showLedger = false })
    if (showMonthPicker) {
        MonthPickerDialog(
            current = ui.month,
            monthsWithData = d.txs.filter { it.ledgerId == ui.ledgerId }.map { it.date.substring(0, 7) }.toSet(),
            onPick = { vm.setMonth(it); showMonthPicker = false },
            onDismiss = { showMonthPicker = false }
        )
    }
    if (showCatSheet) CategoryFilterSheet(vm, d, ui) { showCatSheet = false }
    if (showRangeSheet) PeriodFilterSheet(vm, ui) { showRangeSheet = false }
    if (deleteTarget != null) {
        val t = deleteTarget!!
        ConfirmDialog(
            title = "Delete transaction?",
            body = "“${t.note ?: "No note"}” · ${Currencies.format(t.amount, txCurrency(d, t))} on ${t.date} will be permanently deleted.",
            confirmLabel = "Delete",
            onConfirm = { vm.deleteTx(t.id); deleteTarget = null },
            onDismiss = { deleteTarget = null }
        )
    }
}

@Composable
fun FilterChipsRow(vm: AppViewModel, d: Data, ui: UiState, onCat: () -> Unit, onPeriod: () -> Unit) {
    val catLabel = when {
        ui.uncatFilter -> "Uncategorized"
        ui.catFilter != null -> (catOf(d, ui.catFilter)?.name ?: "Category")
        else -> "Category"
    }
    val dirLabel = when (ui.dirFilter) { "expense" -> "Expenses"; "income" -> "Income"; else -> "Direction" }
    val rs = ui.rangeStart
    val re = ui.rangeEnd
    val periodLabel = when {
        rs != null && re != null -> "${Dates.fmtDayShort(rs)} – ${Dates.fmtDayShort(re)}"
        rs != null -> "From ${Dates.fmtDayShort(rs)}"
        re != null -> "Until ${Dates.fmtDayShort(re)}"
        else -> "Period"
    }
    val anyActive = ui.dirFilter != null || ui.catFilter != null || ui.uncatFilter ||
        rs != null || re != null
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChipBtn(icon = Icons.Rounded.FilterList, label = dirLabel, active = ui.dirFilter != null) { vm.cycleDir() }
        FilterChipBtn(icon = Icons.AutoMirrored.Rounded.Label, label = catLabel,
            active = ui.catFilter != null || ui.uncatFilter, onClick = onCat)
        // v1.8: custom start/end period filter, "All" mode only (Month mode has the month navigator).
        if (!ui.monthMode) {
            FilterChipBtn(icon = Icons.Rounded.DateRange, label = periodLabel,
                active = rs != null || re != null, onClick = onPeriod)
        }
        if (anyActive || ui.search.isNotBlank()) {
            FilterChipBtn(icon = Icons.Rounded.Close, label = "Clear", active = false, ghost = true) { vm.clearFilters() }
        }
    }
}

/** v1.8: pick a custom start/end period; both ends optional, dates inclusive. */
@Composable
fun PeriodFilterSheet(vm: AppViewModel, ui: UiState, dismiss: () -> Unit) {
    var showStart by remember { mutableStateOf(false) }
    var showEnd by remember { mutableStateOf(false) }
    val rs = ui.rangeStart
    val re = ui.rangeEnd
    val invalid = rs != null && re != null && rs > re

    ModalBottomSheet(onDismissRequest = dismiss, containerColor = C.SheetBg) {
        Column {
            Text("Filter by period", color = C.Fg, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FieldShell(onClick = { showStart = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.CalendarMonth, null, tint = C.Mut, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(rs?.let { Dates.fmtDayFull(it) } ?: "Start date",
                        color = if (rs == null) C.Faint else C.Fg, fontSize = 13.sp, maxLines = 1)
                }
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = C.Faint, modifier = Modifier.size(16.dp))
                FieldShell(onClick = { showEnd = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.CalendarMonth, null, tint = C.Mut, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(re?.let { Dates.fmtDayFull(it) } ?: "End date",
                        color = if (re == null) C.Faint else C.Fg, fontSize = 13.sp, maxLines = 1)
                }
            }
            if (invalid) FieldError("Start date is after the end date — no transactions can match.")
            Text("Both ends are optional; an open end keeps that side unbounded. Dates are inclusive.",
                color = C.Mut, fontSize = 11.5.sp, lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            LabelRow(title = "Clear period", icon = Icons.Rounded.Close) {
                vm.setRangeFilter(null, null); dismiss()
            }
            LabelRow(title = "Done", icon = Icons.Rounded.Check) { dismiss() }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (showStart) DatePickerDialogBox(
        initialIso = rs ?: LocalDate.now().toString(),
        onPick = { iso -> vm.setRangeFilter(iso, re) },
        onDismiss = { showStart = false }
    )
    if (showEnd) DatePickerDialogBox(
        initialIso = re ?: LocalDate.now().toString(),
        onPick = { iso -> vm.setRangeFilter(rs, iso) },
        onDismiss = { showEnd = false }
    )
}

/** v1.8: cumulative sum of the filtered transactions — totals + running-net sparkline. */
@Composable
fun CumulativeCard(txs: List<Tx>, currency: String) {
    val income = txs.filter { it.direction == "income" }.sumOf { it.amount }
    val expenses = txs.filter { it.direction == "expense" }.sumOf { it.amount }
    val net = income - expenses
    val asc = txs.sortedWith(compareBy<Tx> { it.date }.thenBy { it.id })

    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp), color = C.S2, border = BorderStroke(1.dp, C.Outline)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("CUMULATIVE SUM", color = C.Faint, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp, modifier = Modifier.weight(1f))
                Text(Currencies.formatSigned(net, currency),
                    color = if (net < 0) C.Expense else C.Income,
                    fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(3.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("+${Currencies.format(income, currency)}", color = C.Income, fontSize = 11.5.sp)
                Text("−${Currencies.format(expenses, currency)}", color = C.Expense, fontSize = 11.5.sp)
                Text("${txs.size} transaction${if (txs.size == 1) "" else "s"}", color = C.Mut, fontSize = 11.5.sp)
            }
            Spacer(Modifier.height(8.dp))
            CumulativeChart(asc, Modifier.fillMaxWidth().height(56.dp))
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(Dates.fmtDayShort(asc.first().date), color = C.Faint, fontSize = 10.sp)
                Text(Dates.fmtDayShort(asc.last().date), color = C.Faint, fontSize = 10.sp)
            }
        }
    }
}

/** Running cumulative net over time; txs must be chronological (ascending). */
@Composable
private fun CumulativeChart(txs: List<Tx>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (txs.isEmpty()) return@Canvas
        val sums = ArrayList<Double>(txs.size + 1)
        sums.add(0.0)
        var run = 0.0
        txs.forEach { run += if (it.direction == "income") it.amount else -it.amount; sums.add(run) }
        val maxAbs = sums.maxOf { kotlin.math.abs(it) }.coerceAtLeast(0.01)
        val w = size.width
        val h = size.height
        val pad = 3f
        fun y(v: Double): Float = (pad + ((maxAbs - v) / (2.0 * maxAbs)) * (h - 2 * pad)).toFloat()
        val lastX = w - pad
        val stepX = if (sums.size > 1) (lastX - pad) / (sums.size - 1) else 0f

        val path = Path()
        sums.forEachIndexed { i, v ->
            val x = pad + i * stepX
            if (i == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
        }
        val fill = Path()
        fill.addPath(path)
        fill.lineTo(lastX, h)
        fill.lineTo(pad, h)
        fill.close()

        drawLine(C.Outline, Offset(pad, y(0.0)), Offset(lastX, y(0.0)), strokeWidth = 1f)
        drawPath(fill, color = C.Pri.copy(alpha = 0.15f))
        drawPath(path, color = C.Pri, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(C.Pri, radius = 3f, center = Offset(lastX, y(sums.last())))
    }
}

@Composable
fun CategoryFilterSheet(vm: AppViewModel, d: Data, ui: UiState, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = C.SheetBg) {
        Column {
            Text("Filter by category", color = C.Fg, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            LabelRow(title = "All categories", icon = Icons.Rounded.Close) {
                vm.clearCatFilter(); dismiss()
            }
            d.categories.filter { it.ledgerId == ui.ledgerId }.forEach { c ->
                LabelRow(title = c.name, dotColor = parseColorHex(c.color), selected = ui.catFilter == c.id) {
                    vm.setCatFilter(c.id); dismiss()
                }
            }
            LabelRow(title = "Uncategorized", dotColor = C.Faint, selected = ui.uncatFilter) {
                vm.setUncatFilter(); dismiss()
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
