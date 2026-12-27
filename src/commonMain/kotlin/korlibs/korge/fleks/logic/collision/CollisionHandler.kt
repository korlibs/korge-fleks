package korlibs.korge.fleks.logic.collision

import korlibs.korge.fleks.assets.data.WorldMapData
import korlibs.korge.fleks.components.Collision
import korlibs.korge.fleks.components.DebugCollisionShapes
import korlibs.korge.fleks.components.Motion
import korlibs.korge.fleks.components.Position
import korlibs.korge.fleks.utils.CollisionUtils.debugSaveGridCell
import korlibs.korge.fleks.utils.CollisionUtils.debugSaveRatioLine
import korlibs.math.toIntCeil
import korlibs.math.toIntFloor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

const val NO_COLLISION_SLOPE = 0.0

/**
 * This class handles collision detection for the game. It probes horizontally and vertically for collision
 * against static level geometry, including slopes.
 *
 * 1. 4-Point Polygon/Quad for Level Cells:
 *    - getTileQuadPolygon(cx, cy, collisionIndex) generates a 4-point polygon (QuadPolygon with vertices
 *      P0, P1, P2, P3) for each level map cell to be queried.
 *    - For rectangular tiles (collisionIndex == 1), the standard 16.0 × 16.0 rectangle is created.
 *    - For slope tiles (e.g. collisionIndex 4, 5, etc.), the top or bottom corner vertices are constructed
 *      according to the values at the top, bottom, left and right edges of the cell. This allows representing
 *      arbitrary 4-corner polygons or triangles.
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
 */

/**
 * Helper 2D Point structure for quad polygon geometry.
 */
internal data class Point2D(val x: Double, val y: Double)

/**
 * 4-vertex polygon structure representing a level tile's collision shape.
 */
internal data class QuadPolygon(val p0: Point2D, val p1: Point2D, val p2: Point2D, val p3: Point2D)

/**
 * Result data class for ground proximity snap checks.
 */
internal data class GroundSnapResult(
    val hitVertical: Boolean,
    val hitEdgeIndexV: Int,
    val hitCollisionIndexV: Int,
    val hitCxV: Int,
    val hitCyV: Int,
    val minTY: Double
)

/**
 * This class handles collision detection for the game. It probes horizontally and vertically for collision
 * against static level geometry, including slopes.
 *
 * @property worldMapData The world map data containing level tile geometry and collision layout.
 */
class CollisionHandler(
    private val worldMapData: WorldMapData
) {
    internal val gridSize: Double = worldMapData.tileSize.toDouble()

    /**
     * Checks if a candidate tile cell (cy) is a wall relative to the entity's foot position (yPosInitialBottom).
     * A cell is a wall if its top boundary (cy * gridSize) is strictly above the entity's foot level.
     */
    internal fun isWallCell(cy: Int, yPosInitialBottom: Double): Boolean = (cy * gridSize) < yPosInitialBottom - 0.001

    /**
     * Constructs a 4-vertex quad polygon in world coordinates for a given tile cell.
     *
     * Supports standard 16.0 x 16.0 rectangular tiles (collisionIndex == 1) as well as sloped,
     * triangular, or 4-corner polygon tile shapes (collisionIndex 4, 5, etc.).
     */
    internal fun getTileQuadPolygon(cx: Int, cy: Int, collisionIndex: Int): QuadPolygon {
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
                val slopeTL = worldMapData.getCollisionSlopeTop(cx, cy, 0.0)       // Top left
                val slopeTR = worldMapData.getCollisionSlopeTop(cx, cy, gridSize)  // Top right
                val slopeBL = worldMapData.getCollisionSlopeBottom(cx, cy, 0.0)       // Bottom left
                val slopeBR = worldMapData.getCollisionSlopeBottom(cx, cy, gridSize)  // Bottom right

                val yTL = cellY + gridSize - slopeTL
                val yTR = cellY + gridSize - slopeTR
                val yBL = cellY + gridSize - slopeBL
                val yBR = cellY + gridSize - slopeBR

                QuadPolygon(
                    p0 = Point2D(cellX, yTL),                          // Slope Top-Left
                    p1 = Point2D(cellX + gridSize, yTR),               // Slope Top-Right
                    p2 = Point2D(cellX + gridSize, yBR),               // Bottom-Right
                    p3 = Point2D(cellX, yBL)                           // Bottom-Left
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
    internal fun segmentIntersection(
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

    internal fun addPointsAlongEdge(
        points: MutableList<Point2D>,
        x1: Double, y1: Double,
        x2: Double, y2: Double,
        maxSpacing: Double
    ) {
        val distance = max(abs(x2 - x1), abs(y2 - y1))
        if (distance <= maxSpacing) {
            points.add(Point2D(x1, y1))
            points.add(Point2D(x2, y2))
        } else {
            val numSegments = (distance / maxSpacing).toIntCeil()
            val stepX = (x2 - x1) / numSegments
            val stepY = (y2 - y1) / numSegments
            for (i in 0..numSegments) {
                points.add(Point2D(x1 + i * stepX, y1 + i * stepY))
            }
        }
    }

    /**
     * Generates sampling probe points along leading vertical, leading horizontal, and trailing bottom edges of bounding box.
     */
    internal fun generateProbePoints(
        xPosInitialLeft: Double,
        xPosInitialRight: Double,
        yPosInitialTop: Double,
        yPosInitialBottom: Double,
        xMovement: Double,
        yMovement: Double,
        isInSlopeTile: Boolean = false
    ): List<Point2D> {
        val rawCorners = mutableListOf<Point2D>()
        val xLeading = if (xMovement >= 0.0) xPosInitialRight else xPosInitialLeft
        val yLeading = if (yMovement >= 0.0) yPosInitialBottom else yPosInitialTop

        // 1. Leading vertical edge (probe for horizontal wall collision along the side)
        addPointsAlongEdge(rawCorners, xLeading, yPosInitialTop, xLeading, yPosInitialBottom, gridSize)

        // 2. Leading horizontal edge (probe for vertical floor/ceiling collision)
        addPointsAlongEdge(rawCorners, xPosInitialLeft, yLeading, xPosInitialRight, yLeading, gridSize)

        // 3. Trailing bottom edge (probe for ground/footing along bottom)
        addPointsAlongEdge(rawCorners, xPosInitialLeft, yPosInitialBottom, xPosInitialRight, yPosInitialBottom, gridSize)

        // 4. Top horizontal edge (probe for ceiling collision along top/head ONLY when moving UP or on a slope)
        if (yMovement < 0.0 || isInSlopeTile) {
            addPointsAlongEdge(rawCorners, xPosInitialLeft, yPosInitialTop, xPosInitialRight, yPosInitialTop, gridSize)
        }

        return rawCorners.distinct()
    }

    /**
     * Checks slope or solid floor ground proximity snap for foot corner.
     */
    internal fun checkGroundProximitySnap(
        cx: Int,
        cy: Int,
        collisionIndex: Int,
        xMovement: Double,
        yMovement: Double,
        positionComponent: Position,
        motionComponent: Motion,
        collisionComponent: Collision,
        wasGroundedLastFrame: Boolean
    ): GroundSnapResult? {
        // Ground proximity snap is ONLY for ground-walking entities (surfaceReactionY == Motion.WALKING)
        if (yMovement < 0.0 || collisionIndex == 0 || motionComponent.surfaceReactionY != Motion.WALKING) return null

        val footYInitial = positionComponent.y + positionComponent.offsetY + collisionComponent.rect.y + collisionComponent.rect.height
        // Tiles above the entity's initial foot level cannot be ground floor tiles under feet
        if ((cy + 1) * gridSize < footYInitial - 4.0) return null

        val xPosLeftMoved = positionComponent.x + xMovement + positionComponent.offsetX + collisionComponent.rect.x
        val xPosRightMoved = xPosLeftMoved + collisionComponent.rect.width

        var slopeL = 0.0
        var slopeR = 0.0
        worldMapData.getCollisionSlopeTop(cx, cy, 0.0) { s, _ -> slopeL = s }
        worldMapData.getCollisionSlopeTop(cx, cy, gridSize) { s, _ -> slopeR = s }
        val deltaSlope = slopeR - slopeL

        val cellLeft = cx * gridSize
        val cellRight = cellLeft + gridSize

        val footXMoved = if (deltaSlope > 0.0) min(xPosRightMoved, cellRight - 0.001) else if (deltaSlope < 0.0) max(xPosLeftMoved, cellLeft + 0.001) else (xPosLeftMoved + collisionComponent.rect.width * 0.5).coerceIn(cellLeft, cellRight)
        val footYMoved = footYInitial + yMovement

        if (collisionIndex != 1) {
            if (footXMoved >= cellLeft - 1.0 && footXMoved <= cellRight + 1.0 && wasGroundedLastFrame) {
                val xr = (footXMoved - cellLeft).coerceIn(0.0, gridSize)
                var slopeVal = NO_COLLISION_SLOPE
                worldMapData.getCollisionSlopeTop(cx, cy, xr) { s, _ -> slopeVal = s }
                val slopeGroundY = (cy + 1) * gridSize - slopeVal
                if (footYMoved >= slopeGroundY - 4.0 && footYMoved <= (cy + 1) * gridSize + 4.0) {
                    val tSnap = if (yMovement > 0.0) ((slopeGroundY - footYInitial) / yMovement).coerceIn(0.0, 1.0) else 0.0
                    return GroundSnapResult(
                        hitVertical = true,
                        hitEdgeIndexV = 0,
                        hitCollisionIndexV = collisionIndex,
                        hitCxV = cx,
                        hitCyV = cy,
                        minTY = tSnap
                    )
                }
            }
        } else if (worldMapData.getCollisionIndex(cx, cy - 1) == 0) {
            // Solid tile top surface proximity check (only for open floor tiles with air above, not solid filler under slopes).
            // Tile must be horizontally under the feet (overlapping feet span), not a side wall tile alongside the entity.
            val isFootOverSolidCell = (xPosLeftMoved < cellRight - 1.0) && (xPosRightMoved > cellLeft + 1.0)
            if (isFootOverSolidCell) {
                val solidGroundY = cy * gridSize
                val maxSubmerge = if (collisionComponent.isInSlopeTile) 2.0 else 0.0
                if (footYMoved >= solidGroundY - 4.0 && footYMoved <= solidGroundY + maxSubmerge) {
                    val tSnap = if (yMovement > 0.0) ((solidGroundY - footYInitial) / yMovement).coerceIn(0.0, 1.0) else 0.0
                    return GroundSnapResult(
                        hitVertical = true,
                        hitEdgeIndexV = 0,
                        hitCollisionIndexV = 1,
                        hitCxV = cx,
                        hitCyV = cy,
                        minTY = tSnap
                    )
                }
            }
        }
        return null
    }

    /**
     * Determines whether a specific quad edge should be skipped during ray-segment intersection testing.
     */
    internal fun shouldSkipEdge(
        cx: Int,
        cy: Int,
        edgeIdx: Int,
        collisionIndex: Int,
        isWall: Boolean,
        cornerX: Double,
        s1y: Double,
        cornerY: Double,
        yPosInitialTop: Double,
        yPosInitialBottom: Double,
        yMovement: Double,
        xMovement: Double,
        xPosInitialLeft: Double,
        xPosInitialRight: Double,
        isInSlopeTile: Boolean
    ): Boolean {
        val isHorizEdge = (edgeIdx == 1 || edgeIdx == 3)

        // Skip vertical side edges (Edge 1 & 3) for slope tiles (slopes are ground ramps, not walls)
        if (isHorizEdge && collisionIndex != 1) return true

        if (isHorizEdge) {
            // Direction checks: only hit walls facing the movement direction
            if (edgeIdx == 1 && xMovement >= 0.0) return true
            if (edgeIdx == 3 && xMovement <= 0.0) return true

            // Only the leading edge of the sprite should collide with horizontal walls.
            // If this sampling point is not on the leading vertical edge, skip it.
            // This prevents trailing/middle bottom points from getting stuck on exposed cliff edges when walking back onto the platform.
            val isLeadingPoint = if (xMovement < 0.0) {
                abs(cornerX - xPosInitialLeft) < 0.001
            } else if (xMovement > 0.0) {
                abs(cornerX - xPosInitialRight) < 0.001
            } else {
                false
            }
            if (!isLeadingPoint) return true

            // Skip vertical side edges if the cell is not a wall,
            // EXCEPT if it's an exposed wall (adjacent cell is empty).
            // This prevents toe stubbing on internal seams while allowing collisions with cliff walls.
            if (!isWall) {
                val isExposed = if (edgeIdx == 1) {
                    worldMapData.getCollisionIndex(cx + 1, cy) == 0
                } else { // edgeIdx == 3
                    worldMapData.getCollisionIndex(cx - 1, cy) == 0
                }
                if (!isExposed) return true
            }
        }

        // Skip vertical side edges (Edge 1 & 3) ONLY when standing on a slope tile AND probe point is at feet AND tile is an open platform top (air above) OR a slope above AND platform top is near foot level
        val maxStepUp = if (isInSlopeTile) 3.5 else 0.0
        if (maxStepUp > 0.0) {
            val tileAboveIndex = worldMapData.getCollisionIndex(cx, cy - 1)
            val isTileOpenTop = tileAboveIndex == 0
            val isTileSlopeAbove = tileAboveIndex != 0 && tileAboveIndex != 1
            val isNearFeetLevel = (cy * gridSize) >= yPosInitialBottom - maxStepUp
            if (isHorizEdge && cornerY >= yPosInitialBottom - 1.0 && (isTileOpenTop || isTileSlopeAbove) && isNearFeetLevel && s1y <= cy * gridSize + maxStepUp) return true
        }

        // Skip floor edge (Edge 0) when moving UP (jumping), if probe point is not on bottom edge (feet), or if tile above is not empty (internal wall seam)
        if (edgeIdx == 0 && (yMovement < 0.0 || cornerY < yPosInitialBottom - 1.0 || worldMapData.getCollisionIndex(cx, cy - 1) != 0)) return true

        // Skip ceiling edge (Edge 2) when moving DOWN (falling) unless on a slope, or if probe point is not on top edge (head)
        if (edgeIdx == 2 && (yMovement > 0.0 && !isInSlopeTile || cornerY > yPosInitialTop + 1.0)) return true

        return false
    }

    /**
     * Applies horizontal movement resolution, updates collision flags, and executes surface reaction X.
     */
    internal fun applyHorizontalResolution(
        xMovement: Double,
        minTX: Double,
        hitEdgeIndexH: Int,
        positionComponent: Position,
        motionComponent: Motion,
        collisionComponent: Collision,
        safetyMargin: Double = 0.001
    ) {
        val allowedFractionX = max(0.0, minTX - safetyMargin)
        positionComponent.x += xMovement * allowedFractionX
        if (hitEdgeIndexH == 3 || xMovement > 0.0) collisionComponent.right = true
        if (hitEdgeIndexH == 1 || xMovement < 0.0) collisionComponent.left = true
        collisionComponent.isInFrontOfWall = collisionComponent.left || collisionComponent.right

        when (motionComponent.surfaceReactionX) {
            Motion.STOP -> motionComponent.velocityX = 0.0
            Motion.EXPLOSION_SLIDING ->{
                motionComponent.velocityY *= 0.07
                motionComponent.velocityX *= 0.1
            }
            Motion.BOUNCE -> motionComponent.velocityX *= -1.0
        }
    }

    /**
     * Applies vertical movement resolution, grounding/slope snapping, and executes surface reaction Y.
     */
    internal fun applyVerticalResolution(
        yMovement: Double,
        xMovement: Double,
        minTY: Double,
        hitEdgeIndexV: Int,
        hitCollisionIndexV: Int,
        hitCxV: Int,
        hitCyV: Int,
        positionComponent: Position,
        motionComponent: Motion,
        collisionComponent: Collision,
        xPosInitialLeft: Double = positionComponent.x + positionComponent.offsetX + collisionComponent.rect.x,
        yPosInitialTop: Double = positionComponent.y + positionComponent.offsetY + collisionComponent.rect.y,
        safetyMargin: Double = 0.001
    ) {
        if (hitEdgeIndexV == 2) {
            collisionComponent.isCollidingAbove = true
            if (yMovement < 0.0) {
                // Upward movement / jumping into ceiling: move along 2D trajectory by allowedFractionY for both X and Y
                val allowedFractionY = max(0.0, minTY - safetyMargin)
                positionComponent.x = xPosInitialLeft - positionComponent.offsetX - collisionComponent.rect.x + xMovement * allowedFractionY
                positionComponent.y = yPosInitialTop - positionComponent.offsetY - collisionComponent.rect.y + yMovement * allowedFractionY
                if (xMovement > 0.0) collisionComponent.right = true
                if (xMovement < 0.0) collisionComponent.left = true
                collisionComponent.isInFrontOfWall = true
            } else if (xMovement != 0.0 && collisionComponent.isInSlopeTile) {
                // Horizontal movement on ground slope under ceiling: revert to valid standing position
                positionComponent.x = xPosInitialLeft - positionComponent.offsetX - collisionComponent.rect.x
                positionComponent.y = yPosInitialTop - positionComponent.offsetY - collisionComponent.rect.y
                if (xMovement > 0.0) collisionComponent.right = true
                if (xMovement < 0.0) collisionComponent.left = true
                collisionComponent.isInFrontOfWall = true
            } else {
                // Stationary under ceiling: clamp Y position below ceiling slope across head width
                val xPosLeft = positionComponent.x + positionComponent.offsetX + collisionComponent.rect.x
                val xPosRight = xPosLeft + collisionComponent.rect.width
                val xrLeft = (xPosLeft - hitCxV * gridSize).coerceIn(0.0, gridSize)
                val xrCenter = ((xPosLeft + xPosRight) * 0.5 - hitCxV * gridSize).coerceIn(0.0, gridSize)
                val xrRight = (xPosRight - hitCxV * gridSize).coerceIn(0.0, gridSize)

                val sLeft = worldMapData.getCollisionSlopeBottom(hitCxV, hitCyV, xrLeft)
                val sCenter = worldMapData.getCollisionSlopeBottom(hitCxV, hitCyV, xrCenter)
                val sRight = worldMapData.getCollisionSlopeBottom(hitCxV, hitCyV, xrRight)

                val minSlopeBottom = minOf(sLeft, sCenter, sRight)
                val cellCeilingBottomY = (hitCyV + 1) * gridSize - minSlopeBottom
                positionComponent.y = cellCeilingBottomY - positionComponent.offsetY - collisionComponent.rect.y
            }
            when (motionComponent.surfaceReactionY) {
                Motion.WALKING -> motionComponent.velocityY = 0.0
                Motion.STOP -> motionComponent.velocityY = 0.0
                Motion.EXPLOSION_SLIDING -> {
                    motionComponent.velocityY *= 0.07
                    motionComponent.velocityX *= 0.1
                }
                Motion.BOUNCE -> motionComponent.velocityY *= -1.0
            }
            return
        }

        val allowedFractionY = max(0.0, minTY - safetyMargin)
        positionComponent.y += yMovement * allowedFractionY

        if (hitEdgeIndexV == 0 || yMovement >= 0.0) {
            collisionComponent.isGrounded = true
            if (hitCollisionIndexV != 1 && hitCollisionIndexV != 0) {
                collisionComponent.isInSlopeTile = true

                var slopeL = 0.0
                var slopeR = 0.0
                worldMapData.getCollisionSlopeTop(hitCxV, hitCyV, 0.0) { s, _ -> slopeL = s }
                worldMapData.getCollisionSlopeTop(hitCxV, hitCyV, gridSize) { s, _ -> slopeR = s }
                val deltaSlope = slopeR - slopeL

                val vx = motionComponent.velocityX
                val isRunningUp = (deltaSlope > 0.0 && vx > 0.0) || (deltaSlope < 0.0 && vx < 0.0)
                val isRunningDown = (deltaSlope > 0.0 && (xMovement < 0.0 || vx < 0.0)) || (deltaSlope < 0.0 && (xMovement > 0.0 || vx > 0.0))

                val xPosLeft = positionComponent.x + positionComponent.offsetX + collisionComponent.rect.x
                val xPosRight = xPosLeft + collisionComponent.rect.width

                // The entity's flat bottom edge rests on top of the slope surface at the highest point under its bounding box:
                // xPosRight when slope rises to the right (deltaSlope > 0), xPosLeft when slope falls to the right (deltaSlope < 0)
                val footX = if (deltaSlope > 0.0) xPosRight else if (deltaSlope < 0.0) xPosLeft else xPosLeft + collisionComponent.rect.width * 0.5

                val footCx = (footX / gridSize).toIntFloor()
                val actualSlopeCx = if (worldMapData.getCollisionIndex(footCx, hitCyV) != 0) footCx else hitCxV

                val xr = (footX - actualSlopeCx * gridSize).coerceIn(0.0, gridSize)
                var slopeVal = NO_COLLISION_SLOPE
                worldMapData.getCollisionSlopeTop(actualSlopeCx, hitCyV, xr) { s, _ -> slopeVal = s }
                collisionComponent.slopeValue = slopeVal

                // Lift/adjust entity Y position directly to the slope surface height based on selected foot corner
                val isProjectile = motionComponent.surfaceReactionY != Motion.WALKING || motionComponent.surfaceReactionX != Motion.STOP
                if (!isProjectile) {
                    val targetSlopeY = (hitCyV + 1) * gridSize - collisionComponent.slopeValue - positionComponent.offsetY - collisionComponent.rect.y - collisionComponent.rect.height
                    positionComponent.y = targetSlopeY
                } else {
                    // For projectiles hitting a slope along a 2D trajectory: scale X by allowedFractionY so X stops at exact 2D impact point
                    positionComponent.x = xPosInitialLeft - positionComponent.offsetX - collisionComponent.rect.x + xMovement * allowedFractionY
                }

                collisionComponent.slopeSpeedFactor = if (isRunningUp) 0.8 else if (isRunningDown) 1.2 else 1.0
            } else if (hitCollisionIndexV == 1) {
                collisionComponent.isInSlopeTile = false
                collisionComponent.slopeValue = NO_COLLISION_SLOPE
                collisionComponent.slopeSpeedFactor = 1.0

                val isProjectile = motionComponent.surfaceReactionY != Motion.WALKING || motionComponent.surfaceReactionX != Motion.STOP
                if (!isProjectile) {
                    // Snap entity Y position directly to top of solid tile grid line
                    positionComponent.y = hitCyV * gridSize - positionComponent.offsetY - collisionComponent.rect.y - collisionComponent.rect.height
                } else {
                    // For projectiles hitting a solid tile top along a 2D trajectory: scale X by allowedFractionY so X stops at exact 2D impact point
                    positionComponent.x = xPosInitialLeft - positionComponent.offsetX - collisionComponent.rect.x + xMovement * allowedFractionY
                }
            }
        }

        if (hitEdgeIndexV == 2 || (yMovement < 0.0 && !collisionComponent.isGrounded)) {
            collisionComponent.isCollidingAbove = true
        }

        when (motionComponent.surfaceReactionY) {
            Motion.WALKING -> motionComponent.velocityY = 0.0
            Motion.STOP -> motionComponent.velocityY = 0.0
            Motion.EXPLOSION_SLIDING -> {
                motionComponent.velocityY *= 0.07
                motionComponent.velocityX *= 0.1
            }
            Motion.BOUNCE -> motionComponent.velocityY *= -1.0
        }
    }

    /**
     * Probes and resolves collision for a moved collision box against static level tile geometry
     * along the direct 2D movement trajectory.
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
        wasGroundedLastFrame: Boolean,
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

        // Calculate upward Y displacement if moving along a slope
        var dySlope = 0.0
        if (collisionComponent.isInSlopeTile && xMovement != 0.0) {
            val cxInitial = ((if (xMovement > 0.0) xPosInitialRight else xPosInitialLeft) / gridSize).toIntFloor()
            val cyInitial = (yPosInitialBottom / gridSize).toIntFloor()
            var slopeL = 0.0
            var slopeR = 0.0
            worldMapData.getCollisionSlopeTop(cxInitial, cyInitial, 0.0) { s, _ -> slopeL = s }
            worldMapData.getCollisionSlopeTop(cxInitial, cyInitial, gridSize) { s, _ -> slopeR = s }
            val deltaSlope = slopeR - slopeL
            if ((deltaSlope > 0.0 && xMovement > 0.0) || (deltaSlope < 0.0 && xMovement < 0.0)) {
                val footXStart = if (deltaSlope > 0.0) xPosInitialRight else xPosInitialLeft
                val footXEnd = footXStart + xMovement
                val xrStart = (footXStart - cxInitial * gridSize).coerceIn(0.0, gridSize)
                val xrEnd = (footXEnd - cxInitial * gridSize).coerceIn(0.0, gridSize)
                var sValStart = 0.0
                var sValEnd = 0.0
                worldMapData.getCollisionSlopeTop(cxInitial, cyInitial, xrStart) { s, _ -> sValStart = s }
                worldMapData.getCollisionSlopeTop(cxInitial, cyInitial, xrEnd) { s, _ -> sValEnd = s }
                dySlope = max(0.0, sValEnd - sValStart)
            }
        }

        val effectiveYMovement = yMovement - dySlope

        // Step 1: Swept bounding box of candidate tiles along the movement trajectory
        val left = min(xPosInitialLeft, xPosMovedLeft)
        val right = max(xPosInitialRight, xPosMovedRight)
        val top = min(yPosInitialTop, yPosMovedTop - dySlope)
        val bottom = max(yPosInitialBottom, yPosMovedBottom) + if (yMovement >= 0.0) gridSize else 0.0

        // Step 2: Select probe points along leading edges and corners in movement direction
        val corners = generateProbePoints(
            xPosInitialLeft, xPosInitialRight,
            yPosInitialTop, yPosInitialBottom,
            xMovement, effectiveYMovement,
            isInSlopeTile = collisionComponent.isInSlopeTile
        )

        // Draw line from s1 to s2 for debugging
        debugShapesComponent?.let {
            corners.forEach { corner ->
                val s1x = corner.x
                val s1y = corner.y
                val s2x = corner.x + xMovement
                val s2y = corner.y + effectiveYMovement
                debugSaveRatioLine(it, s1x, s1y, s2x, s2y)
            }
        }

        var minTX = 1.0
        var minTY = 1.0
        var hitHorizontal = false
        var hitVertical = false

        var hitEdgeIndexH = -1
        var hitEdgeIndexV = -1
        var hitCollisionIndexV = 0
        var hitCxV = 0
        var hitCyV = 0

        // Step 1 & 3: Iterate over candidate cells and check ray segment vs quad edge intersections
        worldMapData.processCollision(left, right, top, bottom) { cellX, cellY ->
            val cx = (cellX / gridSize).toIntFloor()
            val cy = (cellY / gridSize).toIntFloor()
            val collisionIndex = worldMapData.getCollisionIndex(cx, cy)

            if (collisionIndex != 0) {
                debugShapesComponent?.let { debugSaveGridCell(it, cx, cy, worldMapData.tileSize) }

                val snapResult = checkGroundProximitySnap(
                    cx, cy, collisionIndex, xMovement, yMovement,
                    positionComponent, motionComponent, collisionComponent,
                    wasGroundedLastFrame = wasGroundedLastFrame
                )
                if (snapResult != null) {
                    val isCurrentSlope = hitCollisionIndexV != 1 && hitCollisionIndexV != 0
                    val isNewSlope = snapResult.hitCollisionIndexV != 1 && snapResult.hitCollisionIndexV != 0
                    val footXForCell = if (xMovement >= 0.0) positionComponent.x + xMovement + positionComponent.offsetX + collisionComponent.rect.x + collisionComponent.rect.width else positionComponent.x + xMovement + positionComponent.offsetX + collisionComponent.rect.x
                    val targetFootCx = (footXForCell / gridSize).toIntFloor()
                    val isBetterSlope = isNewSlope && (!isCurrentSlope || cy < hitCyV || (cy == hitCyV && cx == targetFootCx))

                    if (!hitVertical || isBetterSlope || (!isCurrentSlope && snapResult.minTY <= minTY)) {
                        hitVertical = snapResult.hitVertical
                        hitEdgeIndexV = snapResult.hitEdgeIndexV
                        hitCollisionIndexV = snapResult.hitCollisionIndexV
                        hitCxV = snapResult.hitCxV
                        hitCyV = snapResult.hitCyV
                        minTY = snapResult.minTY
                    }
                }

                val cellLeft = cx * gridSize
                val cellRight = cellLeft + gridSize
                val overlapsHorizontally = (cellRight > xPosInitialLeft + 0.001) && (cellLeft < xPosInitialRight - 0.001)

                val isWall = isWallCell(cy, yPosInitialBottom)
                val isCeiling = overlapsHorizontally && (cy * gridSize <= yPosInitialTop + 1.0)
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
                    val s2y = corner.y + effectiveYMovement

                    for (edgeIdx in quadEdges.indices) {
                        if (shouldSkipEdge(
                                cx = cx,
                                cy = cy,
                                edgeIdx = edgeIdx,
                                collisionIndex = collisionIndex,
                                isWall = isWall,
                                cornerX = corner.x,
                                s1y = s1y,
                                cornerY = corner.y,
                                yPosInitialTop = yPosInitialTop,
                                yPosInitialBottom = yPosInitialBottom,
                                yMovement = yMovement,
                                xMovement = xMovement,
                                xPosInitialLeft = xPosInitialLeft,
                                xPosInitialRight = xPosInitialRight,
                                isInSlopeTile = collisionComponent.isInSlopeTile
                            )
                        ) continue

                        val (e1, e2) = quadEdges[edgeIdx]
                        val t = segmentIntersection(s1x, s1y, s2x, s2y, e1.x, e1.y, e2.x, e2.y)
                        if (t != null) {
                            val isVertEdge = (edgeIdx == 0 || edgeIdx == 2)
                            val isHorizEdge = (edgeIdx == 1 || edgeIdx == 3)
                            val isValidVertHit = (edgeIdx == 0 && (!isWall || collisionIndex != 1)) || (edgeIdx == 2 && isCeiling)
                            if (isHorizEdge && t <= minTX) {
                                minTX = t
                                hitHorizontal = true
                                hitEdgeIndexH = edgeIdx
                            }
                            if (isVertEdge && isValidVertHit && t <= minTY) {
                                var takeHit = false
                                if (t < minTY) {
                                    takeHit = true
                                } else {
                                    val footXForCell = if (xMovement >= 0.0) xPosInitialRight + xMovement else xPosInitialLeft + xMovement
                                    val targetFootCx = (footXForCell / gridSize).toIntFloor()
                                    val isNewTarget = cx == targetFootCx
                                    val isOldTarget = hitCxV == targetFootCx

                                    if (isNewTarget && !isOldTarget) {
                                        takeHit = true
                                    } else if (isNewTarget == isOldTarget) {
                                        if (cy < hitCyV && edgeIdx == 0) {
                                            takeHit = true
                                        } else if (cy > hitCyV && edgeIdx == 2) {
                                            takeHit = true
                                        } else if (cy == hitCyV && collisionIndex != 1 && hitCollisionIndexV == 1) {
                                            takeHit = true
                                        }
                                    }
                                }

                                if (takeHit) {
                                    minTY = t
                                    hitVertical = true
                                    hitEdgeIndexV = edgeIdx
                                    hitCollisionIndexV = collisionIndex
                                    hitCxV = cx
                                    hitCyV = cy
                                }
                            }
                        }
                    }
                }
            }
        }

        if (hitHorizontal) {
            applyHorizontalResolution(
                xMovement, minTX, hitEdgeIndexH,
                positionComponent, motionComponent, collisionComponent
            )
        } else {
            positionComponent.x += xMovement
        }

        if (hitVertical) {
            applyVerticalResolution(
                effectiveYMovement, xMovement, minTY,
                hitEdgeIndexV, hitCollisionIndexV, hitCxV, hitCyV,
                positionComponent, motionComponent, collisionComponent,
                xPosInitialLeft = xPosInitialLeft,
                yPosInitialTop = yPosInitialTop
            )
        } else {
            positionComponent.y += yMovement
        }

        val hitSlopeCeiling = if (collisionComponent.isInSlopeTile || collisionComponent.isCollidingAbove) {
            checkCeilingCollisionOnSlope(
                targetSlopeY = positionComponent.y,
                xPosInitialLeft = xPosInitialLeft,
                yPosInitialTop = yPosInitialTop,
                xMovement = xMovement,
                positionComponent = positionComponent,
                motionComponent = motionComponent,
                collisionComponent = collisionComponent
            )
        } else false

        return hitHorizontal || hitVertical || hitSlopeCeiling
    }

    /**
     * Checks if lifting or positioning the entity at its current/target Y position on a slope
     * causes its head/top edge to collide with a ceiling tile above.
     *
     * If a ceiling collision is detected:
     * - Restores [positionComponent.x] and [positionComponent.y] if horizontal movement pushed the entity into the ceiling wedge.
     * - Clamps [positionComponent.y] to the bottom of the lowest colliding ceiling tile when stationary.
     * - Sets [collisionComponent.isCollidingAbove] = true.
     * - Stops horizontal and vertical velocity for WALKING so the entity does not squeeze into the ceiling wedge.
     * - Returns true.
     */
    internal fun checkCeilingCollisionOnSlope(
        targetSlopeY: Double,
        xPosInitialLeft: Double,
        yPosInitialTop: Double,
        xMovement: Double,
        positionComponent: Position,
        motionComponent: Motion,
        collisionComponent: Collision
    ): Boolean {
        val headY = targetSlopeY + positionComponent.offsetY + collisionComponent.rect.y
        val footY = targetSlopeY + positionComponent.offsetY + collisionComponent.rect.y + collisionComponent.rect.height
        val xPosLeft = positionComponent.x + positionComponent.offsetX + collisionComponent.rect.x
        val xPosRight = xPosLeft + collisionComponent.rect.width

        val cxStart = (xPosLeft / gridSize).toIntFloor()
        val cxEnd = ((xPosRight - 0.001) / gridSize).toIntFloor()
        val headCy = (headY / gridSize).toIntFloor()
        val footCy = (footY / gridSize).toIntFloor()

        var maxCeilingBottomY = Double.NEGATIVE_INFINITY
        var hitCeiling = false

        for (cx in cxStart..cxEnd) {
            for (cy in (headCy - 1)..min(headCy, footCy - 1)) {
                val collisionIndex = worldMapData.getCollisionIndex(cx, cy)
                if (collisionIndex != 0) {
                    val xrLeft = (xPosLeft - cx * gridSize).coerceIn(0.0, gridSize)
                    val xrCenter = ((xPosLeft + xPosRight) * 0.5 - cx * gridSize).coerceIn(0.0, gridSize)
                    val xrRight = (xPosRight - cx * gridSize).coerceIn(0.0, gridSize)
                    val slopeBottomL = worldMapData.getCollisionSlopeBottom(cx, cy, xrLeft)
                    val slopeBottomC = worldMapData.getCollisionSlopeBottom(cx, cy, xrCenter)
                    val slopeBottomR = worldMapData.getCollisionSlopeBottom(cx, cy, xrRight)

                    val minSlopeBottom = minOf(slopeBottomL, slopeBottomC, slopeBottomR)
                    val cellCeilingBottomY = (cy + 1) * gridSize - minSlopeBottom

                    if (headY < cellCeilingBottomY - 0.001 && headY >= cy * gridSize) {
                        hitCeiling = true
                        if (cellCeilingBottomY > maxCeilingBottomY) {
                            maxCeilingBottomY = cellCeilingBottomY
                        }
                    }
                }
            }
        }

        if (hitCeiling) {
            collisionComponent.isCollidingAbove = true

            if (xMovement != 0.0) {
                // Revert movement so entity does not creep into the ceiling wedge
                positionComponent.x = xPosInitialLeft - positionComponent.offsetX - collisionComponent.rect.x
                positionComponent.y = yPosInitialTop - positionComponent.offsetY - collisionComponent.rect.y
                if (xMovement > 0.0) collisionComponent.right = true
                if (xMovement < 0.0) collisionComponent.left = true
                collisionComponent.isInFrontOfWall = true
            } else {
                positionComponent.y = maxCeilingBottomY - positionComponent.offsetY - collisionComponent.rect.y
            }

            motionComponent.velocityY = 0.0
            motionComponent.velocityX = 0.0
            return true
        }
        return false
    }
}
