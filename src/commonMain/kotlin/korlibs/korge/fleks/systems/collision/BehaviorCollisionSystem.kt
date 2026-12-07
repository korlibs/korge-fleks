package korlibs.korge.fleks.systems.collision

import com.github.quillraven.fleks.World
import com.github.quillraven.fleks.Entity
import com.github.quillraven.fleks.Fixed
import com.github.quillraven.fleks.IteratingSystem
import com.github.quillraven.fleks.collection.compareEntity
import korlibs.korge.fleks.components.Collision.Companion.CollisionComponent
import korlibs.korge.fleks.components.DebugCollisionShapes.Companion.DebugCollisionShapesComponent
import korlibs.korge.fleks.components.Motion.Companion.MotionComponent
import korlibs.korge.fleks.components.Position.Companion.PositionComponent
import korlibs.korge.fleks.entity.behavior.BehaviorStorage

/**
 *
 */
class BehaviorCollisionSystem : IteratingSystem(
    family = World.family { all(PositionComponent, MotionComponent, CollisionComponent)
        .any(PositionComponent, DebugCollisionShapesComponent) },
    interval = Fixed(1 / 60f),
    // Sort entities by their behavior component index to ensure a consistent update order
    comparator = compareEntity { entA, entB -> entA[CollisionComponent].index.compareTo(entB[CollisionComponent].index) }
) {
    override fun onTickEntity(entity: Entity) {
        val collisionComponent = entity[CollisionComponent]
        // Tick the behavior tree
        val collisionSystem = BehaviorStorage[collisionComponent.name]
        collisionSystem.run { world.update(entity, deltaTime) }  // deltaTime in seconds
    }
}
