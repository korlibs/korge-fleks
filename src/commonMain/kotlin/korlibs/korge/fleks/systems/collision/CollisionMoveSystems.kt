package korlibs.korge.fleks.systems.collision

import com.github.quillraven.fleks.Entity
import com.github.quillraven.fleks.Fixed
import com.github.quillraven.fleks.IteratingSystem
import com.github.quillraven.fleks.World
import korlibs.korge.fleks.assets.AssetStore
import korlibs.korge.fleks.components.Collision
import korlibs.korge.fleks.components.Collision.Companion.CollisionComponent
import korlibs.korge.fleks.components.DebugCollisionShapes
import korlibs.korge.fleks.components.DebugCollisionShapes.Companion.DebugCollisionShapesComponent
import korlibs.korge.fleks.components.Gravity.Companion.GravityComponent
import korlibs.korge.fleks.components.Motion
import korlibs.korge.fleks.components.Motion.Companion.MotionComponent
import korlibs.korge.fleks.components.Position
import korlibs.korge.fleks.components.Position.Companion.PositionComponent
import korlibs.korge.fleks.logic.collision.CollisionHandler
import korlibs.korge.fleks.logic.collision.EntityCollisionHandler
import korlibs.korge.fleks.tags.EntityClassTag
import korlibs.math.isAlmostEquals
import korlibs.math.toIntCeil
import korlibs.math.toIntFloor
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.math.max
import kotlin.math.min

/**
 * Collision system for the game. This system is responsible for handling collision between an
 * entity and static level map cells.
 *
 * @see [https://github.com/korlibs/korge-fleks/wiki/Collision-System]
 */
open class CollisionMoveSystem(
    private val entityClassTag: EntityClassTag
) : IteratingSystem(
    family = World.family { all(entityClassTag, PositionComponent, MotionComponent, CollisionComponent)
        .any(PositionComponent, DebugCollisionShapesComponent) },
    interval = Fixed(1 / 60f)
) {
    private val worldMapData = world.inject<AssetStore>("AssetStore").worldMapData
    protected val collisionHandler = CollisionHandler(worldMapData)
    protected val entityCollisionHandler = EntityCollisionHandler(world)

    protected fun Double.isNotAlmostZero(): Boolean = this.absoluteValue > 0.01

    // Size of a tile grid cell in pixels (e.g. 16.0).
    private val gridSize = worldMapData.tileSize.toDouble()

    // Internal states during this frame
    private var wasGroundedLastFrame = false

    override fun onTickEntity(entity: Entity) {
        // Iterate over all entities that have a Grid, Collision and MotionComponent
        val motionComponent = entity[MotionComponent]
        val positionComponent = entity[PositionComponent]
        val collisionComponent = entity[CollisionComponent]
        val collisionRect = collisionComponent.rect

        val debugShapesComponent: DebugCollisionShapes? = entity.getOrNull(DebugCollisionShapesComponent)
        // Free debug points before we create new ones
        debugShapesComponent?.cleanup()

        val gravityComponent = entity.getOrNull(GravityComponent)
        // Apply gravity to the entity if it has a GravityComponent
        if (gravityComponent != null) {
            motionComponent.velocityY += gravityComponent.calculateDeltaGravity() * deltaTime
        }

        ////////////////////////////////////////////////////////////////////////////////////////////
        // Step 1: Integrated Frame Displacement Calculation
        //
        // Total frame displacement is calculated from velocity and frame time (deltaTime)
        val overallMovementX = motionComponent.velocityX * motionComponent.damping * deltaTime
        val overallMovementY = motionComponent.velocityY * deltaTime  // Negative sign for upward movement - Y Axis is mirrored in the game

        // The number of steps which an object travels through a grid cell is defined either by its collision
        // rect size or the grid size, i.e. if the collision rect is smaller than the grid size we need to
        // check "more often" within a cell otherwise it is enough to check once per grid cell
        val stepSize = if (collisionRect.width > 0.0 && collisionRect.height > 0.0) {
            min(min(collisionRect.width, collisionRect.height), gridSize)
        } else {
            gridSize
        }

        ////////////////////////////////////////////////////////////////////////////////////////////
        // Step 2: Movement Sub-Stepping (getCollisionSteps & processCollisionSteps)
        //
        // Check if movement in X or Y direction is greater than the grid size and set the number of
        // steps accordingly. If we have at least a small movement there will be at least one step executed.
        val steps: Int = getCollisionSteps(overallMovementX, overallMovementY, stepSize)

        if (steps > 0) {
            // Reset collision flags if the entity is moving
            collisionComponent.right = false
            collisionComponent.left = false
            collisionComponent.isInFrontOfWall = false
            wasGroundedLastFrame = collisionComponent.isGrounded
            collisionComponent.isGrounded = false
            collisionComponent.isCollidingAbove = false
        }

        processCollisionSteps(steps, overallMovementX, overallMovementY) { movementX, movementY ->
            checkCollision(entity, movementX, movementY, positionComponent, motionComponent, collisionComponent, debugShapesComponent)
        }

        // Smoothly adjust damping factor when running up or down a slope
        val targetDamping = if (collisionComponent.isInSlopeTile) collisionComponent.slopeSpeedFactor else 1.0
        val lerpRate = (10.0 * deltaTime).coerceAtMost(1.0)
        var newDamping = motionComponent.damping + (targetDamping - motionComponent.damping) * lerpRate
        if (newDamping.isAlmostEquals(1.0, 0.0001)) {
            newDamping = 1.0
        }
        motionComponent.damping = newDamping

        // Velocity values smaller than 0.0005 are zeroed out
        if (motionComponent.velocityX.isAlmostEquals(0.0005)) {
            motionComponent.velocityX = 0.0
        }

        if (motionComponent.velocityY.isAlmostEquals(0.0005)) {
            motionComponent.velocityY = 0.0
        }

        ////////////////////////////////////////////////////////////////////////////////////////////
        // Step 7: Playfield Clamping
        //
        // Keep entity positions strictly within level boundaries (with 16px guard margin).
        checkPlayfieldBoundaries(positionComponent)
    }

    /**
     * Orchestrates 2D ray/movement vector probing and resolution against static level quad polygon tile geometry.
     *
     * @param xMovement Horizontal movement delta for the sub-step in pixels.
     * @param yMovement Vertical movement delta for the sub-step in pixels.
     * @param positionComponent The position component containing entity world coordinates and offsets.
     * @param motionComponent The motion component containing velocities and surface reaction modes.
     * @param collisionComponent The collision component containing the bounding box rect and collision flags.
     * @param debugShapesComponent Optional component for rendering debug collision probe points and cells.
     * @return `true` if a collision was detected and resolved; `false` otherwise.
     */
    protected fun checkCollision(
        entity: Entity,
        xMovement: Double,
        yMovement: Double,
        positionComponent: Position,
        motionComponent: Motion,
        collisionComponent: Collision,
        debugShapesComponent: DebugCollisionShapes?
    ): Boolean {
        val collisionWithLevelMap = collisionHandler.probeAndResolveCollision(
            xMovement,
            yMovement,
            positionComponent,
            motionComponent,
            collisionComponent,
            wasGroundedLastFrame,
            debugShapesComponent
        )
        if (collisionWithLevelMap) {
            positionComponent.x = collisionHandler.newX
            positionComponent.y = collisionHandler.newY
        }

        val collisionWithEntities = entityCollisionHandler.probeAndResolveCollision(
            entity,
            xMovement,
            yMovement,
            positionComponent,
            motionComponent,
            collisionComponent
        )

        return collisionWithLevelMap || collisionWithEntities
    }

    /**
     * Calculates the fractional entry ratio ($ratio \in [0..1]$) traversed along an axis before the leading edge hits a target cell boundary.
     *
     * Used to compute partial movement deltas for non-colliding axes when an impact occurs mid-step.
     *
     * @param movement Displacement delta in pixels along the axis.
     * @param posInitialLeadingEdge Unmoved coordinate of the leading collision box edge.
     * @param posMovedLeadingEdge Target coordinate of the leading edge after sub-step movement.
     * @param gridSize Size of a tile grid cell in pixels.
     * @return Fractional ratio in $[0..1]$ representing progress before impact, or `0.0` if movement is zero.
     */
    protected fun calculateRatio(
        movement: Double,
        posInitialLeadingEdge: Double,
        posMovedLeadingEdge: Double,
        gridSize: Double
    ): Double {
        val cellMovedLeadingEdge = (posMovedLeadingEdge / gridSize).toIntFloor()
        return if (movement > 0.0) {  // Move to right side
            val xDistance = cellMovedLeadingEdge * gridSize - posInitialLeadingEdge
            if (movement.isNotAlmostZero()) xDistance / movement else 0.0
        } else {  // Move to left side
            val xDistance = (cellMovedLeadingEdge + 1) * gridSize - posInitialLeadingEdge
            if (movement.isNotAlmostZero()) xDistance / movement else 0.0
        }
    }

    /**
     * Enforces level boundaries by clamping the entity's position strictly within map bounds
     * with a guard margin (`guardBorder = worldMapData.tileSize.toDouble()`).
     *
     * @param positionComponent The position component of the entity to clamp.
     */
    protected fun checkPlayfieldBoundaries(positionComponent: Position) {
        // Keep the player sprite inside the level
        val guardBorder = worldMapData.tileSize.toDouble()
        // Check left and right boundaries with a guard border to prevent the playfield to render outside the visible area, e.g. if the camera "shakes" on explosions etc.
        if (positionComponent.x + positionComponent.offsetX <= guardBorder) positionComponent.x = guardBorder - positionComponent.offsetX
        else if (positionComponent.x + positionComponent.offsetX >= worldMapData.worldWidth - guardBorder) positionComponent.x = worldMapData.worldWidth - guardBorder - positionComponent.offsetX

        // Check if player falls off the playfield at the bottom
        if (positionComponent.y + positionComponent.offsetY > worldMapData.worldHeight - guardBorder) {
            // TODO: handle death of object
            positionComponent.y = worldMapData.worldHeight - guardBorder - positionComponent.offsetY  // Move the player back to the bottom boundary (can be removed when death is implemented)
            //println("ERROR: PositionSystem - Player falls off the playfield!")
        }
    }

    /**
     * Calculates the number of sub-step iterations required for frame displacement to prevent tunneling through tiles.
     *
     * Computes $\lceil \max(|dx|, |dy|) / \text{gridSize} \rceil$ clamped to a maximum of 100 steps.
     *
     * @param horizontalMovement Total horizontal frame displacement in pixels.
     * @param verticalMovement Total vertical frame displacement in pixels.
     * @param gridSize Size of a sub-step or tile grid cell in pixels.
     * @return The integer count of sub-steps required for collision checking.
     */
    protected fun getCollisionSteps(horizontalMovement: Double, verticalMovement: Double, gridSize: Double): Int {
        if (gridSize < 1.0 && gridSize > -1.0) {
            println("ERROR: Step denominator is very small (${gridSize})!")
            return 0
        }
        val steps = (max(abs(horizontalMovement), abs(verticalMovement)) / gridSize).toIntCeil()
        if (steps > 100) {
            println("ERROR: Steps number is very high (${steps})!")
            return 100
        }
        return steps
    }

    /**
     * Divides total displacement into uniform sub-step slices and passes each sub-step delta to the callback.
     *
     * Halts sub-stepping loop early if the callback returns `true` (e.g., when an entity is destroyed on impact).
     *
     * @param steps The number of sub-steps to process.
     * @param overallMovementX The total horizontal displacement for the frame.
     * @param overallMovementY The total vertical displacement for the frame.
     * @param callback Function called for each sub-step taking (`movementX`, `movementY`) and returning `true` to halt further steps.
     * @see getCollisionSteps
     */
    protected fun processCollisionSteps(
        steps: Int,
        overallMovementX: Double,
        overallMovementY: Double,
        callback: (movementX: Double, movementY: Double) -> Boolean
    ) {
        if (steps > 0) {
            // Init movement and take into account that overall movement can be negative
            val movementX: Double = overallMovementX / steps
            val movementY: Double = overallMovementY / steps
            var i = 0

            while (i < steps) {
                val result = callback(movementX, movementY)
                if (result) return
                i++
            }
        }
        return
    }
}

class CollisionEnvironmentMoveSystem : CollisionMoveSystem(EntityClassTag.ENVIRONMENT_CLASS)
class CollisionPlayerMoveSystem : CollisionMoveSystem(EntityClassTag.PLAYER_CLASS)
class CollisionEnemyMoveSystem : CollisionMoveSystem(EntityClassTag.ENEMY_CLASS)
class CollisionPlayerShootMoveSystem : CollisionMoveSystem(EntityClassTag.PLAYER_SHOOT_CLASS)
class CollisionEnemyShootMoveSystem : CollisionMoveSystem(EntityClassTag.ENEMY_SHOOT_CLASS)
