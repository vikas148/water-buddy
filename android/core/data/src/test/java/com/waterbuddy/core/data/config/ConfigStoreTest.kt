package com.waterbuddy.core.data.config

import com.waterbuddy.core.model.Activity
import com.waterbuddy.core.model.Climate
import com.waterbuddy.core.model.Mood
import com.waterbuddy.core.mood.MessagePacks
import com.waterbuddy.core.network.ConfigDto
import com.waterbuddy.core.network.GoalDto
import com.waterbuddy.core.network.LineDto
import com.waterbuddy.core.network.MaintenanceDto
import com.waterbuddy.core.network.MessagesDto
import com.waterbuddy.core.network.SettingsDto
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigStoreTest {
    private val dir: File = Files.createTempDirectory("config").toFile()
    private val store = ConfigStore(File(dir, "remote_config.json"))

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    @Test
    fun beforeTheFirstFetchEverythingIsBuiltIn() {
        val c = store.current()
        assertTrue(c.isOn(Flag.PEEK_OVERLAY))
        assertFalse(c.isOn(Flag.FRIENDS))
        assertEquals(1, c.minSupportedVersion)
        assertNull(c.maintenanceMessage)
        assertEquals(MessagePacks.BUILT_IN, c.messages)
    }

    @Test
    fun readsFlagsSettingsAndLinesAndKeepsThemAcrossRestarts() {
        val dto = ConfigDto(
            flags = mapOf("peek_overlay" to false, "friends" to true, "something_new" to true),
            config = SettingsDto(
                minSupportedVersion = 4,
                maintenance = MaintenanceDto(enabled = true, message = " Back at 5 PM "),
                goal = GoalDto(mlPerKg = 30, activityMl = mapOf("HIGH" to 900, "EXTREME" to 5)),
            ),
            messages = MessagesDto(reminder = mapOf("HAPPY" to listOf(LineDto("Hi from the panel")), "GRUMPY" to listOf(LineDto("?")))),
        )
        store.save("\"v1\"", dto)

        val c = ConfigStore(File(dir, "remote_config.json")).current()
        assertFalse(c.isOn(Flag.PEEK_OVERLAY))
        assertTrue(c.isOn(Flag.FRIENDS))
        assertEquals(4, c.minSupportedVersion)
        assertEquals("Back at 5 PM", c.maintenanceMessage)
        assertEquals(30, c.goal.mlPerKg)
        assertEquals(900, c.goal.activityMl[Activity.HIGH])
        assertEquals(350, c.goal.activityMl[Activity.MODERATE]) // not sent: built in
        assertEquals(500, c.goal.climateMl[Climate.HOT])
        assertEquals("Hi from the panel", MessagePacks.pick(Mood.HAPPY, pack = c.messages))
        assertEquals("\"v1\"", store.etag)
    }

    @Test
    fun maintenanceOffOrBlankShowsNoBanner() {
        store.save(null, ConfigDto(config = SettingsDto(maintenance = MaintenanceDto(enabled = false, message = "Old message"))))
        assertNull(store.current().maintenanceMessage)
        store.save(null, ConfigDto(config = SettingsDto(maintenance = MaintenanceDto(enabled = true, message = "  "))))
        assertNull(store.current().maintenanceMessage)
    }

    @Test
    fun anUnreadableFileMeansBuiltInValues() {
        File(dir, "remote_config.json").writeText("{broken")
        assertEquals(RemoteConfig.DEFAULT, store.current())
    }
}
