package korlibs.korge.fleks.components.data

import korlibs.korge.fleks.components.Position
import korlibs.korge.fleks.utils.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable


/**
 * This class is used as simple 2D line with (x1, y1) and (x2, y2) coordinates. It is poolable and serializable.
 */
@Serializable @SerialName("Line")
class Line private constructor(
    var x1: Double = 0.0,
    var y1: Double = 0.0,
    var x2: Double = 0.0,
    var y2: Double = 0.0
) : Poolable<Line> {
    // Init an existing data instance with data from another one
    override fun init(from: Line) {
        x1 = from.x1
        y1 = from.y1
        x2 = from.x2
        y2 = from.y2
    }

    // Cleanup data instance manually
    // This is used for data instances when they are a value property of a component
    override fun cleanup() {
        x1 = 0.0
        y1 = 0.0
        x2 = 0.0
        y2 = 0.0
    }

    // Clone a new data instance from the pool
    override fun clone(): Line = line { init(from = this@Line) }

    // Cleanup the tween data instance manually
    override fun free() {
        cleanup()
        pool.free(this)
    }

    companion object {
        // Use this function to create a new instance of data as value property inside a component
        fun staticLine(config: Line.() -> Unit): Line =
            Line().apply(config)

        // Use this function to get a new instance of the data object from the pool
        fun line(config: Line.() -> Unit): Line =
            pool.alloc().apply(config)

        private val pool = Pool(AppConfig.POOL_PREALLOCATE, "Line") { Line() }

        /**
         * Init function (deep copy) for [MutableList] of [Line] elements.
         */
        fun MutableList<Line>.init(from: List<Line>) {
            from.forEach { line ->
                this.add(line.clone())
            }
        }

        /**
         * Free all lines in the list and clear the list.
         */
        fun MutableList<Line>.cleanup() {
            this.forEach { line ->
                line.free()
            }
            this.clear()
        }
    }

    /**
     * Convert the line coordinates to screen coordinates.
     */
    fun convertToScreenCoordinates(cameraPosition: Position) {
        val offsetX = cameraPosition.offsetX + AppConfig.VIEW_PORT_WIDTH_HALF_d - cameraPosition.x
        val offsetY = cameraPosition.offsetY + AppConfig.VIEW_PORT_HEIGHT_HALF_d - cameraPosition.y
        x1 += offsetX
        y1 += offsetY
        x2 += offsetX
        y2 += offsetY
    }
}
