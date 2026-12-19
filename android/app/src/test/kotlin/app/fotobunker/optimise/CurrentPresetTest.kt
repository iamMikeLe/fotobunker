package app.fotobunker.optimise

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class CurrentPresetTest {
    private val fetched =
        BuiltInPresets.all.map { it.copy(photoWebpQuality = it.photoWebpQuality - 1) }
    private var remote: () -> List<OptimisePreset> = { fetched }
    private val store = FakePresetStore()

    private var clock = 0L

    private var serverDefault = "balanced"

    private fun currentPreset() = CurrentPreset(store, { PresetCatalog(remote(), serverDefault) }, { clock })

    @Test
    fun `resetting forgets the choice, the remembered list and the copy in memory`() =
        runTest {
            store.selected = "space_saver"
            val current = currentPreset()
            current.get()
            serverDefault = "high_quality"
            store.selected = "space_saver"

            current.reset()

            assertEquals(null, store.selected)
            assertEquals(null, store.cachedList)
            // The next read asks the server again instead of using the copy kept for a few minutes.
            assertEquals("high_quality", current.get().name)
        }

    @Test
    fun `uses the server's values for the selected preset and keeps the list for later`() =
        runTest {
            store.selected = "space_saver"

            val preset = currentPreset().get()

            assertEquals("space_saver", preset.name)
            assertEquals(84, preset.photoWebpQuality)
            assertEquals(PresetCatalog(fetched, "balanced"), store.cachedList)
        }

    @Test
    fun `the server's default is used when nothing was selected, and remembered offline`() =
        runTest {
            serverDefault = "space_saver"
            assertEquals("space_saver", currentPreset().get().name)

            remote = { throw IOException("offline") }
            assertEquals("space_saver", currentPreset().get().name)
        }

    @Test
    fun `a server default the list does not have falls back to balanced`() =
        runTest {
            serverDefault = "gone"

            assertEquals("balanced", currentPreset().get().name)
        }

    @Test
    fun `a chosen preset beats the server's default`() =
        runTest {
            serverDefault = "space_saver"
            store.selected = "high_quality"

            assertEquals("high_quality", currentPreset().get().name)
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
    fun `asks the server once in a few minutes, not for every photo`() =
        runTest {
            var fetches = 0
            remote = { fetches++.let { fetched } }
            val current = currentPreset()

            current.get()
            clock += 60_000
            current.get()
            assertEquals(1, fetches)

            clock += 10 * 60_000
            current.get()
            assertEquals(2, fetches)
        }

    @Test
    fun `an unreachable server is not asked again for every photo`() =
        runTest {
            var fetches = 0
            remote = {
                fetches++
                throw IOException("offline")
            }
            val current = currentPreset()

            current.get()
            current.get()
            current.get()
            assertEquals(1, fetches)

            clock += 2 * 60_000
            assertEquals("balanced", current.get().name)
            assertEquals(2, fetches)
        }

    @Test
    fun `the built-in presets follow the quality table`() {
        assertEquals(listOf(2560, 4000, null), BuiltInPresets.all.map { it.photoLongSidePixels })
        assertEquals(listOf(85, 90, 92), BuiltInPresets.all.map { it.photoWebpQuality })
    }
}

private class FakePresetStore : PresetStore {
    var selected: String? = null
    var cachedList: PresetCatalog? = null

    override suspend fun selectedName() = selected

    override suspend fun setSelectedName(name: String) {
        selected = name
    }

    override suspend fun cachedCatalog() = cachedList

    override suspend fun cacheCatalog(catalog: PresetCatalog) {
        cachedList = catalog
    }

    override suspend fun clear() {
        selected = null
        cachedList = null
    }
}
