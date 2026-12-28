package korlibs.korge.fleks.systems

import com.github.quillraven.fleks.configureWorld
import korlibs.korge.fleks.components.assetStore
import korlibs.korge.fleks.components.gameState
import korlibs.korge.fleks.entity.blueprints.MainCameraBlueprint
import korlibs.korge.fleks.entity.blueprints.commonMainCamera
import korlibs.korge.fleks.utils.Pool
import korlibs.korge.fleks.utils.addKorgeFleksInjectables
import korlibs.korge.fleks.utils.addKorgeFleksSystems
import korlibs.korge.fleks.utils.createAndConfigureEntity
import korlibs.korge.view.Views
import korlibs.render.GameWindow
import korlibs.time.seconds
import kotlin.test.Test
import kotlin.test.assertEquals

import korlibs.korge.fleks.state.PlayerInputState

internal class SnapshotSerializerSystemTest {
    private val views = Views(GameWindow())
    private val inputState = object : PlayerInputState {
        override var jump: Boolean = false
        override var justJump: Boolean = false
        override var moveLeft: Boolean = false
        override var moveRight: Boolean = false
        override var justMoveLeft: Boolean = false
        override var justMoveRight: Boolean = false
        override var squat: Boolean = false
        override var shoot: Boolean = false
        override var shootDirection: Int = PlayerInputState.NEUTRAL_DIRECTION
        override var layDown: Boolean = false
    }

    private val gameWorld = configureWorld {
        addKorgeFleksInjectables(assetStore, gameState, inputState, views)
        addKorgeFleksSystems()
    }

    @Test
    fun testSnapshotSystem() {
        println("\n\nUNIT TEST: testSnapshotSystem")

        // First create entity config for camera
        MainCameraBlueprint(name = commonMainCamera)
        // Then create camera entity from entity config
        gameWorld.createAndConfigureEntity(entityBlueprint = commonMainCamera)

        TestGameEntityBlueprint(name = "test_game_entity_Blueprint")
        gameWorld.createAndConfigureEntity(entityBlueprint = "test_game_entity_Blueprint")

        val frameTime = (1f / 60f)

        // Run update methods of fleks ECS world
        val times = (70 * (1f / frameTime)).toInt()
        println("\n\nUNIT TEST: Start updating game world for $times times with frame time of ${frameTime.seconds}.")
        repeat(times) { time ->
            gameWorld.update(duration = frameTime.seconds)

            if (time > (20 * (1f / frameTime).toInt()) && time < (22 * (1f / frameTime).toInt())) {
                // Emulate pressing the rewind button for 2 seconds at game time 20 to 22 seconds
                gameWorld.system<SnapshotSerializerSystem>().rewind()
            }

            if (time == (23 * (1f / frameTime).toInt())) {
                // Resume the game world after rewinding at game time second 23
                gameWorld.system<SnapshotSerializerSystem>().triggerPause()
            }
        }

        Pool.writeStatistics()

        println("\n\nUNIT TEST: Remove all entities from game world...\n\n")
        gameWorld.removeAll()
        gameWorld.system<SnapshotSerializerSystem>().removeAll()

        Pool.doPoolUsageCheckAfterUnloading()

        Pool.listOfAllPools.forEach { pool ->
            assertEquals(
                pool.value.totalGeneratedItems,
                pool.value.itemsInPool,
                "Items in pool after removing all entities should be equal to total generated items in pool: ${pool.key}"
            )
            assertEquals(
                pool.value.totalItemsInUse,
                0,
                "Items in use after removing all entities should be 0: ${pool.key}"
            )
        }
    }
}
