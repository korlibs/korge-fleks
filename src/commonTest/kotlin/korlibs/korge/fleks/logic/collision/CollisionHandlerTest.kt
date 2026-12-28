package korlibs.korge.fleks.logic.collision

import korlibs.image.bitmap.Bitmap32
import korlibs.image.bitmap.slice
import korlibs.korge.fleks.assets.AssetStore
import korlibs.korge.fleks.assets.data.gameObject.CollisionRect
import korlibs.korge.fleks.components.Collision.Companion.staticCollisionComponent
import korlibs.korge.fleks.components.Motion.Companion.EXPLOSION_SLIDING
import korlibs.korge.fleks.components.Motion.Companion.STOP
import korlibs.korge.fleks.components.Motion.Companion.WALKING
import korlibs.korge.fleks.components.Motion.Companion.staticMotionComponent
import korlibs.korge.fleks.components.Position.Companion.staticPositionComponent
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CollisionHandlerTest {

    private lateinit var assetStore: AssetStore
    private lateinit var handler: CollisionHandler

    @BeforeTest
    fun setUp() {
        assetStore = AssetStore()
        assetStore.worldMapData.init(
            worldWidth = 512.0,
            worldHeight = 512.0,
            gridVaniaWidth = 4,
            gridVaniaHeight = 4,
            chunkWidth = 16,
            chunkHeight = 16,
            tileSize = 16,
            collisionTiles = emptyList(),
            collisionShapesBitmapSlice = Bitmap32(1, 1).slice()
        )
        handler = CollisionHandler(assetStore.worldMapData)
    }

    @Test
    fun testIsWallCell() {
        // gridSize = 16.0
        // cy = 9 (top boundary = 144.0). yPosInitialBottom = 160.0 -> 144.0 < 159.999 -> true
        assertTrue(handler.isWallCell(9, 160.0), "Tile row 9 top (144) is above foot level (160), so it is a wall")

        // cy = 10 (top boundary = 160.0). yPosInitialBottom = 160.0 -> 160.0 < 159.999 -> false
        assertFalse(handler.isWallCell(10, 160.0), "Tile row 10 top (160) is at/below foot level (160), so it is not a wall")
    }

    @Test
    fun testGetTileQuadPolygonSolidTile() {
        val quad = handler.getTileQuadPolygon(1, 1, 1) // Solid 16x16 tile at (1,1) -> (16,16) to (32,32)
        assertEquals(Point2D(16.0, 16.0), quad.p0, "Top-Left vertex")
        assertEquals(Point2D(32.0, 16.0), quad.p1, "Top-Right vertex")
        assertEquals(Point2D(32.0, 32.0), quad.p2, "Bottom-Right vertex")
        assertEquals(Point2D(16.0, 32.0), quad.p3, "Bottom-Left vertex")
    }

    @Test
    fun testSegmentIntersection() {
        // Parallel segments -> null
        assertNull(
            handler.segmentIntersection(0.0, 0.0, 10.0, 0.0, 0.0, 5.0, 10.0, 5.0),
            "Parallel segments should not intersect"
        )

        // Intersecting perpendicular segments at mid (5,5)
        val t = handler.segmentIntersection(5.0, 0.0, 5.0, 10.0, 0.0, 5.0, 10.0, 5.0)
        assertNotNull(t, "Perpendicular intersecting segments should return fraction t")
        assertEquals(0.5, t, 0.001, "Intersection parameter t should be 0.5")

        // Non-overlapping perpendicular segments -> null
        assertNull(
            handler.segmentIntersection(5.0, 0.0, 5.0, 3.0, 0.0, 5.0, 10.0, 5.0),
            "Non-overlapping segments should return null"
        )
    }

    @Test
    fun testAddPointsAlongEdge() {
        val pointsShort = mutableListOf<Point2D>()
        handler.addPointsAlongEdge(pointsShort, 0.0, 0.0, 10.0, 0.0, 16.0)
        assertEquals(2, pointsShort.size, "Distance <= maxSpacing should add 2 endpoints")
        assertEquals(Point2D(0.0, 0.0), pointsShort[0])
        assertEquals(Point2D(10.0, 0.0), pointsShort[1])

        val pointsLong = mutableListOf<Point2D>()
        handler.addPointsAlongEdge(pointsLong, 0.0, 0.0, 32.0, 0.0, 16.0)
        assertEquals(3, pointsLong.size, "Distance 32.0 with maxSpacing 16.0 should produce 3 points")
        assertEquals(Point2D(0.0, 0.0), pointsLong[0])
        assertEquals(Point2D(16.0, 0.0), pointsLong[1])
        assertEquals(Point2D(32.0, 0.0), pointsLong[2])
    }

    @Test
    fun testGenerateProbePoints() {
        val points = handler.generateProbePoints(
            xPosInitialLeft = 10.0,
            xPosInitialRight = 26.0,
            yPosInitialTop = 10.0,
            yPosInitialBottom = 26.0,
            xMovement = 2.0,
            yMovement = 2.0
        )

        assertTrue(points.isNotEmpty(), "Probe points should not be empty")
        // Check leading right edge points (26.0, 10.0) and (26.0, 26.0) are present
        assertTrue(points.contains(Point2D(26.0, 10.0)), "Should contain top leading right corner")
        assertTrue(points.contains(Point2D(26.0, 26.0)), "Should contain bottom leading right corner")
    }

    @Test
    fun testShouldSkipEdge() {
        // Floor edge (Edge 0) when moving UP (yMovement < 0) -> true (skip)
        assertTrue(
            handler.shouldSkipEdge(
                cx = 1, cy = 1, edgeIdx = 0, collisionIndex = 1, isWall = false,
                s1y = 20.0, cornerY = 20.0, yPosInitialTop = 10.0, yPosInitialBottom = 20.0,
                yMovement = -2.0, isInSlopeTile = false
            ),
            "Floor edge 0 should be skipped when moving UP"
        )

        // Ceiling edge (Edge 2) when moving DOWN (yMovement > 0) -> true (skip)
        assertTrue(
            handler.shouldSkipEdge(
                cx = 1, cy = 1, edgeIdx = 2, collisionIndex = 1, isWall = false,
                s1y = 10.0, cornerY = 10.0, yPosInitialTop = 10.0, yPosInitialBottom = 20.0,
                yMovement = 2.0, isInSlopeTile = false
            ),
            "Ceiling edge 2 should be skipped when moving DOWN"
        )

        // Floor edge (Edge 0) for foot corner moving DOWN -> false (do not skip)
        assertFalse(
            handler.shouldSkipEdge(
                cx = 1, cy = 1, edgeIdx = 0, collisionIndex = 1, isWall = false,
                s1y = 20.0, cornerY = 20.0, yPosInitialTop = 10.0, yPosInitialBottom = 20.0,
                yMovement = 2.0, isInSlopeTile = false
            ),
            "Floor edge 0 should NOT be skipped for foot corner moving DOWN"
        )
    }

    @Test
    fun testShouldSkipEdgeMiddleWallTileNotSkipped() {
        // Middle wall tile (cy = 8, top = 128) on a 3-tile high wall:
        // Head is at s1y = 131.0, feet are at 160.0.
        // Even though s1y (131.0) is near cy * 16 (128.0 + 3.5 = 131.5), cy * 16 (128.0) is NOT near feet (160.0),
        // so vertical side edge (Edge 3) MUST NOT be skipped!
        assertFalse(
            handler.shouldSkipEdge(
                cx = 1, cy = 8, edgeIdx = 3, collisionIndex = 1, isWall = true,
                s1y = 131.0, cornerY = 131.0, yPosInitialTop = 131.0, yPosInitialBottom = 160.0,
                yMovement = -1.0, isInSlopeTile = false
            ),
            "Middle wall tile side edge (Edge 3) must NOT be skipped for a probe point near head level"
        )
    }

    @Test
    fun testApplyHorizontalResolution() {
        val pos = staticPositionComponent { x = 100.0; y = 100.0 }
        val motion = staticMotionComponent { velocityX = 50.0; surfaceReactionX = STOP }
        val collision = staticCollisionComponent {}

        handler.applyHorizontalResolution(
            xMovement = 10.0,
            minTX = 0.5,
            hitEdgeIndexH = 3, // Hit left edge of wall on right
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            safetyMargin = 0.001
        )

        // pos.x should be 100.0 + 10.0 * (0.5 - 0.001) = 100.0 + 4.99 = 104.99
        assertEquals(104.99, pos.x, 0.001, "Position X should be clamped by allowedFractionX")
        assertTrue(collision.right, "Right collision flag should be set")
        assertTrue(collision.isInFrontOfWall, "isInFrontOfWall flag should be set")
        assertEquals(0.0, motion.velocityX, "velocityX should be zeroed for GROUND_WALKING")
    }

    @Test
    fun testApplyVerticalResolutionSolidFloor() {
        val pos = staticPositionComponent { x = 100.0; y = 140.0; offsetY = 0.0 }
        val motion = staticMotionComponent { velocityY = 50.0; surfaceReactionY = WALKING; surfaceReactionX = STOP }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 16.0, 16.0)
        }

        handler.applyVerticalResolution(
            yMovement = 10.0,
            xMovement = 0.0,
            minTY = 0.5,
            hitEdgeIndexV = 0, // Hit top edge of floor tile at row 10 (cy = 10, y = 160)
            hitCollisionIndexV = 1,
            hitCxV = 5,
            hitCyV = 10,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            safetyMargin = 0.001
        )

        assertTrue(collision.isGrounded, "isGrounded should be true")
        assertFalse(collision.isInSlopeTile, "isInSlopeTile should be false for solid tile")
        assertEquals(160.0 - 16.0, pos.y, 0.001, "Position Y should snap directly to top of solid floor tile")
        assertEquals(0.0, motion.velocityY, "velocityY should be zeroed for GROUND_WALKING")
    }

    @Test
    fun testProbeAndResolveCollisionZeroMovement() {
        val pos = staticPositionComponent { x = 10.0; y = 10.0 }
        val motion = staticMotionComponent {}
        val collision = staticCollisionComponent {}

        val result = handler.probeAndResolveCollision(0.0, 0.0, pos, motion, collision, true)
        assertFalse(result, "Zero movement should return false and not resolve")
    }

    private fun setTileCollisionIndex(cx: Int, cy: Int, collisionIndex: Int) {
        val chunkWidth = 16
        val chunkHeight = 16
        val tileMapData = MutableList(chunkWidth * chunkHeight) { mutableListOf<Int>() }
        val tileIdx = (cx % chunkWidth) + (cy % chunkHeight) * chunkWidth
        tileMapData[tileIdx].add(collisionIndex shl 20)

        assetStore.worldMapData.chunkGridVania[0, 0] = 0
        val chunkAssetInfo = korlibs.korge.fleks.assets.data.ChunkAssetInfo(
            chunkX = 0,
            chunkY = 0,
            chunkTop = -1,
            chunkBottom = -1,
            chunkLeft = -1,
            chunkRight = -1,
            levelMaps = mapOf("default" to korlibs.korge.fleks.assets.data.ChunkAssetInfo.TileMapInfo(speedFactor = 1f, stackedTileMapData = tileMapData))
        )
        assetStore.worldMapData.chunkLookUpTable[0] = chunkAssetInfo
    }

    @Test
    fun testSideWallCollisionWhenFallingBelowEdge() {
        // Setup solid platform tile at (5, 10) -> x: [80..96], y: [160..176]
        setTileCollisionIndex(cx = 5, cy = 10, collisionIndex = 1)

        // Sprite is to the right of the platform at x = 98.0
        // Feet are at y = 161.5 (1.5 pixels BELOW top of platform at 160.0)
        // Sprite bounding box: width = 16, height = 16.
        // Top = 145.5, Bottom = 161.5, Left = 98.0, Right = 114.0
        val pos = staticPositionComponent { x = 98.0; y = 145.5 }
        val motion = staticMotionComponent { velocityX = -50.0; surfaceReactionX = WALKING }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 16.0, 16.0)
            isInSlopeTile = false
        }

        // Move LEFT by 4.0 pixels toward the platform side wall at x = 96.0
        val collided = handler.probeAndResolveCollision(
            xMovement = -4.0,
            yMovement = 0.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Should collide horizontally against right edge of platform")
        assertTrue(collision.left, "Left collision flag should be set")
        // Pos.x should be stopped at the right wall edge (x = 96.0)
        assertEquals(96.0, pos.x, 0.01, "Position X should be stopped at platform right edge x = 96.0")
    }

    @Test
    fun testCeilingCollisionWhenWalkingUpSlope() {
        // Setup slope tile at (5, 10) -> x: [80..96], y: [160..176]
        // Slope index 5: slopeTop at xr=0 is 8.0, at xr=16 is 16.0 (rises from y=168 down to y=160).
        setTileCollisionIndex(cx = 5, cy = 10, collisionIndex = 5)

        // Setup solid ceiling tile above at (5, 9) -> x: [80..96], y: [144..160]
        // Bottom edge of ceiling tile is at y = 160.0.
        val tileIdxCeiling = (5 % 16) + (9 % 16) * 16
        val chunkAssetInfo = assetStore.worldMapData.chunkLookUpTable[0]!!
        val tileMapData = chunkAssetInfo.levelMaps["default"]!!.stackedTileMapData as MutableList<MutableList<Int>>
        tileMapData[tileIdxCeiling].add(1 shl 20)

        // Sprite width = 16, height = 16.
        // At x = 80.0, slope height is 8.0 (ground Y = 168.0).
        // Head Y = 168.0 - 16.0 = 152.0.
        // Ceiling bottom is at y = 160.0.
        val pos = staticPositionComponent { x = 80.0; y = 144.0 }
        val motion = staticMotionComponent { velocityX = 50.0; surfaceReactionX = WALKING; surfaceReactionY = WALKING }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 16.0, 16.0)
            isInSlopeTile = true
        }

        // Move RIGHT by 8.0 pixels to x = 88.0.
        // Slope height at x = 88.0 (xr = 8.0) is 0.5 * 8 + 8 = 12.0.
        // Proposed slope ground Y = 176 - 12 = 164.0.
        // Proposed head Y = 164.0 - 16.0 = 148.0.
        // Ceiling bottom is at y = 160.0! Proposed head Y (148.0) is 12.0px INSIDE ceiling!
        val collided = handler.probeAndResolveCollision(
            xMovement = 8.0,
            yMovement = 0.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Should collide with ceiling above when walking up slope into ceiling")
        assertTrue(collision.isCollidingAbove, "isCollidingAbove flag should be set")
        assertEquals(144.0, pos.y, 0.01, "Position Y should be restored/clamped so head rests below ceiling")
        assertEquals(0.0, motion.velocityX, "velocityX should be zeroed for GROUND_WALKING when blocked by ceiling on slope")
    }

    @Test
    fun testProjectileDiagonalSlopeImpact() {
        // Setup slope tile at (5, 10) -> x: [80..96], y: [160..176]
        setTileCollisionIndex(cx = 5, cy = 10, collisionIndex = 5)

        // Setup solid filler tiles below at (5, 11) and (5, 12)
        val chunkAssetInfo = assetStore.worldMapData.chunkLookUpTable[0]!!
        val tileMapData = chunkAssetInfo.levelMaps["default"]!!.stackedTileMapData as MutableList<MutableList<Int>>
        val tileIdx11 = (5 % 16) + (11 % 16) * 16
        val tileIdx12 = (5 % 16) + (12 % 16) * 16
        tileMapData[tileIdx11].add(1 shl 20)
        tileMapData[tileIdx12].add(1 shl 20)

        // Projectile starts at x = 70.0, y = 140.0, moving diagonally down-right (x +20.0, y +32.0)
        val pos = staticPositionComponent { x = 70.0; y = 140.0 }
        val motion = staticMotionComponent { velocityX = 200.0; velocityY = 320.0 }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 8.0, 8.0)
            isInSlopeTile = false
        }

        val collided = handler.probeAndResolveCollision(
            xMovement = 20.0,
            yMovement = 32.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Diagonal projectile should collide with slope tile")
        assertTrue(collision.isGrounded, "isGrounded should be set upon slope collision")
        assertTrue(collision.isInSlopeTile, "isInSlopeTile should be set upon slope collision")
        // The collision must happen at the slope tile row 10, NOT 2 tiles below at row 12!
        assertTrue(pos.y < 176.0, "Collision position Y (${pos.y}) must be on slope tile row 10 (Y < 176), not 2 tiles below at row 12!")
    }

    @Test
    fun testWalkingRightUpSlopeLiftsPlayer() {
        // Setup slope tile at (5, 10) -> x: [80..96], y: [160..176]
        // Slope index 5: rises from height 8.0 at left (xr=0) to 16.0 at right (xr=16). Ground Y: 168.0 to 160.0.
        setTileCollisionIndex(cx = 5, cy = 10, collisionIndex = 5)

        // Player standing on flat ground at x = 70.0 (feet at y = 176.0, height = 16) -> pos.y = 160.0
        val pos = staticPositionComponent { x = 70.0; y = 160.0 }
        val motion = staticMotionComponent { velocityX = 50.0; surfaceReactionX = STOP; surfaceReactionY = WALKING }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 16.0, 16.0)
            isInSlopeTile = false
        }

        // Move RIGHT by 12.0 pixels into the slope tile
        val collided = handler.probeAndResolveCollision(
            xMovement = 12.0,
            yMovement = 0.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Player walking right should collide/ground-snap onto slope tile")
        assertTrue(collision.isGrounded, "Player should be grounded on slope tile")
        assertTrue(collision.isInSlopeTile, "Player should be flagged as in slope tile")
        // Feet Y should be lifted above 176.0 onto the slope surface
        val feetY = pos.y + 16.0
        assertTrue(feetY < 176.0, "Player feet Y ($feetY) should be lifted up the slope (less than 176.0)")
    }

    @Test
    fun testMultiTileSlopeTransition() {
        // Setup 2 continuous slope tiles at row 10 (y: 160..176):
        // Tile (5, 10): slope index 4 (uphill 1-2, height 0.0 to 8.0, x: [80..96])
        // Tile (6, 10): slope index 5 (uphill 2-2, height 8.0 to 16.0, x: [96..112])
        setTileCollisionIndex(cx = 5, cy = 10, collisionIndex = 4)
        val chunkAssetInfo = assetStore.worldMapData.chunkLookUpTable[0]!!
        val tileMapData = chunkAssetInfo.levelMaps["default"]!!.stackedTileMapData as MutableList<MutableList<Int>>
        val tileIdx6 = (6 % 16) + (10 % 16) * 16
        tileMapData[tileIdx6].add(5 shl 20)
        assetStore.worldMapData.chunkGridVania[0, 0] = 0

        // Player (width 16, height 16) at x = 90.0 (spanning x: 90..106, crossing from tile 5 to tile 6).
        // Right foot is at x = 106.0 (inside Tile 6, xr = 10.0 in tile 6).
        // Slope height at xr = 10.0 in tile 6 is 0.5 * 10 + 8 = 13.0. Ground Y = 176 - 13 = 163.0.
        // Target pos.y should be 163.0 - 16 = 147.0 (feet Y = 163.0, height = 13.0).
        val pos = staticPositionComponent { x = 90.0; y = 152.0 }
        val motion = staticMotionComponent { velocityX = 50.0; surfaceReactionX = STOP; surfaceReactionY = WALKING }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 16.0, 16.0)
            isInSlopeTile = true
        }

        val collided = handler.probeAndResolveCollision(
            xMovement = 0.1,
            yMovement = 0.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Player on multi-tile slope transition should collide with slope")
        assertTrue(collision.isInSlopeTile, "Player should be in slope tile")
        val feetY = pos.y + 16.0
        // Feet Y should be at 163.0 (height 13.0), NOT sunk to 168.0 (height 8.0)!
        assertEquals(163.0, feetY, 0.1, "Player feet Y ($feetY) should be at height 13.0 (ground Y 163.0), not sunk to height 8.0 (ground Y 168.0)")
    }

    @Test
    fun testSlopeTopToSolidTileTransition() {
        // Setup slope tile (5, 10) with height 8..16 (index 5) and solid tile (6, 10) with height 16.0 (index 1)
        setTileCollisionIndex(cx = 5, cy = 10, collisionIndex = 5)
        val chunkAssetInfo = assetStore.worldMapData.chunkLookUpTable[0]!!
        val tileMapData = chunkAssetInfo.levelMaps["default"]!!.stackedTileMapData as MutableList<MutableList<Int>>
        val tileIdx6 = (6 % 16) + (10 % 16) * 16
        tileMapData[tileIdx6].add(1 shl 20) // solid tile index 1
        assetStore.worldMapData.chunkGridVania[0, 0] = 0

        // Player at x = 90.0 (spanning x: 90..106, right foot is at x = 106.0 inside solid tile 6 at cx = 6)
        val pos = staticPositionComponent { x = 90.0; y = 144.0 }
        val motion = staticMotionComponent { velocityX = 50.0; surfaceReactionX = STOP; surfaceReactionY = WALKING }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 16.0, 16.0)
            isInSlopeTile = true
        }

        val collided = handler.probeAndResolveCollision(
            xMovement = 0.1,
            yMovement = 0.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Player transitioning from top of slope to solid tile should collide")
        val feetY = pos.y + 16.0
        // Feet Y must stay at 160.0 (top of solid tile), NOT pulled down to 176.0 (bottom of tile 10)!
        assertEquals(160.0, feetY, 0.1, "Player feet Y ($feetY) should remain at height 16.0 (ground Y 160.0), not pulled down to 176.0")
    }

    @Test
    fun testSlopedCeilingTileCollision() {
        // Setup sloped ceiling tile at (5, 9) -> index 2 (bottom slope: xr=0 -> 0.0, xr=16 -> 16.0)
        // Bottom Y of cell (5, 9) goes from Y=160 (at x=80) up to Y=144 (at x=96)
        setTileCollisionIndex(cx = 5, cy = 9, collisionIndex = 2)

        // Projectile or sprite moving up into sloped ceiling tile at x = 84.0 (xr = 4.0, sloped ceiling Y = 160 - 4 = 156.0)
        val pos = staticPositionComponent { x = 80.0; y = 158.0 }
        val motion = staticMotionComponent { velocityX = 50.0; velocityY = -50.0; surfaceReactionX = STOP; surfaceReactionY = WALKING }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 16.0, 16.0)
            isInSlopeTile = true
        }

        val collided = handler.probeAndResolveCollision(
            xMovement = 8.0,
            yMovement = -4.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Should collide with sloped ceiling tile")
        assertTrue(collision.isCollidingAbove, "isCollidingAbove flag should be set for sloped ceiling")
        // Position Y should remain at valid initial position 158.0
        assertEquals(158.0, pos.y, 0.1, "Position Y (${pos.y}) should remain at initial Y=158.0")
        // Position X should remain at initial position 80.0
        assertEquals(80.0, pos.x, 0.1, "Position X (${pos.x}) should remain at initial X=80.0")
    }

    @Test
    fun testHorizontalMovementBlockedWhenHeadCollidesWithSlopedCeiling() {
        // Setup sloped ceiling tile at (5, 9) -> index 2 (bottom slope: xr=0 -> 0.0, xr=16 -> 16.0)
        // Bottom Y of cell (5, 9) goes from Y=160 (at x=80) up to Y=144 (at x=96)
        setTileCollisionIndex(cx = 5, cy = 9, collisionIndex = 2)

        // Sprite head (y = 152.0) is touching sloped ceiling at x = 84.0 (xr = 4.0, sloped ceiling Y = 160 - 8 = 152.0)
        val pos = staticPositionComponent { x = 84.0; y = 152.0 }
        val motion = staticMotionComponent { velocityX = 50.0; velocityY = 0.0; surfaceReactionX = STOP; surfaceReactionY = WALKING }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 16.0, 16.0)
            isCollidingAbove = true
        }

        // In the next frame, player tries to move LEFT (xMovement = -3.0, yMovement = 0.0) into the sloped ceiling
        val collided = handler.probeAndResolveCollision(
            xMovement = -3.0,
            yMovement = 0.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Horizontal movement into sloped ceiling should be detected and blocked")
        assertTrue(collision.isCollidingAbove, "isCollidingAbove flag should remain set")
        assertEquals(84.0, pos.x, 0.1, "Position X (${pos.x}) must remain at 84.0 and not move horizontally into sloped ceiling")
        assertEquals(0.0, motion.velocityX, "velocityX should be zeroed when blocked horizontally by sloped ceiling")
    }

    @Test
    fun testJumpingIntoSlopedCeilingZeroesVelocityX() {
        // Setup sloped ceiling tile at (5, 9) -> index 2
        setTileCollisionIndex(cx = 5, cy = 9, collisionIndex = 2)

        // Sprite jumping diagonally up/right into sloped ceiling from air (isInSlopeTile = false)
        val pos = staticPositionComponent { x = 80.0; y = 158.0 }
        val motion = staticMotionComponent { velocityX = 100.0; velocityY = -100.0; surfaceReactionX = STOP; surfaceReactionY = WALKING }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 16.0, 16.0)
            isInSlopeTile = false
        }

        val collided = handler.probeAndResolveCollision(
            xMovement = 8.0,
            yMovement = -4.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Jumping into sloped ceiling should collide")
        assertTrue(collision.isCollidingAbove, "isCollidingAbove should be set")
        assertEquals(0.0, motion.velocityX, "velocityX MUST be zeroed unconditionally when jumping into ceiling")
        assertEquals(0.0, motion.velocityY, "velocityY MUST be zeroed unconditionally when jumping into ceiling")
    }

    @Test
    fun testExplosionSlidingShotProjectileImpactPointOnSlope() {
        // Setup slope tile at (5, 10) -> x: [80..96], y: [160..176]. Slope index 4 (0 to 8px height, ground Y: 176 to 168).
        setTileCollisionIndex(cx = 5, cy = 10, collisionIndex = 4)

        // Shot projectile (EXPLOSION_SLIDING) at x = 70.0, y = 158.0 (feet at 166.0).
        // Moves right (+12.0) and down (+6.0) towards slope.
        val pos = staticPositionComponent { x = 70.0; y = 158.0 }
        val motion = staticMotionComponent {
            velocityX = 120.0
            velocityY = 60.0
            surfaceReactionX = EXPLOSION_SLIDING
            surfaceReactionY = EXPLOSION_SLIDING
        }
        val collision = staticCollisionComponent {
            rect = CollisionRect(0, 0, 8.0, 8.0)
            isInSlopeTile = false
        }

        // Move right (+12.0) and down (+6.0).
        val collided = handler.probeAndResolveCollision(
            xMovement = 12.0,
            yMovement = 6.0,
            positionComponent = pos,
            motionComponent = motion,
            collisionComponent = collision,
            wasGroundedLastFrame = true
        )

        assertTrue(collided, "Shot projectile should collide with slope tile")
        // Position Y must follow 2D ray vector (y = 158.0 + 6.0 * t), NOT snapped/pulled down early to slope height!
        assertTrue(pos.y > 158.0, "Shot projectile Y (${pos.y}) should move down along its 2D trajectory")
        // Position X must also be scaled by t (x = 70.0 + 12.0 * t_impact ~ 80.98), NOT 100% of xMovement (82.0)!
        assertEquals(80.98, pos.x, 0.2, "Shot projectile X (${pos.x}) should stop at exact 2D trajectory impact point (~80.98), not move horizontally to 82.0")
    }
}
