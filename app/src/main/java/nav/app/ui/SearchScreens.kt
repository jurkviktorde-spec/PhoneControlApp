package nav.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import nav.app.AppVm
import nav.app.PickMode
import nav.core.Flow
import nav.core.Place
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ru = Locale("ru")

@Composable
fun SearchScreen(vm: AppVm) {
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        val date = SimpleDateFormat("EEEE, d MMMM", ru).format(Date()).replaceFirstChar { it.uppercase() }
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp).fadeUp()) {
            Text(date, style = T.lbl)
            Text(when (vm.pickMode) { PickMode.HOME -> "Где ваш дом?"; PickMode.WORK -> "Где ваша работа?"; else -> "Куда едем?" },
                style = T.h(28), modifier = Modifier.padding(top = 4.dp))
        }
        Tap({ vm.screen = nav.app.Screen.SETTINGS }, Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 18.dp).size(44.dp),
            RoundedCornerShape(999.dp), SolidColor(C.Panel), C.GlassLine) { Ico(Icons.gear, C.Sub, 20.dp) }

        // Search field
        Row(Modifier.padding(top = 96.dp, start = 18.dp, end = 18.dp).fillMaxWidth().height(52.dp)
            .glass(18.dp, SolidColor(C.Panel)).padding(horizontal = 16.dp).fadeUp(60),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Ico(Icons.search, C.Sub, 20.dp)
            Box(Modifier.weight(1f)) {
                if (vm.query.isEmpty()) Text(when (vm.pickMode) {
                    PickMode.HOME -> "Адрес дома"; PickMode.WORK -> "Адрес работы"; else -> "Адрес или место"
                }, style = T.base.copy(color = C.Sub, fontSize = 16.sp, fontWeight = FontWeight.Medium))
                BasicTextField(vm.query, vm::onQuery, singleLine = true,
                    textStyle = T.base.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(C.Mint), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth())
            }
            if (vm.query.isNotEmpty() || vm.pickMode != PickMode.NONE) Tap({ vm.onQuery(""); vm.pickMode = PickMode.NONE }, Modifier.size(32.dp)) { Ico(Icons.close, C.Sub, 14.dp) }
        }

        Row(Modifier.padding(top = 160.dp, start = 18.dp, end = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Pill({ vm.toggleTraffic() }, vm.trafficOn, Modifier.fadeUp(100)) {
                Dot(if (vm.trafficOn) C.Mint else C.Off); Text("Пробки", style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (vm.trafficOn) C.Text else C.Sub))
            }
            if (vm.lastTrip != null) Pill({ vm.openReview() }, true, Modifier.fadeUp(), tint(C.Red, 0.14f), tint(C.Red, 0.40f)) {
                Dot(C.Red); Text("Последняя поездка", style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
            }
        }

        SearchPanel(vm)
    }
}

@Composable
private fun BoxScope.SearchPanel(vm: AppVm) {
    Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()
        .padding(start = 12.dp, end = 12.dp, bottom = 14.dp).fillMaxWidth()
        .glass(26.dp, SolidColor(C.Panel)).padding(16.dp).fadeUp(120),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (vm.query.isBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickTile("Дом", Icons.home, C.Mint, vm.home == null && vm.pickMode != PickMode.HOME, Modifier.weight(1f)) { vm.pickHome() }
                QuickTile("Работа", Icons.work, C.Amber, vm.work == null && vm.pickMode != PickMode.WORK, Modifier.weight(1f)) { vm.pickWork() }
                QuickTile("Избранное", Icons.star, C.Lilac, false, Modifier.weight(1f), selected = vm.showFavs) { vm.toggleFavs() }
            }
        }
        val (title, items) = when {
            vm.query.isNotBlank() -> (if (vm.searching) "Ищу…" else vm.searchError ?: "Результаты") to vm.results
            vm.pickMode == PickMode.HOME -> "Найдите адрес дома в поиске выше" to emptyList()
            vm.pickMode == PickMode.WORK -> "Найдите адрес работы в поиске выше" to emptyList()
            vm.showFavs -> (if (vm.favorites.isEmpty()) "Избранное пусто: отметьте место звёздочкой" else "Избранное") to vm.favorites
            else -> (if (vm.recents.isEmpty()) "Недавние появятся после первой поездки" else "Недавние") to vm.recents
        }
        Text(title, style = T.lbl.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp))
        Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
            items.forEachIndexed { i, pl -> PlaceRow(pl, vm.distanceTo(pl), i > 0, if (vm.query.isNotBlank()) Icons.pin else if (vm.showFavs) Icons.star else Icons.clock) { vm.choose(pl) } }
        }
    }
}

@Composable
private fun QuickTile(label: String, icon: ImageVector, color: Color, unset: Boolean, modifier: Modifier, selected: Boolean = false, onClick: () -> Unit) {
    Tap(onClick, modifier.heightIn(min = 76.dp), RoundedCornerShape(18.dp),
        Brush.linearGradient(listOf(tint(color, 0.16f), Color(0x0AFFFFFF))), if (selected) color else Color(0x1AFFFFFF)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(vertical = 10.dp)) {
            IcoTile(icon, color, 34.dp, 20.dp)
            Text(label, style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
            if (unset) Text("задать", style = T.small.copy(fontSize = 11.sp, color = color))
        }
    }
}

@Composable
private fun PlaceRow(pl: Place, dist: String?, divider: Boolean, icon: ImageVector, onClick: () -> Unit) {
    val m = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    Column {
        if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
        Tap(onClick, m, RoundedCornerShape(0.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IcoTile(icon, C.Peri)
                Column(Modifier.weight(1f)) {
                    Text(pl.title, style = T.base.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(pl.sub.takeIf { it.isNotBlank() }, dist).joinToString(" · ")
                    if (sub.isNotBlank()) Text(sub, style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
                Ico(Icons.chevron, C.Sub, 13.dp)
            }
        }
    }
}

@Composable
fun PreviewScreen(vm: AppVm) {
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(top = 16.dp, start = 18.dp, end = 18.dp).fillMaxWidth().fadeUp(),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Tap({ vm.goSearch() }, Modifier.heightIn(min = 44.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Ico(Icons.back, C.Mint, 20.dp); Text("Поиск", style = T.base.copy(color = C.Mint))
                }
            }
            Pill({ vm.toggleTraffic() }, vm.trafficOn) {
                Dot(if (vm.trafficOn) C.Mint else C.Off); Text("Пробки", style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (vm.trafficOn) C.Text else C.Sub))
            }
        }
        Row(Modifier.padding(top = 64.dp, start = 22.dp, end = 18.dp).fillMaxWidth().fadeUp(60), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(if (vm.hasFix) "Из моего местоположения" else "От центра карты", style = T.lbl)
                Text(vm.dest?.title.orEmpty(), style = T.h(24), modifier = Modifier.padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val fav = vm.isFavorite(vm.dest)
            Tap({ vm.toggleFavorite() }, Modifier.size(44.dp), RoundedCornerShape(999.dp), SolidColor(C.Panel), C.GlassLine) {
                Ico(if (fav) Icons.starFilled else Icons.star, C.Lilac, 20.dp)
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
            .fillMaxWidth().glass(26.dp, SolidColor(C.Panel)).padding(16.dp).fadeUp(120),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Маршруты с учётом пробок", style = T.lbl.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(horizontal = 4.dp))
            when {
                vm.routing -> Text("Строю маршрут…", style = T.base.copy(color = C.Sub), modifier = Modifier.padding(4.dp))
                vm.routes.isEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(vm.routeError ?: "Маршрут не найден", style = T.base.copy(color = C.Amber), modifier = Modifier.padding(4.dp))
                    Tap({ vm.loadRoutes() }, Modifier.fillMaxWidth().height(44.dp), RoundedCornerShape(12.dp), SolidColor(Color(0x0FFFFFFF)), Color(0x24FFFFFF)) {
                        Text("Повторить", style = T.base.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
                else -> {
                    val best = vm.fastestIndex()
                    vm.routes.forEachIndexed { i, r -> RouteCard(vm.minutes(r), nav.core.Texts.km(r.length), r.viaName, vm.delayMin(r), i == best, i == vm.sel) { vm.sel = i } }
                    vm.routeError?.let { Text(it, style = T.small.copy(color = C.Amber), modifier = Modifier.padding(horizontal = 4.dp)) }
                    val first = vm.routes.first()
                    if (first.source == "demo") Text("Пробки демонстрационные: добавьте ключ TomTom, HERE или Mapbox в настройках",
                        style = T.small.copy(color = C.Amber), modifier = Modifier.padding(horizontal = 4.dp))
                    else Text("Пробки: " + first.sources.joinToString(" + ") { vm.pretty(it) }, style = T.small, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
            Legend()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tap({ vm.startNav(simulate = false) }, Modifier.weight(1f).height(54.dp), RoundedCornerShape(16.dp), SolidColor(if (vm.routes.isEmpty()) C.Off else C.Mint)) {
                    Text("Поехали", style = T.h(17).copy(color = C.Bg, letterSpacing = 0.sp))
                }
                Tap({ vm.startNav(simulate = true) }, Modifier.height(54.dp).width(120.dp), RoundedCornerShape(16.dp),
                    SolidColor(tint(C.Peri, 0.14f)), tint(C.Peri, 0.40f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Ico(Icons.sim, C.Peri, 18.dp); Text("Симуляция", style = T.base.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteCard(min: Int, km: String, via: String, delay: Int, fastest: Boolean, on: Boolean, onClick: () -> Unit) {
    Tap(onClick, Modifier.fillMaxWidth().heightIn(min = 72.dp), RoundedCornerShape(18.dp),
        if (on) Brush.linearGradient(listOf(tint(C.Mint, 0.16f), Color(0x0AFFFFFF))) else SolidColor(Color(0x0DFFFFFF)),
        if (on) C.Mint else Color(0x1FFFFFFF), 1.5.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("$min", style = T.num(26)); Text("мин", style = T.base.copy(fontSize = 13.sp, color = C.Sub), modifier = Modifier.padding(bottom = 4.dp))
                }
                Text(if (via.isBlank()) "$km км" else "$km км · через $via", style = T.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (fastest) Text("быстрее", style = T.base.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = C.Bg),
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(C.Mint).padding(horizontal = 10.dp, vertical = 4.dp))
                Text(if (delay > 0) "пробки +$delay мин" else "без пробок", style = T.base.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (delay > 0) C.Amber else C.Mint))
            }
        }
    }
}

@Composable
fun Legend() {
    Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        listOf(Flow.FREE to "свободно", Flow.DENSE to "плотно", Flow.JAM to "пробка").forEach { (f, t) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(14.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(flowColor(f)))
                Spacer(Modifier.width(6.dp)); Text(t, style = T.small)
            }
        }
    }
}

fun flowColor(f: Flow) = when (f) { Flow.FREE -> C.Mint; Flow.DENSE -> C.Amber; Flow.JAM -> C.Red }
