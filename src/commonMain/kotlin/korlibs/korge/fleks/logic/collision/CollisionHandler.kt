package korlibs.korge.fleks.logic.collision

import korlibs.korge.fleks.assets.data.WorldMapData
import korlibs.korge.fleks.components.Collision
import korlibs.korge.fleks.components.DebugCollisionShapes
import korlibs.korge.fleks.components.Motion
import korlibs.korge.fleks.components.Position
import korlibs.korge.fleks.utils.CollisionUtils.debugSaveGridCell
import korlibs.korge.fleks.utils.CollisionUtils.debugSaveRatioPointX
import korlibs.korge.fleks.utils.CollisionUtils.debugSaveRatioPointY
import korlibs.math.toIntFloor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

const val NO_COLLISION_SLOPE = 0.0

/**
 * Helper 2D Point structure for quad polygon geometry.
 */
private data class Point2D(val x: Double, val y: Double)

/**
 * 4-vertex polygon structure representing a level tile's collision shape.
 */
private data class QuadPolygon(val p0: Point2D, val p1: Point2D, val p2: Point2D, val p3: Point2D)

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
    private val collisionResolver = CollisionResolver(worldMapData)

    /**
     * Constructs a 4-vertex quad polygon in world coordinates for a given tile cell.
     *
     * Supports standard 16.0 x 16.0 rectangular tiles (collisionIndex == 1) as well as sloped,
     * triangular, or 4-corner polygon tile shapes (collisionIndex 4, 5, etc.).
     */
    private fun getTileQuadPolygon(cx: Int, cy: Int, collisionIndex: Int): QuadPolygon {
        val cellX = cx * gridSize
        val cellY = cy * gridSize

        return when (collisionIndex) {
            1 -> {
                // Solid 16.0 x 16.0 rectangular tile cell
                QuadPolygon(
                    p0 = Point2D(cellX, cellY),                        // Top-Left
                    p1 = Point2D(cellX + gridSize, cellY),             // Top-Right
                    p2 = Point2D(cellX + gridSize, cellY + gridSize),  // Bottom-Right
                    p3 = Point2D(cellX, cellY + gridSize)              // Bottom-Left
                )
            }
            else -> {
                // Slope or custom 4-corner polygon tile shape
                var slopeL = 0.0
                var slopeR = 0.0
                worldMapData.getCollisionSlope(cx, cy, 0.0) { s, _ -> slopeL = s }
                worldMapData.getCollisionSlope(cx, cy, gridSize) { s, _ -> slopeR = s }

                val yTL = cellY + gridSize - slopeL
                val yTR = cellY + gridSize - slopeR

                QuadPolygon(
                    p0 = Point2D(cellX, yTL),                          // Slope Top-Left
                    p1 = Point2D(cellX + gridSize, yTR),               // Slope Top-Right
                    p2 = Point2D(cellX + gridSize, cellY + gridSize),  // Bottom-Right
                    p3 = Point2D(cellX, cellY + gridSize)              // Bottom-Left
                )
            }
        }
    }

    /**
     * Calculates the 2D line segment intersection fraction t in [0..1] between ray segment [s1->s2]
     * and edge segment [e1->e2].
     *
     * Returns null if the segments do not intersect.
     */
    private fun segmentIntersection(
        s1x: Double, s1y: Double, s2x: Double, s2y: Double,
        e1x: Double, e1y: Double, e2x: Double, e2y: Double
    ): Double? {
        val ux = s2x - s1x
        val uy = s2y - s1y
        val wx = e2x - e1x
        val wy = e2y - e1y

        val denom = ux * wy - uy * wx
        if (abs(denom) < 1e-9) return null // Parallel or collinear

        val dx = e1x - s1x
        val dy = e1y - s1y

        val t = (dx * wy - dy * wx) / denom
        val s = (dx * uy - dy * ux) / denom

        return if (t in 0.0..1.0 && s in 0.0..1.0) t else null
    }

    /**
     * Probes and resolves collision for a moved collision box against static level tile geometry
     * along the direct 2D movement trajectory.
     *
     * 1. 4-Point Polygon/Quad for Level Cells:
     *    - getTileQuadPolygon(cx, cy, collisionIndex) generates a 4-point polygon (QuadPolygon with vertices
     *      P0, P1, P2, P3) for each level map cell to be queried.
     *    - For rectangular tiles (collisionIndex == 1), the standard 16.0 × 16.0 rectangle is created.
     *    - For slope tiles (e.g. collisionIndex 4, 5, etc.), the top corner vertices are constructed according
     *      to the height values at the left and right edges of the cell. This allows representing arbitrary
     *      4-corner polygons or triangles.
     * 2. Linear Movement of Leading Corners:
     *    - The leading corner points of the collision box are selected based on the movement direction
     *      (xMovement, yMovement).
     *    - For each leading corner, the movement from the start position to the target position forms a
     *      line segment (corresponding to f(x) = a · x + b).
     * 3. Ray/Segment Intersection Testing & Shortest Distance:
     *    - Using segmentIntersection, the line segments of the moving corners are checked against the 4 edges
     *      of the quad polygon of each candidate cell.
     *    - The minimum distance fraction tₘᵢₙ ∈ [0..1] is determined.
     * 4. Direct 2D Movement:
     *    - If an intersection is found, the object is moved directly in the 2D direction by the calculated
     *      factor (positionComponent.x += xMovement * allowedFraction,
     *      positionComponent.y += yMovement * allowedFraction).
     *
     * @param xMovement Horizontal movement delta for the sub-step in pixels.
     * @param yMovement Vertical movement delta for the sub-step in pixels.
     * @param positionComponent The position component containing entity world coordinates and offsets.
     * @param motionComponent The motion component containing velocity and surface reaction settings.
     * @param collisionComponent The collision component containing the bounding box rect and collision flags.
     * @param debugShapesComponent Optional component for visual debugging of probe points and checked grid cells.
     * @return `true` if a collision occurred and position was adjusted; `false` otherwise.
     */
    fun probeAndResolveCollision(
        xMovement: Double,
        yMovement: Double,
        positionComponent: Position,
        motionComponent: Motion,
        collisionComponent: Collision,
        debugShapesComponent: DebugCollisionShapes? = null
    ): Boolean {
        if (xMovement == 0.0 && yMovement == 0.0) return false

        val xPosInitialLeft = positionComponent.x + positionComponent.offsetX + collisionComponent.rect.x
        val xPosInitialRight = xPosInitialLeft + collisionComponent.rect.width
        val yPosInitialTop = positionComponent.y + positionComponent.offsetY + collisionComponent.rect.y
        val yPosInitialBottom = yPosInitialTop + collisionComponent.rect.height

        val xPosMovedLeft = xPosInitialLeft + xMovement
        val xPosMovedRight = xPosInitialRight + xMovement
        val yPosMovedTop = yPosInitialTop + yMovement
        val yPosMovedBottom = yPosInitialBottom + yMovement

        // Step 1: Swept bounding box of candidate tiles along the movement trajectory
        val left = min(xPosInitialLeft, xPosMovedLeft)
        val right = max(xPosInitialRight, xPosMovedRight)
        val top = min(yPosInitialTop, yPosMovedTop)
        val bottom = max(yPosInitialBottom, yPosMovedBottom)

        val isMovingRight = xMovement > 0.0
        val isMovingDown = yMovement > 0.0
        val xPosMovedLeadingEdge = if (isMovingRight) xPosMovedRight else xPosMovedLeft
        val yPosMovedLeadingEdge = if (isMovingDown) yPosMovedBottom else yPosMovedTop

        // Step 2: Select leading corners in movement direction
        val corners = mutableListOf<Point2D>()
        if (xMovement >= 0.0 && yMovement >= 0.0) { // Moving Right & Down
            corners.add(Point2D(xPosInitialRight, yPosInitialBottom)) // Bottom-Right (leading)
            corners.add(Point2D(xPosInitialRight, yPosInitialTop))    // Top-Right
            corners.add(Point2D(xPosInitialLeft, yPosInitialBottom))  // Bottom-Left
        } else if (xMovement >= 0.0 && yMovement < 0.0) { // Moving Right & Up
            corners.add(Point2D(xPosInitialRight, yPosInitialTop))    // Top-Right (leading)
            corners.add(Point2D(xPosInitialRight, yPosInitialBottom)) // Bottom-Right
            corners.add(Point2D(xPosInitialLeft, yPosInitialTop))     // Top-Left
        } else if (xMovement < 0.0 && yMovement >= 0.0) { // Moving Left & Down
            corners.add(Point2D(xPosInitialLeft, yPosInitialBottom))  // Bottom-Left (leading)
            corners.add(Point2D(xPosInitialRight, yPosInitialBottom)) // Bottom-Right
            corners.add(Point2D(xPosInitialLeft, yPosInitialTop))     // Top-Left
        } else { // Moving Left & Up
            corners.add(Point2D(xPosInitialLeft, yPosInitialTop))     // Top-Left (leading)
            corners.add(Point2D(xPosInitialRight, yPosInitialTop))    // Top-Right
            corners.add(Point2D(xPosInitialLeft, yPosInitialBottom))  // Bottom-Left
        }

        var minT = 1.0
        var hitOccurred = false
        var hitEdgeIndex = -1
        var hitCollisionIndex = 0
        var hitCx = 0
        var hitCy = 0

        // Step 1 & 3: Iterate over candidate cells and check ray segment vs quad edge intersections
        worldMapData.processCollision(left, right, top, bottom) { cellX, cellY, cellW, cellH ->
            val cx = (cellX / gridSize).toIntFloor()
            val cy = (cellY / gridSize).toIntFloor()
            val collisionIndex = worldMapData.getCollisionIndex(cx, cy)

            if (collisionIndex != 0) {
                debugShapesComponent?.let { debugSaveGridCell(it, cx, cy, worldMapData.tileSize) }

                val quad = getTileQuadPolygon(cx, cy, collisionIndex)
                val quadEdges = arrayOf(
                    Pair(quad.p0, quad.p1), // Edge 0: Top / Sloped edge
                    Pair(quad.p1, quad.p2), // Edge 1: Right edge
                    Pair(quad.p2, quad.p3), // Edge 2: Bottom edge
                    Pair(quad.p3, quad.p0)  // Edge 3: Left edge
                )

                for (corner in corners) {
                    val s1x = corner.x
                    val s1y = corner.y
                    val s2x = corner.x + xMovement
                    val s2y = corner.y + yMovement

                    for (edgeIdx in quadEdges.indices) {
                        val (e1, e2) = quadEdges[edgeIdx]
                        val t = segmentIntersection(s1x, s1y, s2x, s2y, e1.x, e1.y, e2.x, e2.y)
                        if (t != null && t < minT) {
                            minT = t
                            hitOccurred = true
                            hitEdgeIndex = edgeIdx
                            hitCollisionIndex = collisionIndex
                            hitCx = cx
                            hitCy = cy
                        }
                    }
                }
            }
        }

        // Step 4: Direct 2D movement update & collision resolution
        if (hitOccurred) {
            val safetyMargin = 0.001
            val allowedFraction = max(0.0, minT - safetyMargin)

            positionComponent.x += xMovement * allowedFraction
            positionComponent.y += yMovement * allowedFraction

            val hitIsVertical = (hitEdgeIndex == 0 || hitEdgeIndex == 2)
            val hitIsHorizontal = (hitEdgeIndex == 1 || hitEdgeIndex == 3)

            // Update direction collision flags based on hit edge and movement direction
            if (hitEdgeIndex == 1 || (xMovement > 0.0 && hitIsHorizontal)) collisionComponent.right = true
            if (hitEdgeIndex == 3 || (xMovement < 0.0 && hitIsHorizontal)) collisionComponent.left = true

            if (hitEdgeIndex == 0 || (yMovement >= 0.0 && hitIsVertical)) {
                collisionComponent.isGrounded = true
                if (hitCollisionIndex != 1 && hitCollisionIndex != 0) {
                    collisionComponent.isOnSlope = true
                    var slopeVal = NO_COLLISION_SLOPE
                    val xMid = (positionComponent.x + positionComponent.offsetX + collisionComponent.rect.x + collisionComponent.rect.width * 0.5) % gridSize
                    worldMapData.getCollisionSlope(hitCx, hitCy, xMid) { s, _ -> slopeVal = s }
                    collisionComponent.slopeValue = slopeVal

                    // Slope speed adjustment: determine if running UP or DOWN slope
                    var slopeL = 0.0
                    var slopeR = 0.0
                    worldMapData.getCollisionSlope(hitCx, hitCy, 0.0) { s, _ -> slopeL = s }
                    worldMapData.getCollisionSlope(hitCx, hitCy, gridSize) { s, _ -> slopeR = s }
                    val deltaSlope = slopeR - slopeL

                    val vx = motionComponent.velocityX
                    val isRunningUp = (deltaSlope > 0.0 && vx > 0.0) || (deltaSlope < 0.0 && vx < 0.0)
                    val isRunningDown = (deltaSlope > 0.0 && vx < 0.0) || (deltaSlope < 0.0 && vx > 0.0)

                    collisionComponent.slopeSpeedFactor = if (isRunningUp) 0.85 else if (isRunningDown) 1.15 else 1.0
                }
            }

            if (hitEdgeIndex == 2 || (yMovement < 0.0 && hitIsVertical)) {
                collisionComponent.isCollidingAbove = true
            }

            // Adjust velocity components based on surface reactions
            if (hitIsVertical) {
                when (motionComponent.surfaceReactionY) {
                    Motion.GROUND_WALKING -> motionComponent.velocityY = 0.0
                    Motion.EXPLOSION_SLIDING -> {
                        motionComponent.velocityY *= 0.07
                        motionComponent.velocityX *= 0.1
                    }
                    Motion.BOUNCE -> motionComponent.velocityY *= -1.0
                    Motion.DESTROY -> motionComponent.velocityY = 0.0
                }
            }

            if (hitIsHorizontal) {
                when (motionComponent.surfaceReactionX) {
                    Motion.GROUND_WALKING -> motionComponent.velocityX = 0.0
                    Motion.EXPLOSION_SLIDING -> {
                        motionComponent.velocityX *= 0.07
                        motionComponent.velocityY *= 0.1
                    }
                    Motion.BOUNCE -> motionComponent.velocityX *= -1.0
                    Motion.DESTROY -> motionComponent.velocityX = 0.0
                }
            }

            return true
        } else {
            positionComponent.x += xMovement
            positionComponent.y += yMovement
            return false
        }
    }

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
