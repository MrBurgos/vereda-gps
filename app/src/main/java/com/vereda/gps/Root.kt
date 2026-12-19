package com.vereda.gps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
fun VeredaRoot() {
    val tab by AppState.tab.collectAsState()
    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding()) {
        Header()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> PanelScreen()
                1 -> MapScreen()
                2 -> PointsScreen()
                else -> RoutesScreen()
            }
        }
        BottomBar(tab)
    }
}

@Composable
private fun Header() {
    val fix by Gps.fix.collectAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painterResource(R.drawable.logo), contentDescription = null, modifier = Modifier.size(32.dp).clip(RoundedCornerShape(7.dp)))
            Text("Vereda", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        val f = fix
        val color = when { f == null -> C.mute; f.acc <= 10f -> C.ok; f.acc <= 30f -> C.warn; else -> C.bad }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(color))
            Text(if (f == null) "Sin señal" else String.format(Locale.US, "±%.0f m", f.acc), color = C.mute, fontFamily = Mono, fontSize = 13.sp)
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
}

@Composable
private fun BottomBar(tab: Int) {
    val points by AppState.points.collectAsState()
    val routes by AppState.routes.collectAsState()
    Column(Modifier.fillMaxWidth().background(C.panel)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
        Row(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Tab("Panel", "", tab == 0, Modifier.weight(1f)) { AppState.tab.value = 0 }
            Tab("Mapa", "", tab == 1, Modifier.weight(1f)) { AppState.tab.value = 1 }
            Tab("Puntos", points.size.toString(), tab == 2, Modifier.weight(1f)) { AppState.tab.value = 2 }
            Tab("Rutas", routes.size.toString(), tab == 3, Modifier.weight(1f)) { AppState.tab.value = 3 }
        }
    }
}

@Composable
private fun Tab(label: String, count: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(if (selected) C.flag else C.panel))
        Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = if (selected) C.text else C.mute, fontSize = 15.sp)
            if (count.isNotEmpty()) Text(count, color = C.mute, fontFamily = Mono, fontSize = 12.sp)
        }
    }
}
