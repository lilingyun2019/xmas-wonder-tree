package com.xmaswonder.tree.content

import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System

/** Drives [XmasScene] animations once per frame from the ECS update loop. */
class XmasSystem : System() {
    override fun update(context: SceneUpdateContext) {
        super.update(context)
        active?.tick(context.deltaTime)
    }

    companion object {
        /** The scene currently on screen; set and cleared by [HomeVolume] on the main thread. */
        @Volatile
        var active: XmasScene? = null
    }
}
