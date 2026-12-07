package korlibs.korge.fleks.logic.collision

import korlibs.korge.fleks.assets.data.WorldMapData
import korlibs.korge.fleks.components.DebugCollisionShapes
import korlibs.korge.fleks.utils.CollisionUtils.debugSaveGridCell
import korlibs.korge.fleks.utils.CollisionUtils.debugSaveRatioPointX
import korlibs.korge.fleks.utils.CollisionUtils.debugSaveRatioPointY
import korlibs.math.toIntFloor
import kotlin.math.max
import kotlin.math.min

const val NO_COLLISION_SLOPE = 0.0

/**
 * This class handles collision detection for the game. It probes horizontally and vertically for collision
 * against static level geometry, including slopes.
 *
 * @property worldMapData The world map data containing level tile geometry and collision layout.
 */
class CollisionHandler(
    private val worldMapData: WorldMapData
) {
    private val gridSize: Double = worldMapData.tileSize.toDouble()

    /**
     * Probes the horizontally leading edge of the moved collision box across [verticalSteps] sample points against static level geometry.
     *
     * Samples along the $Y$-axis from top-to-bottom (when moving down or stationary) or bottom-to-top (when moving up)
     * to check if any probed point intersects a solid tile cell in `worldMapData`.
     *
     * @param yPosTop Top boundary coordinate of the collision box.
     * @param yPosBottom Bottom boundary coordinate of the collision box.
     * @param xPosMovedLeadingEdge Target $X$-coordinate of the leading vertical edge after horizontal movement.
     * @param verticalSteps Number of vertical sub-step sample points along the leading edge.
     * @param debugShapesComponent Optional component for visual debugging of probe points and checked grid cells.
     * @return `true` if any probed point intersects a solid level tile; `false` otherwise.
     */
    fun probeCollisionHorizontally(
        yPosTop: Double,
        yPosBottom: Double,
        xPosMovedLeadingEdge: Double,
        verticalSteps: Int,
        isOnSlope: Boolean,
        debugShapesComponent: DebugCollisionShapes?
    ): Boolean {
        // Horizontal movement probe: sample y along the vertical leading edge (xPosMovedLeadingEdge)
        for (i in 0..verticalSteps) {
            // When we are on a slope do not sample the bottom probe position
            if (isOnSlope && i == 0) continue

            // Calculate the cell index and probe the cell for collision
            val yPosMovedProbe = max(yPosBottom - i * gridSize, yPosTop)
            val cxProbe = (xPosMovedLeadingEdge / gridSize).toIntFloor()
            val cyProbe = (yPosMovedProbe / gridSize).toIntFloor()

            debugShapesComponent?.let { debugSaveRatioPointX(it, xPosMovedLeadingEdge, yPosMovedProbe) }
            debugShapesComponent?.let { debugSaveGridCell(it, cxProbe, cyProbe, worldMapData.tileSize) }

            if (worldMapData.hasCollision(cxProbe, cyProbe)) return true
        }
        return false
    }

    /**
     * Probes the horizontally leading edge across [verticalSteps] sample points for non-grounded / airborne objects
     * against all static geometry including slope tile surfaces.
     *
     * @param yPosTop Top boundary coordinate of the collision box.
     * @param yPosBottom Bottom boundary coordinate of the collision box.
     * @param xPosMovedLeadingEdge Target $X$-coordinate of the leading vertical edge after horizontal movement.
     * @param verticalSteps Number of vertical sub-step sample points along the leading edge.
     * @param debugShapesComponent Optional component for visual debugging of probe points and checked grid cells.
     * @return `true` if any probed point intersects solid tiles or a sloped ground surface; `false` otherwise.
     */
    fun probeAirborneCollisionHorizontally(
        yPosTop: Double,
        yPosBottom: Double,
        xPosMovedLeadingEdge: Double,
        verticalSteps: Int,
        debugShapesComponent: DebugCollisionShapes? = null
    ): Boolean {
        for (i in 0..verticalSteps) {
            val yPosMovedProbe = min(yPosTop + i * gridSize, yPosBottom)
            val cxProbe = (xPosMovedLeadingEdge / gridSize).toIntFloor()
            val cyProbe = (yPosMovedProbe / gridSize).toIntFloor()

            debugShapesComponent?.let { debugSaveRatioPointX(it, xPosMovedLeadingEdge, yPosMovedProbe) }
            debugShapesComponent?.let { debugSaveGridCell(it, cxProbe, cyProbe, worldMapData.tileSize) }

            if (worldMapData.hasCollisionAtPoint(xPosMovedLeadingEdge, yPosMovedProbe)) return true
        }
        return false
    }

    /**
     * Probes the vertically leading edge across [horizontalSteps] sample points for non-grounded / airborne objects
     * against all static geometry including slope tile surfaces.
     *
     * @param xPosMovedLeft Left boundary $X$-coordinate of the moved collision box.
     * @param xPosMovedRight Right boundary $X$-coordinate of the moved collision box.
     * @param yPosMovedLeadingEdge Target $Y$-coordinate of the leading horizontal edge after vertical movement.
     * @param horizontalSteps Number of horizontal sub-step sample points along the leading edge.
     * @param debugShapesComponent Optional component for visual debugging of probe points and checked grid cells.
     * @return `true` if any probed point intersects solid tiles or a sloped ground surface; `false` otherwise.
     */
    fun probeAirborneCollisionVertically(
        xPosMovedLeft: Double,
        xPosMovedRight: Double,
        yPosMovedLeadingEdge: Double,
        horizontalSteps: Int,
        debugShapesComponent: DebugCollisionShapes? = null
    ): Boolean {
        for (i in 0..horizontalSteps) {
            val xPosMovedProbe = min(xPosMovedLeft + i * gridSize, xPosMovedRight)
            val cxProbe = (xPosMovedProbe / gridSize).toIntFloor()
            val cyProbe = (yPosMovedLeadingEdge / gridSize).toIntFloor()

            debugShapesComponent?.let { debugSaveRatioPointY(it, xPosMovedProbe, yPosMovedLeadingEdge) }
            debugShapesComponent?.let { debugSaveGridCell(it, cxProbe, cyProbe, worldMapData.tileSize) }

            if (worldMapData.hasCollisionAtPoint(xPosMovedProbe, yPosMovedLeadingEdge)) return true
        }
        return false
    }

    /**
     * Probes the vertically leading edge of the moved collision box across [horizontalSteps] sample points against static level geometry.
     *
     * Samples along the $X$-axis from left-to-right (when moving right or stationary) or right-to-left (when moving left)
     * to check if any probed point intersects a solid tile cell in `worldMapData`.
     *
     * @param xPosMovedLeft Left boundary $X$-coordinate of the moved collision box.
     * @param xPosMovedRight Right boundary $X$-coordinate of the moved collision box.
     * @param yPosMovedLeadingEdge Target $Y$-coordinate of the leading horizontal edge after vertical movement.
     * @param horizontalSteps Number of horizontal sub-step sample points along the leading edge.
     * @param debugShapesComponent Optional component for visual debugging of probe points and checked grid cells.
     * @return `true` if any probed point intersects a solid level tile; `false` otherwise.
     */
    fun probeCollisionVertically(
        xPosMovedLeft: Double,
        xPosMovedRight: Double,
        yPosMovedLeadingEdge: Double,
        horizontalSteps: Int,
        debugShapesComponent: DebugCollisionShapes? = null
    ): Boolean {
        // Vertical movement probe: sample x along the horizontal leading edge (yPosMovedLeadingEdge)
        // e.g. when the player is standing on a platform --> we collide here
        for (i in 0..horizontalSteps) {
            // Calculate the cell index and probe the cell for collision
            val xPosMovedProbe = min(xPosMovedLeft + i * gridSize, xPosMovedRight)
            val cxProbe = (xPosMovedProbe / gridSize).toIntFloor()
            val cyProbe = (yPosMovedLeadingEdge / gridSize).toIntFloor()

            debugShapesComponent?.let { debugSaveRatioPointY(it, xPosMovedProbe, yPosMovedLeadingEdge) }
            debugShapesComponent?.let { debugSaveGridCell(it, cxProbe, cyProbe, worldMapData.tileSize) }

            if (worldMapData.hasCollision(cxProbe, cyProbe)) return true
        }
        return false
    }

    /**
     * Probes for slope collision height at the horizontal midpoint of the leading horizontal edge.
     *
     * Selects the top or bottom leading edge based on vertical movement direction and queries
     * `worldMapData` for any slope value defined at that cell and sub-pixel position.
     *
     * @param yMovement Vertical movement delta for the sub-step in pixels.
     * @param xCollisionRectLeft Left boundary $X$-coordinate of the collision box.
     * @param xCollisionRectRight Right boundary $X$-coordinate of the collision box.
     * @param yCollisionRectTop Top boundary $Y$-coordinate of the collision box.
     * @param yCollisionRectBottom Bottom boundary $Y$-coordinate of the collision box.
     * @param debugShapesComponent Optional component for visual debugging of probe points and checked grid cells.
     * @param callback The collision slope height value and damp value are returned at the probed position through the callback.
     */
    fun probeHorizontalSlopes(
        yMovement: Double,
        xCollisionRectLeft: Double,
        xCollisionRectRight: Double,
        yCollisionRectTop: Double,
        yCollisionRectBottom: Double,
        debugShapesComponent: DebugCollisionShapes? = null,
        callback: (slopeValue: Double, dampingValue: Double) -> Unit
    ) {
        val xPosProbe = (xCollisionRectLeft + xCollisionRectRight) / 2.0
        val yPosProbe = if (yMovement < 0.0) yCollisionRectTop else yCollisionRectBottom  // Moving up - Y Axis inverted

        val cx: Int = (xPosProbe / gridSize).toIntFloor()
        val cy: Int = (yPosProbe / gridSize).toIntFloor()
        val xr: Double = xPosProbe % gridSize

        debugShapesComponent?.let { debugSaveRatioPointY(it, xPosProbe, yPosProbe) }

        worldMapData.getCollisionSlope(cx, cy, xr, callback)
    }

    /**
     * Probes for slope collision height beneath the collision box. Must be in the middle of the bottom
     * collision rect edge.
     *
     * @param xCollisionRectMiddle Target $X$-coordinate along the middle edge to probe.
     * @param yCollisionRectBottom Target $Y$-coordinate along the bottom edge to probe.
     * @return The slope height value at the probed position.
     */
    fun probeSlopeBeneath(
        xCollisionRectMiddle: Double,
        yCollisionRectBottom: Double,
        debugShapesComponent: DebugCollisionShapes? = null
    ): Double {
        val cx: Int = (xCollisionRectMiddle / gridSize).toIntFloor()
        val cy: Int = (yCollisionRectBottom / gridSize).toIntFloor()
        val xr: Double = xCollisionRectMiddle % gridSize

        debugShapesComponent?.let { debugSaveGridCell(it, cx, cy, worldMapData.tileSize)}

        var slopeBeneath = NO_COLLISION_SLOPE
        worldMapData.getCollisionSlope(cx, cy, xr) { slopeValue, _ -> slopeBeneath = slopeValue }
        return slopeBeneath
    }
}
