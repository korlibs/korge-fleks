package korlibs.korge.fleks.components

import com.github.quillraven.fleks.*
import korlibs.korge.fleks.assets.data.WorldMapData.Companion.NO_COLLISION_SLOPE
import korlibs.korge.fleks.assets.data.gameObject.CollisionRect
import korlibs.korge.fleks.utils.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable


/**
 * This component is used to store collision information of a game object.
 *
 * Author's hint: When adding new properties to the component, make sure to reset them in the
 *                [cleanup] function and initialize them in the [init] function.

 * @param name The name of the collision system which is used for collision detection and resolution
 *             for the entity. This name is used to look up the corresponding object in the [BehaviorStorage].
 * @param index The index controls if the collision check for the entity is done early (smaller
 *              numbers) or late (higher numbers).
 */
@Serializable @SerialName("Collision")
class Collision private constructor(
    var name: String = "",
    var index: Int = 0,

    // Identifiers for collision directions
    var right: Boolean = false,
    var left: Boolean = false,
    var isCollidingAbove: Boolean = false,
    var isGrounded: Boolean = false,
    var isInFrontOfWall: Boolean = false,

    var slopeValue: Double = NO_COLLISION_SLOPE,
    var isInSlopeTile: Boolean = false,
    var isSlopeRunningUp: Boolean = false,
    var slopeSpeedFactor: Double = 1.0,
    var jumpEnergy: Double = 0.0,  // Used to store the maximum jump velocity of the player which is then decreased over time

    // Collision rectangle which contains size and anchor point to the pivot point of the entity
    // This is threat as a static immutable object
    @Serializable(with = CollisionRectAsString::class) var rect: CollisionRect = CollisionRect.EMPTY,

    // Indicates if the object is solid and can be walked on or
    // if a shoot gets destroyed by hitting the object (true) or if it flies through it (false)
    var isSolid: Boolean = false,
    // Indicates if the object was hit by another object or is hitting another object
    var isHit: Boolean = false
) : PoolableComponent<Collision>() {
    // Init an existing component data instance with data from another component
    // This is used for component instances when they are part (val property) of another component
    fun init(from: Collision) {
        name = from.name
        index = from.index

        right = from.right
        left = from.left
        isCollidingAbove = from.isCollidingAbove
        isGrounded = from.isGrounded
        isInFrontOfWall = from.isInFrontOfWall

        slopeValue = from.slopeValue
        isInSlopeTile = from.isInSlopeTile
        isSlopeRunningUp = from.isSlopeRunningUp
        slopeSpeedFactor = from.slopeSpeedFactor
        jumpEnergy = from.jumpEnergy

        // Collision rectangle data
        rect = from.rect

        isSolid = from.isSolid
        isHit = from.isHit
    }

    // Cleanup the component data instance manually
    // This is used for component instances when they are part (val property) of another component
    fun cleanup() {
        name = ""
        index = 0

        // TODO: Cleanup properties which does not need a reset because they will be overwritten anyway at the beginning of the frame cycle
        right = false
        left = false
        isCollidingAbove = false
        isGrounded = false
        isInFrontOfWall = false

        slopeValue = NO_COLLISION_SLOPE
        isInSlopeTile = false
        isSlopeRunningUp = false
        slopeSpeedFactor = 1.0
        jumpEnergy = 0.0

        // Collision rectangle data
        rect = CollisionRect.EMPTY

        isSolid = false
        isHit = false
    }

    override fun type() = CollisionComponent

    companion object {
        val CollisionComponent = componentTypeOf<Collision>()

        // Use this function to create a new instance of component data as val inside another component
        fun staticCollisionComponent(config: Collision.() -> Unit): Collision =
            Collision().apply(config)

        // Use this function to get a new instance of a component from the pool and add it to an entity
        fun collisionComponent(config: Collision.() -> Unit): Collision =
            pool.alloc().apply(config)

        private val pool = Pool(AppConfig.POOL_PREALLOCATE, "Collision") { Collision() }
    }

    // Clone a new instance of the component from the pool
    override fun clone(): Collision = collisionComponent { init(from = this@Collision) }

    // Initialize the component automatically when it is added to an entity
    override fun World.initComponent(entity: Entity) {
    }

    // Cleanup/Reset the component automatically when it is removed from an entity (component will be returned to the pool eventually)
    override fun World.cleanupComponent(entity: Entity) {
        cleanup()
    }

    // Initialize an external prefab when the component is added to an entity
    override fun World.initPrefabs(entity: Entity) {
    }

    // Cleanup/Reset an external prefab when the component is removed from an entity
    override fun World.cleanupPrefabs(entity: Entity) {
    }

    // Free the component and return it to the pool - this is called directly by the SnapshotSerializerSystem
    override fun free() {
        cleanup()
        pool.free(this)
    }

    fun hasCollision(): Boolean {
        return isGrounded || right || left || isCollidingAbove
    }

    // for DEBUGING
    //var right2: Boolean = false
    //var left2: Boolean = false
    //var isCollidingAbove2: Boolean = false
    //var isGrounded2: Boolean = false
    //fun printCollisionInfo() {
    //    if (right != right2 || left != left2 || isCollidingAbove != isCollidingAbove2 || isGrounded != isGrounded2) {
    //        println("Collision Info - right: $right, left: $left, isCollidingAbove: $isCollidingAbove, isGrounded: $isGrounded")
    //        right2 = right
    //        left2 = left
    //        isCollidingAbove2 = isCollidingAbove
    //        isGrounded2 = isGrounded
    //    }
    //}
}
