package korlibs.korge.fleks.logic.collision

import korlibs.korge.fleks.assets.data.WorldMapData
import korlibs.korge.fleks.components.Collision
import korlibs.korge.fleks.components.Motion
import korlibs.korge.fleks.components.Motion.Companion.BOUNCE
import korlibs.korge.fleks.components.Motion.Companion.EXPLOSION_SLIDING
import korlibs.korge.fleks.components.Motion.Companion.GROUND_WALKING
import korlibs.korge.fleks.components.Position
import korlibs.math.toIntFloor

class CollisionResolver(
    private val worldMapData: WorldMapData
) {
    // Check for divider of movement in X and Y direction
    private val guardMove = 0.01
}
