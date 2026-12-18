package app.fotobunker.optimise

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.IOException

class CurrentPresetTest {
    private val fetched =
        BuiltInPresets.all.map { it.copy(photoWebpQuality = it.photoWebpQuality - 1) }
    private var remote: () -> List<OptimisePreset> = { fetched }
    private val store = FakePresetStore()

    private fun currentPreset() = CurrentPreset(store, { remote() })

    @Test
    fun `uses the server's values for the selected preset and keeps the list for later`() =
        runTest {
            store.selected = "space_saver"

            val preset = currentPreset().get()

            assertEquals("space_saver", preset.name)
            assertEquals(84, preset.photoWebpQuality)
            assertEquals(fetched, store.cachedList)
        }

    @Test
    fun `balanced is the default when nothing was selected`() =
        runTest {
            assertEquals("balanced", currentPreset().get().name)
        }

    @Test
    fun `works offline from the last list that was fetched`() =
        runTest {
            currentPreset().get()
            remote = { throw IOException("offline") }

            assertEquals(89, currentPreset().get().photoWebpQuality)
        }

    @Test
    fun `falls back to the built-in balanced values when no list was ever fetched`() =
        runTest {
            remote = { throw IOException("offline") }

            val preset = currentPreset().get()

            assertEquals(BuiltInPresets.balanced, preset)
            assertEquals(4000, preset.photoLongSidePixels)
            assertEquals(90, preset.photoWebpQuality)
            assertEquals(90, preset.hdrPhotoJpegQuality)
        }

    @Test
    fun `a selected name the list does not have falls back to balanced`() =
        runTest {
            store.selected = "gone"

            assertEquals("balanced", currentPreset().get().name)
        }

    @Test
    fun `the built-in presets follow the quality table`() {
        assertEquals(listOf(2560, 4000, null), BuiltInPresets.all.map { it.photoLongSidePixels })
        assertEquals(listOf(85, 90, 92), BuiltInPresets.all.map { it.photoWebpQuality })
        assertNotNull(BuiltInPresets.named("high_quality"))
    }
}

private class FakePresetStore : PresetStore {
    var selected: String? = null
    var cachedList: List<OptimisePreset>? = null

    override suspend fun selectedName() = selected

    override suspend fun cachedPresets() = cachedList

    override suspend fun cachePresets(presets: List<OptimisePreset>) {
        cachedList = presets
    }
}
