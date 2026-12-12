package com.qip.sbar

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.text.SimpleDateFormat
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

// ---------- helpers ----------
fun Sev.col() = when (this) { Sev.UNSTABLE -> CS; Sev.WATCH -> CB; Sev.STABLE -> CA }
fun Sev.title() = name.lowercase().replaceFirstChar { it.uppercase() }
fun fmt(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
fun fmtFull(ts: Long): String = SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(ts))
fun statusLine(h: Handover): String {
    val base = when (h.status) {
        Status.DRAFT -> "Draft · not given yet"
        Status.GIVEN -> "Given${h.givenBy?.let { " by $it" } ?: ""}${h.givenAt?.let { " · ${fmt(it)}" } ?: ""}"
        Status.RECEIVED -> "Received by ${h.receivedBy ?: "—"}${if (h.readBack) " · read-back ✓" else ""}"
    }
    val acu = if (h.acuity != null) " · ${h.effectiveAcuity.name.lowercase().replaceFirstChar { it.uppercase() }}" else ""
    return base + acu
}

fun shareTextFile(ctx: Context, name: String, mime: String, content: String) {
    val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
    val f = File(dir, name); f.writeText(content)
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
    val i = Intent(Intent.ACTION_SEND).apply {
        type = mime; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_SUBJECT, name); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(i, "Share $name"))
}
fun copyText(ctx: Context, label: String, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text)); Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
}

// ---------- tap (haptic tick) + stagger ----------
@Composable fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val h = LocalHapticFeedback.current
    return this.clickable(enabled = enabled) { h.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
}
/** List entry: 40 ms per index (capped at 8), 240 ms fade + 12 dp rise. */
@Composable fun Modifier.stagger(index: Int): Modifier {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(minOf(index, 8) * 40L); shown = true }
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(240), label = "stagger")
    return this.graphicsLayer { alpha = a; translationY = (1 - a) * 12.dp.toPx() }
}

// ---------- text + buttons ----------
@Composable fun T(s: String, c: Color = Tx, sz: Int = 14, w: FontWeight = FontWeight.Normal, mod: Modifier = Modifier, max: Int = Int.MAX_VALUE, align: TextAlign? = null, deco: androidx.compose.ui.text.style.TextDecoration = androidx.compose.ui.text.style.TextDecoration.None) =
    Text(s, mod, color = c, fontSize = sz.sp, fontWeight = w, fontFamily = if (sz >= 22) Display else Figtree, lineHeight = (sz * 1.38).sp, maxLines = max, overflow = TextOverflow.Ellipsis, textAlign = align, textDecoration = deco)

@Composable fun Cap(s: String, mod: Modifier = Modifier) = Text(s.uppercase(), mod, color = Mu, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)

@Composable fun Btn(s: String, mod: Modifier = Modifier, enabled: Boolean = true, click: () -> Unit) {
    val brush = if (enabled) Brush.horizontalGradient(listOf(Pr, Pr2)) else Brush.horizontalGradient(listOf(S3, S3))
    Box(mod.heightIn(min = 52.dp).clip(CircleShape).background(brush).tap(enabled, click).padding(horizontal = 24.dp), Alignment.Center) {
        T(s, if (enabled) On else Mu, 14, FontWeight.Bold)
    }
}
@Composable fun Ghost(s: String, mod: Modifier = Modifier, danger: Boolean = false, enabled: Boolean = true, click: () -> Unit) {
    Box(mod.heightIn(min = 52.dp).clip(CircleShape).background(if (enabled) S2 else S1).border(1.dp, Line, CircleShape).tap(enabled, click).padding(horizontal = 22.dp), Alignment.Center) {
        T(s, when { !enabled -> Mu; danger -> CS; else -> Tx }, 14, FontWeight.Bold)
    }
}
@Composable fun Pill(s: String, sel: Boolean, accent: Color = Pr, mod: Modifier = Modifier, click: () -> Unit) {
    Box(mod.heightIn(min = 44.dp).clip(CircleShape).background(if (sel) accent else S2).tap(true, click).padding(horizontal = 18.dp), Alignment.Center) {
        T(s, if (sel) On else Tx, 13, FontWeight.Bold)
    }
}
@Composable fun Chip(s: String, fg: Color, mod: Modifier = Modifier) =
    Box(mod.clip(CircleShape).background(fg.copy(alpha = .16f)).padding(10.dp, 4.dp)) { T(s, fg, 11, FontWeight.Bold) }
@Composable fun Glyph(s: String, enabled: Boolean = true, click: () -> Unit) =
    Box(Modifier.size(40.dp).clip(CircleShape).background(S2).border(1.dp, Line, CircleShape).tap(enabled, click), Alignment.Center) {
        T(s, if (enabled) Tx else Mu.copy(alpha = .35f), 20, FontWeight.Bold)
    }
@Composable fun Avatar(name: String, click: () -> Unit) {
    val ini = name.trim().split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "?" }
    Box(Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Pr, CA))).clickable(onClick = click), Alignment.Center) { T(ini, On, 15, FontWeight.Bold) }
}

// ---------- containers ----------
@Composable fun Panel(mod: Modifier = Modifier, click: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(
        mod.fillMaxWidth().clip(Shapes18).background(S1).border(1.dp, GlassEdge, Shapes18)
            .let { if (click != null) it.clickable(onClick = click) else it }.padding(16.dp),
        content = content
    )
@Composable fun Stat(value: String, label: String, color: Color, mod: Modifier = Modifier) =
    Column(mod.clip(R14).background(S1).border(1.dp, GlassEdge, R14).padding(12.dp)) { T(value, color, 22, FontWeight.Bold); T(label, Mu, 11) }

@Composable fun Head(small: String, big: String, trailing: (@Composable () -> Unit)? = null) =
    Row(Modifier.fillMaxWidth().padding(20.dp, 16.dp, 20.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Cap(small); T(big, Tx, 28, FontWeight.Bold) }
        trailing?.invoke()
    }

@Composable fun Seg(opts: List<String>, sel: Int, mod: Modifier = Modifier.padding(16.dp, 8.dp), on: (Int) -> Unit) =
    Row(mod.fillMaxWidth().horizontalScroll(rememberScrollState()).clip(CircleShape).background(S2).padding(4.dp), Arrangement.spacedBy(4.dp)) {
        opts.forEachIndexed { i, o ->
            Box(Modifier.widthIn(min = 88.dp).heightIn(min = 44.dp).clip(CircleShape).background(if (i == sel) Pr else Color.Transparent).tap { on(i) }.padding(horizontal = 14.dp), Alignment.Center) {
                T(o, if (i == sel) On else Mu, 12, FontWeight.Bold, max = 1)
            }
        }
    }

@Composable fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Tx, unfocusedTextColor = Tx, focusedContainerColor = S1, unfocusedContainerColor = S1,
    focusedBorderColor = Pr, unfocusedBorderColor = Line, focusedLabelColor = Pr, unfocusedLabelColor = Mu, cursorColor = Pr
)
@Composable fun Field(v: String, on: (String) -> Unit, label: String, mod: Modifier = Modifier, single: Boolean = true, min: Int = 1, enabled: Boolean = true) =
    OutlinedTextField(v, on, mod, enabled = enabled, label = { Text(label) }, singleLine = single, minLines = min, shape = R14, colors = fieldColors())

@Composable fun Picker(label: String, value: String, options: List<String>, mod: Modifier = Modifier, on: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(mod) {
        Cap(label); Spacer(Modifier.height(6.dp))
        Box {
            Row(Modifier.fillMaxWidth().clip(R14).background(S1).border(1.dp, Line, R14).clickable { open = true }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                T(value, Tx, 14, mod = Modifier.weight(1f)); T("▾", Mu, 14)
            }
            DropdownMenu(open, { open = false }) { options.forEach { o -> DropdownMenuItem({ T(o) }, { on(o); open = false }) } }
        }
    }
}

@Composable fun SbarDots(h: Handover) {
    val cols = SBAR
    val sc = listOf(sec(h.sbar.s), sec(h.sbar.b), sec(h.sbar.a), sec(h.sbar.r, true))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        "SBAR".forEachIndexed { i, c ->
            Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(cols[i].copy(alpha = when (sc[i]) { 0 -> .12f; 1 -> .45f; else -> 1f })), Alignment.Center) {
                T("$c", if (sc[i] == 0) Mu else On, 10, FontWeight.Bold)
            }
        }
    }
}

@Composable fun BatonLogo(dp: Dp) = Canvas(Modifier.size(dp)) {
    val u = this.size.minDimension / 108f
    drawRoundRect(Brush.linearGradient(listOf(Bg, Bg2)), cornerRadius = CornerRadius(24f * u, 24f * u))
    val cols = listOf(Pr, CS, CB)
    listOf(-80f, 40f, 160f).forEachIndexed { i, a ->
        drawArc(cols[i], a, 100f, false, Offset(26f * u, 26f * u), Size(56f * u, 56f * u), style = Stroke(6f * u, cap = StrokeCap.Round))
    }
    rotate(-45f, Offset(54f * u, 54f * u)) {
        drawRoundRect(Color.White, Offset(22f * u, 50f * u), Size(64f * u, 8f * u), CornerRadius(4f * u, 4f * u))
        drawRect(Pr, Offset(36f * u, 50f * u), Size(4f * u, 8f * u)); drawRect(Pr, Offset(68f * u, 50f * u), Size(4f * u, 8f * u))
    }
}

@Composable fun Empty(title: String, sub: String, action: String? = null, onAction: () -> Unit = {}) =
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BatonLogo(68.dp); T(title, Tx, 17, FontWeight.Bold, align = TextAlign.Center); T(sub, Mu, 13, align = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(4.dp)); Btn(action) { onAction() } }
    }

@Composable fun Qr(text: String, mod: Modifier) {
    val m = remember(text) {
        runCatching {
            QRCodeWriter().encode(text.ifBlank { " " }, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L))
        }.getOrNull()
    }
    Canvas(mod.clip(RoundedCornerShape(16.dp)).background(Color.White)) {
        if (m != null) {
            val c = size.width / m.width
            for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) drawRect(Color.Black, Offset(x * c, y * c), Size(c + .5f, c + .5f))
        }
    }
}

// ---------- day strip, shift tabs, dock ----------
@Composable fun DayStrip(vm: QipVm) {
    val today = Shifts.date(); val isToday = vm.date == today
    val label = vm.date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph("‹") { vm.goToDate(vm.date.minusDays(1)) }
        Column(Modifier.weight(1f).clickable(enabled = !isToday) { vm.goToDate(today) }, horizontalAlignment = Alignment.CenterHorizontally) {
            T(label, Tx, 16, FontWeight.Bold)
            T(if (isToday) "Today" else "History · tap to go to today", if (isToday) CA else CB, 11)
        }
        Glyph("›", enabled = !isToday) { vm.goToDate(vm.date.plusDays(1)) }
    }
}

@Composable fun ShiftTabs(vm: QipVm, counts: Map<Shift, Int>) {
    val now = Shifts.current(); val today = vm.date == Shifts.date()
    Row(Modifier.padding(16.dp, 12.dp).fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(S2).padding(4.dp), Arrangement.spacedBy(4.dp)) {
        Shift.values().forEach { s ->
            val sel = vm.shift == s
            val tag = listOfNotNull(if (s == vm.profile.shift) "YOU" else null, if (today && s == now) "NOW" else null).joinToString(" · ")
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(if (sel) Brush.verticalGradient(listOf(Pr, Pr2)) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
                    .tap { vm.selectShift(s) }.padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                T(s.label, if (sel) On else Tx, 14, FontWeight.Bold)
                T("${counts[s] ?: 0} pt · ${s.range}", if (sel) On.copy(alpha = .75f) else Mu, 10)
                T(tag.ifBlank { " " }, if (sel) On else Pr, 9, FontWeight.Bold)
            }
        }
    }
}

enum class Dest(val label: String) { HOME("Handover"), TASKS("Tasks"), INBOX("Inbox"), REPORT("Report"), SETTINGS("Settings") }

@Composable fun DockIcon(d: Dest, c: Color) = Canvas(Modifier.size(24.dp)) {
    val u = size.minDimension / 24f; val st = Stroke(2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (d) {
        Dest.HOME -> drawPath(Path().apply { moveTo(4 * u, 11 * u); lineTo(12 * u, 4 * u); lineTo(20 * u, 11 * u); moveTo(6 * u, 10 * u); lineTo(6 * u, 20 * u); lineTo(18 * u, 20 * u); lineTo(18 * u, 10 * u) }, c, style = st)
        Dest.TASKS -> listOf(6f, 12f, 18f).forEach { y -> drawLine(c, Offset(10 * u, y * u), Offset(20 * u, y * u), 2f * u, StrokeCap.Round); drawCircle(c, 1.7f * u, Offset(5 * u, y * u)) }
        Dest.INBOX -> drawPath(Path().apply { moveTo(3 * u, 13 * u); lineTo(7 * u, 5 * u); lineTo(17 * u, 5 * u); lineTo(21 * u, 13 * u); lineTo(21 * u, 19 * u); lineTo(3 * u, 19 * u); close(); moveTo(3 * u, 13 * u); lineTo(9 * u, 13 * u); lineTo(10.5f * u, 16 * u); lineTo(13.5f * u, 16 * u); lineTo(15 * u, 13 * u); lineTo(21 * u, 13 * u) }, c, style = st)
        Dest.REPORT -> listOf(6f to 13f, 12f to 5f, 18f to 9f).forEach { (x, y) -> drawLine(c, Offset(x * u, 20 * u), Offset(x * u, y * u), 3f * u, StrokeCap.Round) }
        Dest.SETTINGS -> {
            drawPath(Path().apply { moveTo(12 * u, 7 * u); lineTo(12 * u, 3 * u); moveTo(12 * u, 21 * u); lineTo(12 * u, 17 * u); moveTo(4.9f * u, 6.9f * u); lineTo(7.8f * u, 9.8f * u); moveTo(16.2f * u, 14.2f * u); lineTo(19.1f * u, 17.1f * u); moveTo(4.9f * u, 17.1f * u); lineTo(7.8f * u, 14.2f * u); moveTo(16.2f * u, 9.8f * u); lineTo(19.1f * u, 6.9f * u) }, c, style = st)
            drawCircle(c, 3.5f * u, Offset(12 * u, 12 * u), style = st)
        }
    }
}

/** Floating icon-only pill: active destination is an accent circle, the rest are plain icons. Hidden on secondary screens. */
@Composable fun Dock(tab: Dest, badges: Map<Dest, Int>, on: (Dest) -> Unit) {
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp), Alignment.Center) {
        Row(
            Modifier.height(64.dp).clip(CircleShape).background(Color(0xA614161A)).border(1.dp, Color(0x55FFFFFF), CircleShape)
                .background(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x0FFFFFFF)))).padding(horizontal = 8.dp, vertical = 6.dp),
            Arrangement.spacedBy(2.dp), Alignment.CenterVertically
        ) {
            Dest.values().forEach { d ->
                val sel = d == tab; val n = badges[d] ?: 0
                val bg by animateColorAsState(if (sel) Pr else Color.Transparent, label = "dock")
                Box(Modifier.size(50.dp).clip(CircleShape).background(bg).tap { on(d) }.semantics { contentDescription = d.label }, Alignment.Center) {
                    DockIcon(d, if (sel) On else Tx)
                    if (n > 0) Box(Modifier.align(Alignment.TopEnd).padding(3.dp).clip(CircleShape).background(CS).padding(5.dp, 1.dp)) { T("$n", On, 9, FontWeight.Bold) }
                }
            }
        }
    }
}
