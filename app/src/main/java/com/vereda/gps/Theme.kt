package com.vereda.gps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object C {
    val bg = Color(0xFF0D1B20)
    val panel = Color(0xFF14292F)
    val panel2 = Color(0xFF1A343C)
    val line = Color(0xFF2A4A55)
    val text = Color(0xFFE4F1EE)
    val mute = Color(0xFF8FB0AB)
    val flag = Color(0xFFFF4F8B)
    val flagInk = Color(0xFF2A0615)
    val ok = Color(0xFF5FD3A6)
    val warn = Color(0xFFF2C14E)
    val bad = Color(0xFFFF7A6B)
}

val Mono = FontFamily.Monospace
val Shape6 = RoundedCornerShape(6.dp)

@Composable
fun VeredaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.flag, onPrimary = C.flagInk,
            background = C.bg, onBackground = C.text,
            surface = C.panel, onSurface = C.text,
            surfaceVariant = C.panel2, onSurfaceVariant = C.mute,
            error = C.bad, outline = C.line
        ),
        content = content
    )
}

/** Tarjeta con borde, como las "placas" de la versión anterior. */
@Composable
fun Plate(
    modifier: Modifier = Modifier,
    title: String? = null,
    action: (@Composable () -> Unit)? = null,
    accent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(C.panel, Shape6)
            .border(BorderStroke(1.dp, if (accent) C.flag else C.line), Shape6)
            .padding(14.dp)
    ) {
        if (title != null || action != null) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title ?: "", color = C.mute, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (action != null) action()
            }
        }
        content()
    }
}

enum class BtnKind { Normal, Primary, Danger }

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, kind: BtnKind = BtnKind.Normal, small: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val bg = when (kind) { BtnKind.Primary -> C.flag; else -> C.panel2 }
    val fg = when (kind) { BtnKind.Primary -> C.flagInk; BtnKind.Danger -> C.bad; else -> C.text }
    val bd = when (kind) { BtnKind.Primary -> C.flag; BtnKind.Danger -> C.bad; else -> C.line }
    Box(
        modifier
            .background(if (enabled) bg else bg.copy(alpha = 0.4f), Shape6)
            .border(BorderStroke(1.dp, bd), Shape6)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (small) 12.dp else 10.dp, vertical = if (small) 8.dp else 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontSize = if (small) 14.sp else 18.sp, fontWeight = if (small) FontWeight.Medium else FontWeight.SemiBold)
    }
}

@Composable
fun SmallLink(text: String, onClick: () -> Unit) {
    Box(Modifier.border(BorderStroke(1.dp, C.line), RoundedCornerShape(4.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp)) {
        Text(text, color = C.text, fontSize = 13.sp)
    }
}

@Composable
fun Num(text: String, size: Int = 26, color: Color = C.text) {
    Text(text, color = color, fontFamily = Mono, fontSize = size.sp, fontWeight = FontWeight.SemiBold)
}

/* ------------------------- Diálogos ------------------------- */

@Composable
fun PromptDialog(title: String, initial: String, onDone: (String?) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = C.panel,
        title = { Text(title, color = C.text) },
        text = { OutlinedTextField(value = v, onValueChange = { v = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onDone(v.trim().ifEmpty { initial }) }) { Text("Guardar", color = C.flag) } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancelar", color = C.mute) } }
    )
}

@Composable
fun ConfirmDialog(message: String, confirm: String = "Aceptar", onResult: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onResult(false) },
        containerColor = C.panel,
        text = { Text(message, color = C.text) },
        confirmButton = { TextButton(onClick = { onResult(true) }) { Text(confirm, color = C.flag) } },
        dismissButton = { TextButton(onClick = { onResult(false) }) { Text("Cancelar", color = C.mute) } }
    )
}

class Opt(val id: String, val label: String, val desc: String)

@Composable
fun PickDialog(title: String, options: List<Opt>, current: String? = null, onPick: (String?) -> Unit) {
    AlertDialog(
        onDismissRequest = { onPick(null) },
        containerColor = C.panel,
        title = { Text(title, color = C.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { o ->
                    Column(
                        Modifier.fillMaxWidth()
                            .background(C.bg, Shape6)
                            .border(BorderStroke(1.dp, if (o.id == current) C.flag else C.line), Shape6)
                            .clickable { onPick(o.id) }
                            .padding(12.dp)
                    ) {
                        Text(o.label, color = C.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        if (o.desc.isNotEmpty()) Text(o.desc, color = C.mute, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { onPick(null) }) { Text("Cancelar", color = C.mute) } }
    )
}
