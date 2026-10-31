package com.juice.battery.widget

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.juice.battery.MainActivity
import com.juice.battery.data.WidgetItem
import com.juice.battery.juiceContainer

private val WidgetBg = Color(0xFF0B0F1A)
private val WidgetTrack = Color(0xFF1E2A40)
private val WidgetText = Color(0xFFEAF0FF)
private val WidgetMuted = Color(0xFF8F9BB8)
private val WidgetLime = Color(0xFFC8FF3D)
private val WidgetGreen = Color(0xFF3DFFA0)
private val WidgetAmber = Color(0xFFFFB443)
private val WidgetRed = Color(0xFFFF4D67)
private val WidgetViolet = Color(0xFFA98BFF)

private fun fixed(color: Color) = ColorProvider(day = color, night = color)

private fun levelColor(level: Int?): Color = when {
    level == null -> WidgetMuted
    level > 50 -> WidgetGreen
    level >= 20 -> WidgetAmber
    else -> WidgetRed
}

/** Home screen widget: every device with its battery, AirPods as L / R / case. */
class JuiceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val items = try {
            context.juiceContainer.repository.widgetItems()
        } catch (e: Exception) {
            Log.w("JuiceWidget", "Loading widget data failed", e)
            emptyList()
        }
        provideContent {
            WidgetContent(items)
        }
    }
}

class JuiceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = JuiceWidget()
}

object WidgetUpdater {
    suspend fun update(context: Context) {
        try {
            JuiceWidget().updateAll(context)
        } catch (e: Exception) {
            Log.w("WidgetUpdater", "Widget update failed", e)
        }
    }
}

@Composable
private fun WidgetContent(items: List<WidgetItem>) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetBg)
            .cornerRadius(24.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .clickable(actionStartActivity<MainActivity>())
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "⚡ Juice",
                style = TextStyle(color = fixed(WidgetLime), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            )
        }
        Spacer(modifier = GlanceModifier.height(6.dp))
        if (items.isEmpty()) {
            Text(
                text = "Open Juice to start monitoring",
                style = TextStyle(color = fixed(WidgetMuted), fontSize = 12.sp)
            )
        } else {
            items.take(6).forEach { item ->
                WidgetRow(item)
                Spacer(modifier = GlanceModifier.height(5.dp))
            }
        }
    }
}

@Composable
private fun WidgetRow(item: WidgetItem) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = item.name,
            maxLines = 1,
            style = TextStyle(
                color = fixed(if (item.connected) WidgetText else WidgetMuted),
                fontSize = 12.sp
            ),
            modifier = GlanceModifier.defaultWeight()
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        when (item.kind) {
            WidgetItem.Kind.AIRPODS -> {
                val parts = buildList {
                    add("L ${item.left?.let { "$it%" } ?: "—"}")
                    if (item.right != null || item.case != null) {
                        add("R ${item.right?.let { "$it%" } ?: "—"}")
                        add("Case ${item.case?.let { "$it%" } ?: "—"}")
                    }
                }.joinToString("  ")
                Text(
                    text = parts,
                    maxLines = 1,
                    style = TextStyle(color = fixed(levelColor(item.level)), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                )
            }

            WidgetItem.Kind.REMINDER -> {
                val days = item.daysSinceCharge
                Text(
                    text = when (days) {
                        null -> "Tap “Just charged”"
                        1 -> "1 day since charge"
                        else -> "$days days since charge"
                    },
                    maxLines = 1,
                    style = TextStyle(color = fixed(WidgetViolet), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                )
            }

            WidgetItem.Kind.LEVEL -> {
                val level = item.level ?: 0
                LevelBar(level)
                Spacer(modifier = GlanceModifier.width(6.dp))
                Text(
                    text = (if (item.charging) "⚡" else "") + "$level%",
                    maxLines = 1,
                    style = TextStyle(color = fixed(levelColor(level)), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                )
            }

            WidgetItem.Kind.UNKNOWN -> {
                Text(
                    text = "—",
                    style = TextStyle(color = fixed(WidgetMuted), fontSize = 12.sp)
                )
            }
        }
    }
}

@Composable
private fun LevelBar(level: Int) {
    val total = 44
    val filled = (total * level.coerceIn(0, 100) / 100).coerceAtLeast(2)
    Box(
        modifier = GlanceModifier
            .width(total.dp)
            .height(6.dp)
            .background(WidgetTrack)
            .cornerRadius(3.dp)
    ) {
        Box(
            modifier = GlanceModifier
                .width(filled.dp)
                .height(6.dp)
                .background(levelColor(level))
                .cornerRadius(3.dp)
        ) {}
    }
}
