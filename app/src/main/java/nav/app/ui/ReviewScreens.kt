package nav.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nav.app.AppVm
import nav.app.PickMode
import nav.app.Screen
import nav.core.Flow
import nav.core.TripStats
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private fun clock(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

@Composable
fun ReviewScreen(vm: AppVm) {
    val trip = vm.review ?: return
    val st = remember(trip) { TripStats(trip) }
    val S = trip.samples
    if (S.size < 2) return
    val idx = vm.ridx.coerceIn(0, S.lastIndex)
    val cp = S[idx]
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val mapH = maxHeight * 0.45f
        Tap({ vm.goSearch() }, Modifier.statusBarsPadding().padding(top = 16.dp, start = 18.dp).heightIn(min = 44.dp).fadeUp(),
            RoundedCornerShape(999.dp), SolidColor(C.Panel), Color(0x1AFFFFFF)) {
            Row(Modifier.padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Ico(Icons.back, C.Mint, 20.dp); Text("Карта", style = T.base.copy(color = C.Mint))
            }
        }
        Column(Modifier.padding(top = mapH).fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Header with replay controls
            Column(Modifier.fillMaxWidth().glass(22.dp, SolidColor(C.Panel)).padding(horizontal = 16.dp, vertical = 14.dp).fadeUp(),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Text("Запись поездки", style = T.h(22))
                    val d0 = Date(trip.start)
                    Text(SimpleDateFormat("d MMMM", Locale("ru")).format(d0) + ", " + clock(trip.start), style = T.lbl)
                }
                Text((if (trip.simulated) "Симуляция · " else "") + trip.dest, style = T.base.copy(fontSize = 13.sp, color = C.Sub), modifier = Modifier.padding(top = 0.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tap({ vm.play(!vm.playing) }, Modifier.size(44.dp), CircleShape, SolidColor(C.Mint)) {
                        Ico(if (vm.playing) Icons.pause else Icons.play, C.Bg, 16.dp)
                    }
                    Slider(idx.toFloat(), { vm.scrub(it.roundToInt()) }, Modifier.weight(1f), valueRange = 0f..S.lastIndex.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = C.Mint, activeTrackColor = C.Mint, inactiveTrackColor = Color(0x26FFFFFF)))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val sec = cp.t.toInt()
                    Row { Text("Повтор: ", style = T.base.copy(fontSize = 13.sp, color = C.Sub)); Text("${sec / 60}:${(sec % 60).toString().padStart(2, '0')}", style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)); Text(" от старта", style = T.base.copy(fontSize = 13.sp, color = C.Sub)) }
                    Row { Text("${cp.v.roundToInt()}", style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)); Text(" км/ч", style = T.base.copy(fontSize = 13.sp, color = C.Sub)) }
                }
            }
            // Stat tiles
            Row(Modifier.fadeUp(60), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("В пути", "${st.tripMin}", "мин", clock(trip.start) + " → " + clock(trip.start + (trip.durationSec * 1000).toLong()), Modifier.weight(1f), onMap = true)
                StatTile("Расстояние", nav.core.Texts.km(trip.meters), "км", trip.via.ifBlank { null }?.let { "через $it" } ?: " ", Modifier.weight(1f), onMap = true)
            }
            Row(Modifier.fadeUp(60), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Средняя скорость", "${st.avg}", "км/ч", "в движении ${st.movingAvg} км/ч", Modifier.weight(1f), onMap = true)
                StatTile("Максимальная", "${st.maxV.roundToInt()}", "км/ч", "на ${st.maxAtMin} минуте", Modifier.weight(1f), onMap = true)
            }
            SpeedChart(st, idx)
            JamCard(st)
            ForecastCard(st)
        }
    }
}

@Composable
private fun SpeedChart(st: TripStats, idx: Int) {
    val S = st.trip.samples
    val tMax = st.trip.durationSec.coerceAtLeast(1.0)
    Column(Modifier.fillMaxWidth().glass(22.dp, SolidColor(C.Panel)).padding(16.dp).fadeUp(120)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text("Скорость", style = T.base.copy(fontWeight = FontWeight.SemiBold)); Text("до ${st.vScaleMax.roundToInt()} км/ч", style = T.lbl)
        }
        Canvas(Modifier.fillMaxWidth().height(118.dp).padding(top = 10.dp)) {
            val w = size.width
            val k = size.height / 118f
            fun x(t: Double) = (t / tMax * w).toFloat()
            fun y(v: Double) = ((100 - v / st.vScaleMax * 95) * k).toFloat()
            listOf(25f, 50f, 75f).forEach { drawLine(Color(0x12FFFFFF), Offset(0f, it * k), Offset(w, it * k), 1f) }
            val area = Path().apply { moveTo(0f, 100 * k); S.forEach { lineTo(x(it.t), y(it.v)) }; lineTo(w, 100 * k); close() }
            drawPath(area, tint(C.Mint, 0.14f))
            val ln = Path().apply { S.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.t), y(p.v)) else lineTo(x(p.t), y(p.v)) } }
            drawPath(ln, C.Mint, style = Stroke(2.2f * density, join = StrokeJoin.Round))
            for (i in 1 until S.size) {
                val c = flowColor(Flow.ofSpeed(S[i].v))
                drawRect(c, Offset(x(S[i - 1].t), 108 * k), androidx.compose.ui.geometry.Size(x(S[i].t) - x(S[i - 1].t) + 0.5f, 8 * k))
            }
            val cx = x(S[idx].t)
            drawLine(C.Text, Offset(cx, 0f), Offset(cx, size.height), 1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * density, 3 * density)))
            drawCircle(C.Text, 4.5f * density, Offset(cx, y(S[idx].v)))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0 мин", style = T.lbl.copy(fontSize = 11.sp)); Text("${(tMax / 120).roundToInt()} мин", style = T.lbl.copy(fontSize = 11.sp)); Text("${st.tripMin} мин", style = T.lbl.copy(fontSize = 11.sp))
        }
        Text("Полоса снизу: где вы ехали свободно, плотно и в пробке.", style = T.small, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun JamCard(st: TripStats) {
    val pct = st.pct
    Column(Modifier.fillMaxWidth().glass(22.dp, SolidColor(C.Panel)).padding(16.dp).fadeUp(180)) {
        Text("Время в пробках", style = T.base.copy(fontWeight = FontWeight.SemiBold))
        Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Flow.entries.forEach { f -> if (pct[f.ordinal] > 0) Box(Modifier.weight(pct[f.ordinal].toFloat()).height(14.dp).background(flowColor(f))) }
        }
        Row(Modifier.padding(top = 12.dp)) {
            listOf(Flow.FREE to "свободно", Flow.DENSE to "плотно", Flow.JAM to "пробка").forEach { (f, label) ->
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${(st.secByFlow[f.ordinal] / 60).roundToInt()} ", style = T.num(20))
                        Text("мин", style = T.base.copy(fontSize = 12.sp, color = C.Sub, fontWeight = FontWeight.Medium), modifier = Modifier.padding(bottom = 2.dp))
                    }
                    Text(label, style = T.lbl.copy(color = if (f == Flow.JAM) C.RedText else flowColor(f)))
                }
            }
        }
        Text("Без пробок дорога заняла бы около ${st.freeMin} мин. Пробки стоили вам ${st.lostMin} мин.",
            style = T.base.copy(fontSize = 13.sp, lineHeight = 19.sp, color = C.Body), modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun ForecastCard(st: TripStats) {
    val S = st.trip.samples
    val tMax = st.trip.durationSec.coerceAtLeast(1.0)
    val lo = (S.minOf { it.arr }.coerceAtMost(tMax)) - 60
    val hi = (S.maxOf { it.arr }.coerceAtLeast(tMax)) + 60
    Column(Modifier.fillMaxWidth().glass(22.dp, diag(tint(C.Peri, 0.14f), Color(0x0DFFFFFF)), under = C.Under).padding(16.dp).fadeUp(240)) {
        Text("Как менялся прогноз прибытия", style = T.base.copy(fontWeight = FontWeight.SemiBold))
        Canvas(Modifier.fillMaxWidth().height(80.dp).padding(top = 10.dp)) {
            val w = size.width; val k = size.height / 80f
            fun x(t: Double) = (t / tMax * w).toFloat()
            fun fy(a: Double) = ((75 - (a - lo) / (hi - lo) * 70) * k).toFloat()
            drawLine(Color(0x4DFFFFFF), Offset(0f, fy(tMax)), Offset(w, fy(tMax)), 1f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * density, 4 * density)))
            val p = Path().apply { S.forEachIndexed { i, s -> if (i == 0) moveTo(x(s.t), fy(s.arr)) else lineTo(x(s.t), fy(s.arr)) } }
            drawPath(p, C.Peri, style = Stroke(2.2f * density, join = StrokeJoin.Round))
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Row { Text("На старте: ", style = T.base.copy(fontSize = 13.sp, color = C.Sub)); Text(clock(st.trip.start + (S.first().arr * 1000).toLong()), style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)) }
            Row { Text("Факт: ", style = T.base.copy(fontSize = 13.sp, color = C.Sub)); Text(clock(st.trip.start + (tMax * 1000).toLong()), style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)) }
        }
        Text("Пунктир: реальное время прибытия. Линия: что навигатор обещал в каждый момент поездки.",
            style = T.small.copy(lineHeight = 17.sp), modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
fun SettingsScreen(vm: AppVm) {
    var tomtom by remember { mutableStateOf(vm.store.tomtomKey) }
    var here by remember { mutableStateOf(vm.store.hereKey) }
    var mapbox by remember { mutableStateOf(vm.store.mapboxKey) }
    var saved by remember { mutableStateOf(false) }
    var rec by remember { mutableStateOf(vm.store.recordByDefault) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState())
        .padding(horizontal = 12.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Tap({ vm.screen = Screen.SEARCH }, Modifier.padding(start = 6.dp).heightIn(min = 44.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Ico(Icons.back, C.Mint, 20.dp); Text("Готово", style = T.base.copy(color = C.Mint))
            }
        }
        Text("Настройки", style = T.h(28), modifier = Modifier.padding(start = 10.dp))

        Column(Modifier.fillMaxWidth().glass(22.dp, SolidColor(C.Panel)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Источники пробок", style = T.base.copy(fontWeight = FontWeight.SemiBold))
            Text("Навигатор спрашивает все источники с ключом одновременно и берёт по каждому участку медиану их скоростей. Чем больше источников, тем точнее прогноз. Ключи бесплатные и хранятся только на телефоне.",
                style = T.small.copy(lineHeight = 17.sp))
            KeyField("TomTom", "2500 запросов в день", tomtom, { tomtom = it }, "https://developer.tomtom.com/user/register")
            KeyField("HERE", "30 000 маршрутов в месяц", here, { here = it }, "https://platform.here.com/sign-up")
            KeyField("Mapbox", "100 000 маршрутов в месяц", mapbox, { mapbox = it }, "https://account.mapbox.com/auth/signup/")
            Tap({ vm.saveKeys(tomtom, here, mapbox); saved = true }, Modifier.fillMaxWidth().height(44.dp), RoundedCornerShape(12.dp), SolidColor(C.Mint)) {
                Text(if (saved) "Сохранено" else "Сохранить ключи", style = T.base.copy(color = C.Bg, fontWeight = FontWeight.Bold))
            }
            Text(if (vm.hasKey) "Живые пробки: " + vm.liveSources.joinToString(" + ") else "Сейчас демо-пробки: добавьте хотя бы один ключ",
                style = T.small.copy(color = if (vm.hasKey) C.Mint else C.Amber))
        }

        Column(Modifier.fillMaxWidth().glass(22.dp, SolidColor(C.Panel)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Мои места", style = T.base.copy(fontWeight = FontWeight.SemiBold))
            PlaceSetting("Дом", vm.home?.title, { vm.startPicking(PickMode.HOME) }, { vm.store.home = null; vm.home = null })
            PlaceSetting("Работа", vm.work?.title, { vm.startPicking(PickMode.WORK) }, { vm.store.work = null; vm.work = null })
        }

        Column(Modifier.fillMaxWidth().glass(22.dp, SolidColor(C.Panel)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Записывать поездки", style = T.base.copy(fontWeight = FontWeight.SemiBold))
                    Text("Поездки дольше 1 минуты сохраняются для разбора", style = T.small)
                }
                Switch(rec, { rec = it; vm.store.recordByDefault = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = C.Bg, checkedTrackColor = C.Mint, uncheckedTrackColor = Color(0x1AFFFFFF)))
            }
        }
        Text("Карта © OpenStreetMap contributors, OpenFreeMap, OpenMapTiles. Пробки и маршруты © TomTom, HERE, Mapbox. Запасные маршруты: OSRM, поиск: Photon.",
            style = T.small.copy(fontSize = 11.sp, lineHeight = 15.sp), modifier = Modifier.padding(horizontal = 10.dp))
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun PlaceSetting(label: String, value: String?, onSet: () -> Unit, onClear: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = T.lbl); Text(value ?: "не задан", style = T.base.copy(color = if (value == null) C.Sub else C.Text))
        }
        Tap(onSet, Modifier.height(36.dp), RoundedCornerShape(10.dp), SolidColor(tint(C.Mint, 0.14f)), tint(C.Mint, 0.4f)) {
            Text(if (value == null) "Задать" else "Изменить", style = T.small.copy(color = C.Mint, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(horizontal = 12.dp))
        }
        if (value != null) Tap(onClear, Modifier.size(36.dp), RoundedCornerShape(10.dp), SolidColor(Color(0x0FFFFFFF))) { Ico(Icons.close, C.Sub, 12.dp) }
    }
}

@Composable
private fun KeyField(name: String, limit: String, value: String, onChange: (String) -> Unit, signup: String) {
    var show by remember { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(name, style = T.base.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
            Text("  $limit", style = T.small, modifier = Modifier.weight(1f))
            Tap({ uri.openUri(signup) }) { Text("получить ключ", style = T.small.copy(color = C.Mint)) }
        }
        Row(Modifier.fillMaxWidth().height(46.dp).glass(14.dp, SolidColor(Color(0x0FFFFFFF))).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text("Вставьте ключ", style = T.base.copy(color = C.Sub))
                BasicTextField(value, onChange, singleLine = true, textStyle = T.base, cursorBrush = SolidColor(C.Mint),
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            }
            if (value.isNotEmpty()) Tap({ show = !show }, Modifier.padding(start = 8.dp)) { Text(if (show) "скрыть" else "показать", style = T.small.copy(color = C.Mint)) }
        }
    }
}
