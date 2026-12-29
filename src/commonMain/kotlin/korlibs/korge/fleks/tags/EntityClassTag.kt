package korlibs.korge.fleks.tags

import com.github.quillraven.fleks.EntityTags
import com.github.quillraven.fleks.entityTagOf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * This tag is used to mark an entity to a specific object class.
 * Object classes are used in the collision system to limit collision detection.
 * Entities within the same object class will not collide with each other.
 * Entities with different object classes can collide with each other.
 *
 * @property ENVIRONMENT_CLASS entities do not actively collide with other entities (passive collision)
 * @property PLAYER_CLASS entity collides with ENVIRONMENT_CLASS and ENEMY_CLASS (active collision)
 * @property ENEMY_CLASS entities collide with ENVIRONMENT_CLASS and PLAYER_CLASS
 * @property PLAYER_SHOOT_CLASS entities collide with ENVIRONMENT_CLASS and ENEMY_CLASS
 * @property ENEMY_SHOOT_CLASS entities collide with ENVIRONMENT_CLASS and PLAYER_CLASS
 */
@Serializable @SerialName("DebugInfo")
enum class EntityClassTag : EntityTags by entityTagOf() {
    ENVIRONMENT_CLASS,    // Objects which are part of the game world (e.g. dynamic platforms)
    PLAYER_CLASS,         // Player entity
    PLAYER_SHOOT_CLASS,   // Shoots fired by the player
    ENEMY_CLASS,          // Enemies
    ENEMY_SHOOT_CLASS     // Shoots fired by the enemies
}
