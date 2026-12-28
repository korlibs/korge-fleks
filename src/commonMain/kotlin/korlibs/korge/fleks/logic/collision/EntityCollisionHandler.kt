package korlibs.korge.fleks.logic.collision

import com.github.quillraven.fleks.Entity
import com.github.quillraven.fleks.World
import korlibs.korge.fleks.components.Collision
import korlibs.korge.fleks.components.Collision.Companion.CollisionComponent
import korlibs.korge.fleks.components.Motion
import korlibs.korge.fleks.components.Position
import korlibs.korge.fleks.components.Position.Companion.PositionComponent
import korlibs.math.geom.Rectangle

class EntityCollisionHandler(world: World) {

    private val collidableFamily = world.family { all(PositionComponent, CollisionComponent) }

    fun probeAndResolveCollision(
        entity: Entity,
        xMovement: Double,
        yMovement: Double,
        positionComponent: Position,
        motionComponent: Motion,
        collisionComponent: Collision
    ): Boolean {
        if (xMovement == 0.0 && yMovement == 0.0) return false

        // Position component has already been updated by the level map collision handler
        var currentX = positionComponent.x + positionComponent.offsetX + collisionComponent.rect.x
        var currentY = positionComponent.y + positionComponent.offsetY + collisionComponent.rect.y
        var currentRect = Rectangle(
            currentX,
            currentY,
            collisionComponent.rect.width,
            collisionComponent.rect.height
        )

        // Reconstruct previous rect based on the requested movement
        val prevRect = Rectangle(
            currentX - xMovement,
            currentY - yMovement,
            collisionComponent.rect.width,
            collisionComponent.rect.height
        )
        val prevRight = prevRect.x + prevRect.width
        val prevBottom = prevRect.y + prevRect.height

        var hitSolid = false

        collidableFamily.forEach { otherEntity ->
            if (otherEntity == entity) return@forEach

            val otherPos = otherEntity[PositionComponent]
            val otherCol = otherEntity[CollisionComponent]

            val otherRect = Rectangle(
                otherPos.x + otherPos.offsetX + otherCol.rect.x,
                otherPos.y + otherPos.offsetY + otherCol.rect.y,
                otherCol.rect.width,
                otherCol.rect.height
            )

            if (currentRect.intersects(otherRect)) {
                // Set the hit flags on both entities
                collisionComponent.isHit = true
                otherCol.isHit = true

                // Both entities must be solid to prevent movement
                if (collisionComponent.isSolid && otherCol.isSolid) {
                    hitSolid = true
                    
                    val otherRight = otherRect.x + otherRect.width
                    val otherBottom = otherRect.y + otherRect.height
                    
                    val wasOutsideX = prevRight <= otherRect.x || prevRect.x >= otherRight
                    val wasOutsideY = prevBottom <= otherRect.y || prevRect.y >= otherBottom
                    
                    var resolveX = false
                    var resolveY = false
                    
                    if (wasOutsideX && !wasOutsideY) {
                        resolveX = true
                    } else if (wasOutsideY && !wasOutsideX) {
                        resolveY = true
                    } else {
                        // Collided simultaneously or was already inside - resolve on axis with shortest overlap
                        val currentRight = currentRect.x + currentRect.width
                        val currentBottom = currentRect.y + currentRect.height
                        
                        val overlapX = if (xMovement > 0) currentRight - otherRect.x else if (xMovement < 0) otherRight - currentRect.x else Double.MAX_VALUE
                        val overlapY = if (yMovement > 0) currentBottom - otherRect.y else if (yMovement < 0) otherBottom - currentRect.y else Double.MAX_VALUE
                        
                        if (overlapX < overlapY) resolveX = true else resolveY = true
                    }
                    
                    if (resolveX && xMovement != 0.0) {
                        if (xMovement > 0.0) {
                            positionComponent.x = otherRect.x - collisionComponent.rect.width - collisionComponent.rect.x - positionComponent.offsetX
                            collisionComponent.right = true
                        } else if (xMovement < 0.0) {
                            positionComponent.x = otherRight - collisionComponent.rect.x - positionComponent.offsetX
                            collisionComponent.left = true
                        }
                        collisionComponent.isInFrontOfWall = true
                        
                        when (motionComponent.surfaceReactionX) {
                            Motion.STOP, Motion.WALKING -> motionComponent.velocityX = 0.0
                            Motion.BOUNCE -> motionComponent.velocityX *= -1.0
                            Motion.EXPLOSION_SLIDING -> {
                                motionComponent.velocityY *= 0.07
                                motionComponent.velocityX *= 0.1
                            }
                        }
                    }
                    
                    if (resolveY && yMovement != 0.0) {
                        if (yMovement > 0.0) {
                            positionComponent.y = otherRect.y - collisionComponent.rect.height - collisionComponent.rect.y - positionComponent.offsetY
                            collisionComponent.isGrounded = true
                        } else if (yMovement < 0.0) {
                            positionComponent.y = otherBottom - collisionComponent.rect.y - positionComponent.offsetY
                            collisionComponent.isCollidingAbove = true
                        }
                        
                        when (motionComponent.surfaceReactionY) {
                            Motion.STOP, Motion.WALKING -> motionComponent.velocityY = 0.0
                            Motion.BOUNCE -> motionComponent.velocityY *= -1.0
                            Motion.EXPLOSION_SLIDING -> {
                                motionComponent.velocityY *= 0.07
                                motionComponent.velocityX *= 0.1
                            }
                        }
                    }
                    
                    // Update currentRect for subsequent collision checks with other entities in the same frame
                    currentX = positionComponent.x + positionComponent.offsetX + collisionComponent.rect.x
                    currentY = positionComponent.y + positionComponent.offsetY + collisionComponent.rect.y
                    currentRect = Rectangle(
                        currentX,
                        currentY,
                        collisionComponent.rect.width,
                        collisionComponent.rect.height
                    )
                }
            }
        }

        return hitSolid
    }
}