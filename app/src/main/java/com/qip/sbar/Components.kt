package com.qip.sbar

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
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
fun statusLine(h: Handover): String = when (h.status) {
    Status.DRAFT -> "Draft · not given yet"
    Status.GIVEN -> "Given${h.givenBy?.let { " by $it" } ?: ""}${h.givenAt?.let { " · ${fmt(it)}" } ?: ""}"
    Status.RECEIVED -> "Received by ${h.receivedBy ?: "—"}${if (h.readBack) " · read-back ✓" else ""}"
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

// ---------- text + buttons ----------
@Composable fun T(s: String, c: Color = Tx, sz: Int = 14, w: FontWeight = FontWeight.Normal, mod: Modifier = Modifier, max: Int = Int.MAX_VALUE, align: TextAlign? = null, deco: androidx.compose.ui.text.style.TextDecoration = androidx.compose.ui.text.style.TextDecoration.None) =
    Text(s, mod, color = c, fontSize = sz.sp, fontWeight = w, lineHeight = (sz * 1.38).sp, maxLines = max, overflow = TextOverflow.Ellipsis, textAlign = align, textDecoration = deco)

@Composable fun Cap(s: String, mod: Modifier = Modifier) = Text(s.uppercase(), mod, color = Mu, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)

@Composable fun Btn(s: String, mod: Modifier = Modifier, enabled: Boolean = true, click: () -> Unit) {
    val brush = if (enabled) Brush.horizontalGradient(listOf(Pr, Pr2)) else Brush.horizontalGradient(listOf(S3, S3))
    Box(mod.clip(R14).background(brush).clickable(enabled = enabled, onClick = click).padding(horizontal = 20.dp, vertical = 14.dp), Alignment.Center) {
        T(s, if (enabled) On else Mu, 14, FontWeight.Bold)
    }
}
@Composable fun Ghost(s: String, mod: Modifier = Modifier, danger: Boolean = false, click: () -> Unit) {
    Box(mod.clip(R14).background(S2).border(1.dp, Line, R14).clickable(onClick = click).padding(horizontal = 18.dp, vertical = 14.dp), Alignment.Center) {
        T(s, if (danger) CS else Tx, 14, FontWeight.Bold)
    }
}
@Composable fun Pill(s: String, sel: Boolean, accent: Color = Pr, mod: Modifier = Modifier, click: () -> Unit) {
    Box(mod.clip(R14).background(if (sel) accent else S1).border(1.dp, if (sel) accent else Line, R14).clickable(onClick = click).padding(14.dp, 10.dp), Alignment.Center) {
        T(s, if (sel) On else Tx, 13, FontWeight.Bold)
    }
}
@Composable fun Chip(s: String, fg: Color, mod: Modifier = Modifier) =
    Box(mod.clip(RoundedCornerShape(10.dp)).background(fg.copy(alpha = .16f)).padding(9.dp, 4.dp)) { T(s, fg, 11, FontWeight.Bold) }
@Composable fun Glyph(s: String, enabled: Boolean = true, click: () -> Unit) =
    Box(Modifier.size(40.dp).clip(CircleShape).background(S2).border(1.dp, Line, CircleShape).clickable(enabled = enabled, onClick = click), Alignment.Center) {
        T(s, if (enabled) Tx else Mu.copy(alpha = .35f), 20, FontWeight.Bold)
    }
@Composable fun Avatar(name: String, click: () -> Unit) {
    val ini = name.trim().split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "?" }
    Box(Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Pr, CA))).clickable(onClick = click), Alignment.Center) { T(ini, On, 15, FontWeight.Bold) }
}

// ---------- containers ----------
@Composable fun Panel(mod: Modifier = Modifier, click: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(
        mod.fillMaxWidth().clip(Shapes18).background(Brush.verticalGradient(listOf(S2, S1))).border(1.dp, Line.copy(alpha = .7f), Shapes18)
            .let { if (click != null) it.clickable(onClick = click) else it }.padding(16.dp),
        content = content
    )
@Composable fun Stat(value: String, label: String, color: Color, mod: Modifier = Modifier) =
    Column(mod.clip(R14).background(S1).border(1.dp, Line.copy(alpha = .7f), R14).padding(12.dp)) { T(value, color, 22, FontWeight.Bold); T(label, Mu, 11) }

@Composable fun Head(small: String, big: String, trailing: (@Composable () -> Unit)? = null) =
    Row(Modifier.fillMaxWidth().padding(20.dp, 16.dp, 20.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Cap(small); T(big, Tx, 28, FontWeight.Bold) }
        trailing?.invoke()
    }

@Composable fun Seg(opts: List<String>, sel: Int, mod: Modifier = Modifier.padding(16.dp, 8.dp), on: (Int) -> Unit) =
    Row(mod.fillMaxWidth().clip(Shapes18).background(S1).border(1.dp, Line, Shapes18).padding(4.dp), Arrangement.spacedBy(4.dp)) {
        opts.forEachIndexed { i, o ->
            Box(Modifier.weight(1f).clip(R14).background(if (i == sel) Pr else Color.Transparent).clickable { on(i) }.padding(vertical = 10.dp), Alignment.Center) {
                T(o, if (i == sel) On else Mu, 12, FontWeight.Bold)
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
    val cols = listOf(CS, CB, CA, CR)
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
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFF0B1226), Color(0xFF1B2C66))), cornerRadius = CornerRadius(24f * u, 24f * u))
    val cols = listOf(Color(0xFF7AA7FF), Color(0xFF6BE0B0), Color(0xFFFFC46B))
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
        Glyph("‹") { vm.selectDate(vm.date.minusDays(1)) }
        Column(Modifier.weight(1f).clickable(enabled = !isToday) { vm.selectDate(today) }, horizontalAlignment = Alignment.CenterHorizontally) {
            T(label, Tx, 16, FontWeight.Bold)
            T(if (isToday) "Today" else "History · tap to go to today", if (isToday) CA else CB, 11)
        }
        Glyph("›", enabled = !isToday) { vm.selectDate(vm.date.plusDays(1)) }
    }
}

@Composable fun ShiftTabs(vm: QipVm, counts: Map<Shift, Int>) {
    val now = Shifts.current(); val today = vm.date == Shifts.date()
    Row(Modifier.padding(16.dp, 12.dp).fillMaxWidth().clip(Shapes18).background(S1).border(1.dp, Line, Shapes18).padding(4.dp), Arrangement.spacedBy(4.dp)) {
        Shift.values().forEach { s ->
            val sel = vm.shift == s
            val tag = listOfNotNull(if (s == vm.profile.shift) "YOU" else null, if (today && s == now) "NOW" else null).joinToString(" · ")
            Column(
                Modifier.weight(1f).clip(R14).background(if (sel) Brush.verticalGradient(listOf(Pr, Pr2)) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
                    .clickable { vm.selectShift(s) }.padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                T(s.label, if (sel) On else Tx, 14, FontWeight.Bold)
                T("${counts[s] ?: 0} pt · ${s.range}", if (sel) On.copy(alpha = .75f) else Mu, 10)
                T(tag.ifBlank { " " }, if (sel) On else CA, 9, FontWeight.Bold)
            }
        }
    }
}

enum class Dest(val label: String) { HOME("Handover"), TASKS("Tasks"), INBOX("Inbox"), REPORT("Report") }

@Composable fun Dock(tab: Dest, badges: Map<Dest, Int>, on: (Dest) -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp, 16.dp, 12.dp).clip(shape).background(S2).border(1.dp, Line, shape).padding(6.dp),
        Arrangement.spacedBy(4.dp)
    ) {
        Dest.values().forEach { d ->
            val sel = d == tab; val n = badges[d] ?: 0
            Box(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (sel) S3 else Color.Transparent).clickable { on(d) }.padding(vertical = 11.dp), Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    T(d.label, if (sel) Pr else Mu, 12, if (sel) FontWeight.Bold else FontWeight.Normal)
                    if (n > 0) Box(Modifier.clip(CircleShape).background(if (d == Dest.INBOX) CS else Pr).padding(5.dp, 1.dp)) { T("$n", On, 10, FontWeight.Bold) }
                }
            }
        }
    }
}
