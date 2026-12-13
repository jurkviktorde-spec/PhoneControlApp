package nav.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nav.app.AppVm
import nav.core.Eta
import nav.core.Texts
import nav.core.Turn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private fun hhmm(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

@Composable
fun NavScreen(vm: AppVm) {
    val r = vm.route ?: return
    val m = r.nextManeuver(vm.s)
    val toTurn = m.at - vm.s
    val isTurn = m.turn != Turn.ARRIVE
    val near = isTurn && toTurn < 500
    val close = isTurn && toTurn < 200
    val eta = Eta.remainingSec(r, vm.s, vm.vKmh)
    val remM = r.length - vm.s
    val total = vm.traveled + r.length

    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        // ---- maneuver card with waves ----
        Row(Modifier.padding(top = 18.dp, start = 12.dp, end = 12.dp).fillMaxWidth()
            .glass(22.dp, diag(tint(C.Mint, 0.20f), Color(0xC00A0F1E)), under = C.Under).padding(horizontal = 16.dp, vertical = 14.dp).fadeUp(),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            TurnBadge(m.turn, near, close)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(Texts.dist(if (isTurn) toTurn else remM), style = T.num(30, 800))
                Text(if (isTurn) m.text else "Прибытие: ${vm.dest?.title.orEmpty()}", style = T.base.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }

        // ---- current street and recording chips ----
        Row(Modifier.padding(top = 126.dp, start = 18.dp, end = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            val street = r.streetAt(vm.s)
            if (street.isNotBlank()) Row(Modifier.padding(top = 7.dp).widthIn(max = 190.dp).clip(RoundedCornerShape(999.dp)).background(C.Panel)
                .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(999.dp)).padding(horizontal = 11.dp, vertical = 6.dp)) {
                Text("Сейчас: ", style = T.base.copy(fontSize = 12.sp, color = C.Chip))
                Text(street, style = T.base.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else Spacer(Modifier.size(1.dp))
            RecChip(vm)
        }

        vm.toast?.let { msg ->
            Row(Modifier.padding(top = 172.dp, start = 12.dp, end = 12.dp).fillMaxWidth()
                .glass(22.dp, diag(tint(C.Amber, 0.22f), Color(0x990A0F1E)), under = C.Under).padding(horizontal = 14.dp, vertical = 12.dp).fadeUp(),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                IcoTile(Icons.warn, C.Amber, 30.dp, 16.dp, 10.dp)
                Text(msg, style = T.base.copy(fontSize = 14.sp, lineHeight = 20.sp))
            }
        }

        // ---- speed gauge, limit sign, recenter ----
        Column(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 18.dp, bottom = 222.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            vm.limitKmh?.let { LimitSign(it.roundToInt(), vm.vKmh > it + 3) }
            SpeedGauge(vm.vKmh, vm.limitKmh)
        }
        // Simulation card: why the virtual car drives like this right now.
        if (vm.simMode) {
            Column(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 12.dp, bottom = 222.dp).width(232.dp)
                .glass(22.dp, diag(tint(C.Peri, 0.18f), Color(0xBF12182C)), under = C.Under).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(C.Peri))
                    Text("Симуляция · ${vm.simMult}×", style = T.lbl.copy(color = C.Peri))
                }
                Text(vm.simWhy, style = T.base.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp))
                if (vm.simWhySub.isNotBlank()) Text(vm.simWhySub, style = T.small)
            }
        }
        if (!vm.following) Pill({ vm.following = true }, true, Modifier.align(Alignment.BottomStart).navigationBarsPadding()
            .padding(start = 18.dp, bottom = if (vm.simMode) 340.dp else 240.dp)) {
            Ico(Icons.target, C.Mint, 18.dp); Text("К машине", style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
        }

        // ---- bottom panel ----
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
            .fillMaxWidth().glass(26.dp, SolidColor(C.Panel)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(hhmm(vm.clockNow() + (eta * 1000).toLong()), style = T.num(26, color = C.Mint)); Text("прибытие", style = T.lbl)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${(eta / 60).roundToInt()}", style = T.num(26)); Text("мин", style = T.base.copy(fontSize = 13.sp, color = C.Sub), modifier = Modifier.padding(bottom = 4.dp))
                    }
                    Text("в пути ещё", style = T.lbl)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(Texts.km(remM), style = T.num(26)); Text("км", style = T.base.copy(fontSize = 13.sp, color = C.Sub), modifier = Modifier.padding(bottom = 4.dp))
                    }
                    Text("осталось", style = T.lbl)
                }
            }
            val progress = if (total > 0) ((vm.traveled + vm.s) / total).toFloat().coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x14FFFFFF))) {
                Box(Modifier.fillMaxWidth(progress).height(6.dp).clip(RoundedCornerShape(3.dp)).background(C.Mint))
            }
            val byCur = if (vm.vKmh < 3) "—" else "${(remM / 1000 / vm.vKmh * 60).roundToInt()} мин"
            Row {
                Text("По текущей скорости ", style = T.small); Text(byCur, style = T.small.copy(color = C.Text, fontWeight = FontWeight.SemiBold))
                Text(", с пробками ", style = T.small); Text("${(eta / 60).roundToInt()} мин", style = T.small.copy(color = C.Text, fontWeight = FontWeight.SemiBold))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (vm.simMode) {
                    Tap({ vm.addJam() }, Modifier.height(44.dp), RoundedCornerShape(12.dp), SolidColor(tint(C.Amber, 0.14f)), tint(C.Amber, 0.35f)) {
                        Text("+ Пробка", style = T.base.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.Amber), modifier = Modifier.padding(horizontal = 12.dp))
                    }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                        listOf(1, 2, 5, 10).forEach { k ->
                            val on = vm.simMult == k
                            Tap({ vm.simMult = k }, Modifier.size(44.dp), RoundedCornerShape(12.dp), SolidColor(if (on) C.Mint else Color(0x0DFFFFFF)), if (on) C.Mint else Color(0x1FFFFFFF)) {
                                Text("$k×", style = T.base.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (on) C.Bg else C.Chip))
                            }
                        }
                    }
                } else {
                    val upd = when {
                        !vm.hasKey -> "Пробки: демо, ключи в настройках"
                        vm.rerouting -> "Перестраиваю маршрут…"
                        else -> r.sources.joinToString(" + ") { vm.pretty(it) } + ", обновлено в ${hhmm(vm.trafficAt)}"
                    }
                    Text(upd, style = T.small, modifier = Modifier.weight(1f).padding(start = 4.dp))
                }
                Tap({ vm.endNav() }, Modifier.size(44.dp), RoundedCornerShape(12.dp), SolidColor(tint(C.Red, 0.14f)), tint(C.Red, 0.35f)) {
                    Ico(Icons.close, C.RedText, 16.dp)
                }
            }
        }
    }
}

/** Turn icon tile; mint waves from 500 m, faster amber waves and a nudge from 200 m. */
@Composable
private fun TurnBadge(turn: Turn, near: Boolean, close: Boolean) {
    val bg by animateColorAsState(if (close) tint(C.Amber, 0.28f) else tint(C.Mint, 0.22f), tween(400), label = "bg")
    val icoColor = if (close) C.Amber else C.Mint
    val nudge = rememberInfiniteTransition(label = "nudge").animateFloat(1f, 1.08f,
        infiniteRepeatable(tween(500, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "n")
    Box(Modifier.size(56.dp).scale(if (close) nudge.value else 1f), contentAlignment = Alignment.Center) {
        if (near) {
            val dur = if (close) 1000 else 1600
            for (k in 0 until 3) {
                val t = loop(dur, dur * k / 3)
                val eased = 1 - (1 - t) * (1 - t) * (1 - t)
                Box(Modifier.fillMaxSize().graphicsLayer { scaleX = 1 + 1.3f * eased; scaleY = 1 + 1.3f * eased; alpha = 0.75f * (1 - t) }
                    .border(2.dp, icoColor, RoundedCornerShape(16.dp)))
            }
        }
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(bg), contentAlignment = Alignment.Center) {
            val icon = when {
                turn == Turn.ARRIVE -> Icons.finish
                turn == Turn.UTURN -> Icons.uturn
                turn.isLeft -> Icons.left
                turn.isRight -> Icons.right
                else -> Icons.straight
            }
            Ico(icon, icoColor, if (turn == Turn.ARRIVE) 28.dp else 32.dp)
        }
    }
}

@Composable
private fun RecChip(vm: AppVm) {
    val on = vm.recOn
    val started = vm.elapsed >= 60
    val label = when {
        !on -> "Запись выкл"
        !started -> "Запись с 1 мин"
        else -> { val e = vm.elapsed.toInt(); "Запись ${e / 60}:${(e % 60).toString().padStart(2, '0')}" }
    }
    val blink = if (on && started) rememberInfiniteTransition(label = "rp").animateFloat(1f, 0.3f,
        infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "a").value else 1f
    Pill({ vm.toggleRec() }, on, onFill = tint(C.Red, 0.14f), onLine = tint(C.Red, 0.40f)) {
        Dot(if (!on) C.Off else if (!started) C.Amber else C.Red, 9.dp, Modifier.alpha(blink))
        Text(label, style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) C.Text else C.Sub))
    }
}

@Composable
private fun SpeedGauge(v: Double, limit: Double?) {
    Box(Modifier.size(84.dp).glass(42.dp, SolidColor(C.Panel)), contentAlignment = Alignment.Center) {
        // Red only above the current limit (+3 km/h tolerance, same as the limit sign); the ring fills to the limit.
        val col = if (limit != null && v > limit + 3) C.Red else C.Mint
        val full = maxOf(90.0, (limit ?: 0.0) * 1.3)
        Canvas(Modifier.fillMaxSize()) {
            val u = size.width / 84f
            val r = 34 * u
            val tl = Offset(42 * u - r, 42 * u - r)
            drawArc(Color(0x1AFFFFFF), 0f, 360f, false, tl, Size(2 * r, 2 * r), style = Stroke(6 * u))
            drawArc(col, -90f, (v.coerceAtMost(full) / full * 360).toFloat(), false, tl, Size(2 * r, 2 * r), style = Stroke(6 * u, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${v.roundToInt()}", style = T.num(24).copy(lineHeight = 24.sp))
            Text("км/ч", style = T.lbl.copy(fontSize = 10.sp))
        }
    }
}

@Composable
private fun LimitSign(kmh: Int, over: Boolean) {
    Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White).border(5.dp, Color(0xFFE5484D), CircleShape), contentAlignment = Alignment.Center) {
        Text("$kmh", style = T.num(if (kmh >= 100) 16 else 19, 800, if (over) Color(0xFFE5484D) else C.Bg))
    }
}

@Composable
fun ArrivedScreen(vm: AppVm) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
            .fillMaxWidth().glass(26.dp, diag(tint(C.Mint, 0.16f), Color(0xBF12182C)), under = C.Under).padding(18.dp).fadeUp(),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text(vm.dest?.title.orEmpty(), style = T.lbl)
                Text("Вы на месте", style = T.h(24), modifier = Modifier.padding(top = 4.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("В пути", "${vm.arrivedMin}", "мин", null, Modifier.weight(1f))
                StatTile("Средняя скорость", "${vm.arrivedAvg}", "км/ч", null, Modifier.weight(1f))
            }
            if (vm.justSaved) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Dot(C.Red); Text("Поездка записана: маршрут, скорость и пробки", style = T.base.copy(fontSize = 13.sp, color = C.Sub))
                }
                Tap({ vm.openReview() }, Modifier.fillMaxWidth().height(54.dp), RoundedCornerShape(16.dp), SolidColor(C.Mint)) {
                    Text("Смотреть запись поездки", style = T.h(17).copy(color = C.Bg, letterSpacing = 0.sp))
                }
            }
            Tap({ vm.goSearch() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), RoundedCornerShape(16.dp), SolidColor(Color(0x0FFFFFFF)), Color(0x24FFFFFF)) {
                Text("Новый маршрут", style = T.base.copy(fontWeight = FontWeight.SemiBold))
            }
        }
    }
}

@Composable
fun StatTile(label: String, value: String, unit: String, note: String?, modifier: Modifier = Modifier, onMap: Boolean = false) {
    Column(modifier.glass(18.dp, SolidColor(C.Glass), under = if (onMap) C.Under else Color.Transparent).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(label, style = T.lbl)
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = T.num(24)); Text(unit, style = T.base.copy(fontSize = 13.sp, color = C.Sub), modifier = Modifier.padding(bottom = 3.dp))
        }
        if (note != null) Text(note, style = T.small, modifier = Modifier.padding(top = 4.dp))
    }
}
