package korlibs.korge.fleks.assets.data

import korlibs.datastructure.IntArray2
import korlibs.image.bitmap.BmpSlice
import korlibs.korge.fleks.logic.collision.NO_COLLISION_SLOPE
import korlibs.math.toIntFloor


/**
 * Data class for storing world chunks and entities for a game world.
 *
 * We store the level data config in a 2D array depending on its grid-vania position in the world
 * Then later we will spawn the entities depending on the level which the player is currently in
 */
class WorldMapData {
    // Size of whole world in pixel - init with size of one chunk, but will be set to actual world size in init function
    var worldWidth: Double = 1024.0
        private set
    var worldHeight: Double = 1024.0
        private set
    // Size of the world in chunks in horizontal and vertical direction (grid-vania) - init with 1x1, but will be set to actual grid-vania size in init function
    var gridVaniaWidth: Int = 1
        private set
    var gridVaniaHeight: Int = 1
        private set
    // Size of a world chunk inside the grid-vania array in tiles (all levels have the same size)
    var chunkWidth: Int = 64
        private set
    var chunkHeight: Int = 64
        private set
    // Size of a world chunk in pixels
    var chunkPixelWidth: Int = 1024
        private set
    var chunkPixelHeight: Int = 1024
        private set

    // Size of a tile cell in pixels (all tiles have the same size) - default is 16x16 pixels
    var tileSize: Int = 16
        private set

    val chunkLookUpTable: MutableMap<Int, ChunkAssetInfo> = mutableMapOf()
    internal lateinit var chunkGridVania: IntArray2
    internal lateinit var collisionTileSet: CollisionTileSet

    internal var levelMidPointX: Int = chunkWidth / 2
    internal var levelMidPointY: Int = chunkHeight / 2

    // Mutexes for loading adjacent chunks to avoid loading the same chunk multiple times
    internal var loadingTopLeftChunk = false
    internal var loadingTopRightChunk = false
    internal var loadingBottomLeftChunk = false
    internal var loadingBottomRightChunk = false

    // This makes the slope configurable from outside
    private fun dampingFct(index: Int): Double =
        when (index) {
            4 -> 0.4  // uphill 1-2
            5 -> 0.4  // uphill 2-2
            6 -> 0.4  // downhill 1-2
            7 -> 0.4  // downhill 2-2
            8 -> 0.2  // uphill 1-3
            9 -> 0.2  // uphill 2-3
            10 -> 0.2  // uphill 3-3
            11 -> 0.2  // downhill 1-3
            12 -> 0.2  // downhill 2-3
            13 -> 0.2  // downhill 3-3

            else -> 0.0
        }

    private fun slopeFct(index: Int, xr: Double): Double =
        when (index) {
            4 -> 0.5 * xr                     // 0.0 ... 8.0   uphill 1-2
            5 -> 0.5 * xr + 8.0               // 8.0 ... 16.0  uphill 2-2
            6 -> -0.5 * xr + 16.0             // 16.0 ... 8.0  downhill 1-2
            7 -> -0.5 * xr + 8.0              // 8.0 ... 0.0   downhill 2-2
            8 -> 0.333333 * xr                // 0.0 ... 5.3   uphill 1-3
            9 -> 0.333333 * xr + 5.333333     // 5.3 ... 10.6  uphill 2-3
            10 -> 0.333333 * xr + 10.666666   // uphill 3-3
            11 -> -0.333333 * xr + 16.0       // downhill 1-3
            12 -> -0.333333 * xr + 10.666666  // downhill 2-3
            13 -> -0.333333 * xr + 5.333333   // downhill 3-3

            else -> 0.0  // e.g. empty or solid tile have no slope value
        }

    // Internal tracing variables
    private var listOfEmptyTilesetErrorsLogged: MutableSet<Pair<String, Int>> = mutableSetOf()

    fun init(
        worldWidth: Double,
        worldHeight: Double,
        gridVaniaWidth: Int,
        gridVaniaHeight: Int,
        chunkWidth: Int,
        chunkHeight: Int,
        tileSize: Int,
        collisionTiles: List<List<Int>>,  // List of max 256 collision tiles, each collision tile is represented as a list of integers with the following format: [x, y]
        collisionShapesBitmapSlice: BmpSlice
    ) {
        this.worldWidth = worldWidth
        this.worldHeight = worldHeight
        this.gridVaniaWidth = gridVaniaWidth
        this.gridVaniaHeight = gridVaniaHeight
        this.chunkWidth = chunkWidth
        this.chunkHeight = chunkHeight
        this.chunkPixelWidth = chunkWidth * tileSize
        this.chunkPixelHeight = chunkHeight * tileSize
        this.tileSize = tileSize
        this.levelMidPointX = chunkWidth / 2
        this.levelMidPointY = chunkHeight / 2

        // Set up grid-vania array
        chunkGridVania = IntArray2(gridVaniaWidth, gridVaniaHeight) { -1 }
        // Set up collision tile set
        collisionTileSet = CollisionTileSet(collisionTiles, collisionShapesBitmapSlice, tileSize, tileSize)
        // Reset tracing variables
        listOfEmptyTilesetErrorsLogged.clear()
    }

    internal enum class ViewPortPosition {
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
    }

    fun getChunkIndex(cx: Int, cy: Int): Int =
        if (chunkGridVania.inside(cx, cy)) chunkGridVania[cx, cy]
        else -1  // Outside levelGridVania bounds

    /**
     * Get slope value for collision tile at cell position.
     * Position cannot get negative.
     *
     * @param cx Horizontal position in positive x direction (in pixel)
     * @param cy Vertical positon in positive y direction (in pixel)
     * @param xr:
     *
     * @return Returns true if position has a collision tile/cell attached otherwise false.
     */
    fun getCollisionSlope(cx: Int, cy: Int, xr: Double, callback: (slopeValue: Double, dampingValue: Double) -> Unit) {
        // Get the chunk coordinates in the chunk Grid-vania array
        val gridCx = cx / chunkWidth
        val gridCy = cy / chunkHeight

        // We can directly check the chunk mesh for the chunk which contains the cell position and
        // check if the tile at the cell position has a collision index (bits 20-27) that is not 0
        if (chunkGridVania.inside(gridCx, gridCy)) {
            // Get the local coordinates within the chunk
            val localCx = cx % chunkWidth
            val localCy = cy % chunkHeight
            // Check if the tile is not empty and if it has a collision index (bits 20-27) that is not 0
            val chunkId = chunkGridVania[gridCx, gridCy]
            val tileIdx = localCx + localCy * chunkWidth
            chunkLookUpTable[chunkId]?.levelMaps["default"]?.stackedTileMapData[tileIdx]?.firstOrNull()?.let { tile ->
                val collisionIndex = (tile and 0xff00000) shr 20  // Get bits 20-27 for collision index

                // Behave differently for specific collision tiles
                callback(slopeFct(collisionIndex, xr), dampingFct(collisionIndex))

            } ?: callback(NO_COLLISION_SLOPE, 0.0)  // Tile is empty or no chunk mesh found for the chunk index
        } else callback(NO_COLLISION_SLOPE, 0.0)  // Outside levelGridVania bounds
    }

    /**
     * Check collision at cell position.
     * Position cannot get negative.
     *
     * @param cx Horizontal position in positive x direction (in pixel)
     * @param cy Vertical positon in positive y direction (in pixel)
     *
     * @return Returns true if position has a collision tile/cell attached otherwise false.
     */
    fun hasCollision(cx: Int, cy: Int): Boolean {
        // Get the chunk coordinates in the chunk Grid-vania array
        val gridCx = cx / chunkWidth
        val gridCy = cy / chunkHeight

        // We can directly check the chunk mesh for the chunk which contains the cell position and
        // check if the tile at the cell position has a collision index (bits 20-27) that is not 0
        return if (chunkGridVania.inside(gridCx, gridCy)) {
            // Get the local coordinates within the chunk
            val localCx = cx % chunkWidth
            val localCy = cy % chunkHeight
            // Check if the tile is not empty and if it has a collision index (bits 20-27) that is not 0
            val chunkId = chunkGridVania[gridCx, gridCy]
            val tileIdx = localCx + localCy * chunkWidth
            chunkLookUpTable[chunkId]?.levelMaps["default"]?.stackedTileMapData[tileIdx]?.firstOrNull()?.let { tile ->
                val collisionIndex = (tile and 0xff00000) shr 20  // Get bits 20-27 for collision index

                // Check only for solid tile
                when (collisionIndex) {
                    1 -> true
                    else -> false
                }
            } ?: false  // Tile is empty or no chunk mesh found for the chunk index
        } else false // Outside levelGridVania bounds
    }

    /**
     * Check if a point at world coordinates (x, y) collides with static level geometry.
     *
     * For solid tiles (collisionIndex == 1), any point inside the tile cell collides.
     * For slope tiles (collisionIndex 4, 5, etc.), a point collides if its Y-coordinate
     * is on or below the sloped ground surface inside the cell.
     *
     * @param x Horizontal position in world coordinates (in pixels)
     * @param y Vertical position in world coordinates (in pixels)
     * @return True if the point intersects solid geometry or a slope tile surface; false otherwise.
     */
    fun hasCollisionAtPoint(x: Double, y: Double): Boolean {
        if (x < 0.0 || y < 0.0) return false
        val tileSizeDouble = tileSize.toDouble()
        val cx = (x / tileSizeDouble).toIntFloor()
        val cy = (y / tileSizeDouble).toIntFloor()
        val gridCx = cx / chunkWidth
        val gridCy = cy / chunkHeight

        if (!chunkGridVania.inside(gridCx, gridCy)) return false

        val localCx = cx % chunkWidth
        val localCy = cy % chunkHeight
        val chunkId = chunkGridVania[gridCx, gridCy]
        val tileIdx = localCx + localCy * chunkWidth
        val tile = chunkLookUpTable[chunkId]?.levelMaps["default"]?.stackedTileMapData[tileIdx]?.firstOrNull() ?: return false
        val collisionIndex = (tile and 0xff00000) shr 20

        return when (collisionIndex) {
            0 -> false // Empty tile
            1 -> true  // Solid tile (full block)
            else -> {
                val xr = x % tileSizeDouble
                val slopeValue = slopeFct(collisionIndex, xr)
                if (slopeValue <= NO_COLLISION_SLOPE) {
                    false
                } else {
                    val ySurface = (cy + 1) * tileSizeDouble - slopeValue
                    y >= ySurface
                }
            }
        }
    }

    /**
     * Iterate over all tiles within the given view port area and call the renderCall function for each tile.
     *
     * The view port area can overlap up to 4 level chunks, so we need to check in which chunks the view port corners are
     * located and iterate over the tiles of these chunks. The tile index in the level map is used to get the corresponding
     * bitmap slice from the tileset of the chunk, which is then passed to the renderCall function along with the tile's
     * position in pixels.
     *
     * The tile index in the level map is stored in bits 4-19 of the tile data, while bits 0-3 are used for the cluster index
     * to determine which tileset to use. The collision index is stored in bits 20-27 and can be used to get the corresponding
     * collision tile from the collision tile set.
     *
     * @param layer Name of the layer to render (e.g. "default", "background", "foreground") Currently only "default" layer
     *        is supported, but we can easily extend this to support multiple layers in the future. The layer name is used to
     *        get the corresponding level map from the chunk, which contains the tile data for that layer.
     * @param cx Horizontal position of top-left corner of view port in cell coordinates (tiles)
     * @param cy Vertical position of top-left corner of view port in cell coordinates (tiles)
     * @param width Width of view port in tiles
     * @param height Height of view port in tiles
     * @param renderCall Callback function to call for each tile - parameters: bitmap slice of the tile, x position in pixels,
     *        y position in pixels
     */
    fun forEachTile(layer: String, cx: Int, cy: Int, width: Int, height: Int, renderCall: (BmpSlice, Float, Float) -> Unit) {
        // Calculate the view port corners (top-left, top-right, bottom-left and bottom-right positions) in grid-vania indexes
        // and check if the corners are in different level chunks
        val gridX = cx / chunkWidth
        val gridY = cy / chunkHeight
        val gridX2 = (cx + width) / chunkWidth
        val gridY2 = (cy + height) / chunkHeight
        val xStart = cx % chunkWidth
        val yStart = cy % chunkHeight
        // Check if the view port area overlaps multiple level chunks
        if (gridX == gridX2) {
            // We have only one chunk in horizontal direction
            if (gridY == gridY2) {
                // We have only one chunk in vertical direction
                processTiles(layer, gridX, gridY, xStart, yStart, xStart + width, yStart + height, chunkWidth, chunkHeight, renderCall)
            } else {
                // We have vertically two chunks
                processTiles(layer, gridX, gridY, xStart, yStart, xStart + width, chunkHeight, chunkWidth, chunkHeight, renderCall)
                processTiles(layer, gridX, gridY2, xStart, 0, xStart + width, (yStart + height) % chunkHeight, chunkWidth, chunkHeight, renderCall)
            }
        } else {
            // We have horizontally two chunks
            if (gridY == gridY2) {
                // We have only one chunk in vertical direction
                processTiles(layer, gridX, gridY, xStart, yStart, chunkWidth, yStart + height, chunkWidth, chunkHeight, renderCall)
                processTiles(layer, gridX2, gridY, 0, yStart, (xStart + width) % chunkWidth, yStart + height, chunkWidth, chunkHeight, renderCall)
            } else {
                // We have vertical two levels
                processTiles(layer, gridX, gridY, xStart, yStart, chunkWidth, chunkHeight, chunkWidth, chunkHeight, renderCall)
                processTiles(layer, gridX2, gridY, 0, yStart, (xStart + width) % chunkWidth, chunkHeight, chunkWidth, chunkHeight, renderCall)
                processTiles(layer, gridX, gridY2, xStart, 0, chunkWidth, (yStart + height) % chunkHeight, chunkWidth, chunkHeight, renderCall)
                processTiles(layer, gridX2, gridY2, 0, 0, (xStart + width) % chunkWidth, (yStart + height) % chunkHeight, chunkWidth, chunkHeight, renderCall)
            }
        }
    }

    /**
     * Iterate over all collision tiles within the given view port area and call the renderCall function for each tile.
     *
     * @param layer Name of the layer to check for collision tiles (usually "default")
     * @param cx Horizontal position of top-left corner of view port in cell coordinates (tiles)
     * @param cy Vertical position of top-left corner of view port in cell coordinates (tiles)
     * @param width Width of view port in tiles
     * @param height Height of view port in tiles
     * @param renderCall Callback function to call for each collision tile; parameters: collision index, x position in pixels,
     *        y position in pixels
     */
    fun forEachCollisionTile(layer: String, cx: Int, cy: Int, width: Int, height: Int, renderCall: (BmpSlice, Float, Float) -> Unit) {
        // Calculate the view port corners (top-left, top-right, bottom-left and bottom-right positions) in gridvania indexes
        // and check if the corners are in different level maps (tileMapData)
        val gridX = cx / chunkWidth
        val gridY = cy / chunkHeight
        val gridX2 = (cx + width) / chunkWidth
        val gridY2 = (cy + height) / chunkHeight
        val xStart = cx % chunkWidth
        val yStart = cy % chunkHeight
        // Check if the view port area overlaps multiple levels
        if (gridX == gridX2) {
            // We have only one level in horizontal direction
            if (gridY == gridY2) {
                // We have only one level in vertical direction
                processCollisionTiles(layer, gridX, gridY, xStart, yStart, xStart + width, yStart + height, chunkWidth, chunkHeight, renderCall)
            } else {
                // We have vertically two levels
                processCollisionTiles(layer, gridX, gridY, xStart, yStart, xStart + width, chunkHeight, chunkWidth, chunkHeight, renderCall)
                processCollisionTiles(layer, gridX, gridY2, xStart, 0, xStart + width, (yStart + height) % chunkHeight, chunkWidth, chunkHeight, renderCall)
            }
        } else {
            // We have horizontal two levels
            if (gridY == gridY2) {
                // We have only one level in vertical direction
                processCollisionTiles(layer, gridX, gridY, xStart, yStart, chunkWidth, yStart + height, chunkWidth, chunkHeight, renderCall)
                processCollisionTiles(layer, gridX2, gridY, 0, yStart, (xStart + width) % chunkWidth, yStart + height, chunkWidth, chunkHeight, renderCall)
            } else {
                // We have vertical two levels
                processCollisionTiles(layer, gridX, gridY, xStart, yStart, chunkWidth, chunkHeight, chunkWidth, chunkHeight, renderCall)
                processCollisionTiles(layer, gridX2, gridY, 0, yStart, (xStart + width) % chunkWidth, chunkHeight, chunkWidth, chunkHeight, renderCall)
                processCollisionTiles(layer, gridX, gridY2, xStart, 0, chunkWidth, (yStart + height) % chunkHeight, chunkWidth, chunkHeight, renderCall)
                processCollisionTiles(layer, gridX2, gridY2, 0, 0, (xStart + width) % chunkWidth, (yStart + height) % chunkHeight, chunkWidth, chunkHeight, renderCall)
            }
        }
    }

    private fun processTiles(layer: String, gridX: Int, gridY: Int, xStart: Int, yStart: Int, xEnd: Int, yEnd: Int, levelWidth: Int, levelHeight: Int, renderCall: (BmpSlice, Float, Float) -> Unit) {
        val chunkIndex = getChunkIndex(gridX, gridY)
        val chunk = chunkLookUpTable[chunkIndex] ?: return  // error("LevelData - processTiles: No chunk mesh found for chunk index '$chunkIndex' in grid position ($gridX, $gridY)!")
        val levelMap = chunk.levelMaps[layer] ?: error("LevelData - processTiles: No level map found for layer '$layer' in chunk index '$chunkIndex'!")
        if (levelMap.listOfTileSets.isEmpty()) {
            // No tileset assigned to level map, so we cannot render any tiles
            if (!listOfEmptyTilesetErrorsLogged.contains(layer to chunkIndex)) {
                println("ERROR: LevelData - processTiles: No tileset assigned to level map for layer '$layer' in chunk index '$chunkIndex'!")
                listOfEmptyTilesetErrorsLogged.add(layer to chunkIndex)
            }
            return
        }
        val chunkX = chunk.chunkX
        val chunkY = chunk.chunkY
        for (tx in xStart until xEnd) {
            for (ty in yStart until yEnd) {
                val tiles = levelMap.stackedTileMapData[tx + ty * chunkWidth]
                tiles.forEach { tile ->
                    val clusterIndex = tile and 0xf           // Get bits 0-3 for cluster index
                    val tileIndex = (tile and 0xffff0) shr 4  // Get bits 4-19 for tile index in tileset
                    levelMap.listOfTileSets[clusterIndex][tileIndex]?.let { bmpSlice ->
                        val px = (tx * tileSize) + (chunkX * levelWidth * tileSize)
                        val py = (ty * tileSize) + (chunkY * levelHeight * tileSize)
                        renderCall(bmpSlice, px.toFloat(), py.toFloat())
                    }
                }
            }
        }
    }

    private fun processCollisionTiles(layer: String, gridX: Int, gridY: Int, xStart: Int, yStart: Int, xEnd: Int, yEnd: Int, levelWidth: Int, levelHeight: Int, renderCall: (BmpSlice, Float, Float) -> Unit) {
        val chunkIndex = getChunkIndex(gridX, gridY)
        val chunk = chunkLookUpTable[chunkIndex] ?: return  // error("LevelData - processTiles: No chunk mesh found for chunk index '$chunkIndex' in grid position ($gridX, $gridY)!")
        val levelMap = chunk.levelMaps[layer] ?: error("LevelData - processTiles: No level map found for layer '$layer' in chunk index '$chunkIndex'!")
        val chunkX = chunk.chunkX
        val chunkY = chunk.chunkY
        for (tx in xStart until xEnd) {
            for (ty in yStart until yEnd) {
                levelMap.stackedTileMapData[tx + ty * chunkWidth].firstOrNull()?.let { tile ->
                    val collisionIndex = (tile and 0xff00000) shr 20  // Get bits 20-27 for collision index
                    if (collisionIndex != 0) {
                        // Get collision tile from collision tileset using collisionIndex and call renderCall with it
                        val collisionTile = collisionTileSet[collisionIndex]
                        val px = (tx * tileSize) + (chunkX * levelWidth * tileSize)
                        val py = (ty * tileSize) + (chunkY * levelHeight * tileSize)
                        renderCall(collisionTile, px.toFloat(), py.toFloat())
                    }
                }
            }
        }
    }
}