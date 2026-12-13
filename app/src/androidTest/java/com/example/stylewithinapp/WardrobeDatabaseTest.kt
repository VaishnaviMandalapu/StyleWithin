package com.example.stylewithinapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WardrobeDatabaseTest {
    private val context by lazy {
        InstrumentationRegistry.getInstrumentation().targetContext
    }
    private lateinit var database: WardrobeDatabase

    @Before
    fun setUp() {
        context.deleteDatabase("stylewithin.db")
        database = WardrobeDatabase(context)
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase("stylewithin.db")
    }

    @Test
    fun clothingCanBeInsertedReadAndDeleted() {
        val id = database.addClothing(
            name = "White shirt",
            category = "Tops",
            colour = "White",
            photoPath = null,
            style = "Casual"
        )

        assertTrue("SQLite should return a valid row id", id > 0)

        val saved = database.getAllClothing().single()
        assertEquals(id, saved.id)
        assertEquals("White shirt", saved.name)
        assertEquals("Tops", saved.category)
        assertEquals("White", saved.colour)
        assertEquals("Casual", saved.style)

        assertEquals(1, database.deleteClothing(id))
        assertTrue(database.getAllClothing().isEmpty())
    }
}
