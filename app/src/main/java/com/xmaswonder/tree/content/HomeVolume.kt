package com.xmaswonder.tree.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import kotlin.math.abs
import kotlin.math.min

private const val PANEL_ID = "xmas-panel"

// Design box the scene is authored in (see XmasScene).
private const val DESIGN_W = 1.0f
private const val DESIGN_H = 1.45f // includes room for the panel under the tree
private const val DESIGN_D = 0.85f

@Composable
fun HomeVolume() {
    val context = LocalContext.current
    var ui by remember { mutableStateOf(XmasUiState()) }
    val scene = remember { XmasScene() }
    val panel = panelSize(620.dp, Dp.Unspecified)

    DisposableEffect(scene) {
        scene.onStateChanged = { ui = it }
        onDispose { scene.destroy() }
    }

    // Per-frame animation on the main thread: Spatial component APIs are main-thread only,
    // and a background ECS System contended with taps and starved the UI thread (ANR).
    LaunchedEffect(scene) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) scene.tick((now - last) / 1_000_000_000f)
                last = now
            }
        }
    }

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(context, scene) {
                detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any()) { tap ->
                    scene.onTap(tap.targetEntity)
                }
            },
        attachments = {
            AttachmentPanel(
                id = PANEL_ID,
                size = panel,
                alignment = AttachmentPanelComponent.Alignment.CENTER,
            ) {
                ControlPanel(
                    ui = ui,
                    onLights = scene::toggleLights,
                    onSnow = scene::toggleSnow,
                    onGift = scene::openGift,
                    onReset = scene::reset,
                )
            }
        },
        initial = { content, attachments ->
            // Fit the design box into the actual SpatialView (origin = view centre, meters).
            val corner = content.convertPosition(
                Vector3(0f, 0f, 0f),
                ViewCoordinateSpace.Local,
                content.localSpatialCoordinateSpace,
            )
            val hx = abs(corner.x)
            val hy = abs(corner.y)
            val hz = abs(corner.z)
            val fit = if (hx > 0f && hy > 0f && hz > 0f) {
                min(2f * hx / DESIGN_W, min(2f * hy / DESIGN_H, 2f * hz / DESIGN_D)) * 0.95f
            } else {
                0.6f
            }
            scene.build()
            scene.root.transform().setScaleVector(Vector3(fit))
            // Lift the scene so the star stays in view; the panel sits below and in front of the snow disc.
            scene.root.transform().setPosition(Vector3(0f, 0.18f * fit, 0f))
            content.addEntity(scene.root)

            attachments.entity(PANEL_ID)?.let { panel ->
                panel.components[TransformComponent::class.java]
                    ?.setPosition(Vector3(0f, -0.62f * fit, 0.40f * fit))
                content.addEntity(panel)
            }
        },
    )
}

@Composable
private fun ControlPanel(
    ui: XmasUiState,
    onLights: () -> Unit,
    onSnow: () -> Unit,
    onGift: () -> Unit,
    onReset: () -> Unit,
) {
    PicoTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .backgroundMaterial(enable = true, style = Material.Regular)
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("圣诞奇境树 · 已挂彩球 ${ui.hung}/${ui.total}", style = PicoTheme.typography.titleMedium)
            Text(ui.message, style = PicoTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onLights) { Text(if (ui.lightsOn) "关灯" else "亮灯") }
                Button(onClick = onSnow) { Text(if (ui.snowing) "停雪" else "下雪") }
                Button(onClick = onGift) { Text("拆礼物") }
                Button(onClick = onReset) { Text("重来") }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "提示：点彩球挂上树 · 点星星亮灯 · 点树身下雪 · 点礼物拆惊喜",
                    style = PicoTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
