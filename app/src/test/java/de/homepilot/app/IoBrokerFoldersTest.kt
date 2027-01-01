package de.homepilot.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IoBrokerFoldersTest {
    private val id = "0_userdata.0.HomePilot.todos.users.test"
    private val folders = listOf("0_userdata.0.HomePilot", "0_userdata.0.HomePilot.todos", "0_userdata.0.HomePilot.todos.users")

    /** Kleines ioBroker: [objects] sind vorhanden, [log] merkt sich alle Aufrufe. */
    private class Fake(val objects: MutableSet<String>, val error: String? = null) {
        val log = mutableListOf<String>()
        fun emit(event: String, values: Array<Any?>) {
            val target = values[0] as String
            log.add("$event $target")
            val ack = values.last() as IoBrokerAck
            if (error != null) { ack.callback(arrayOf(error)); return }
            if (event == "setObject") {
                assertEquals("folder", (values[1] as JSONObject).getString("type"))
                objects.add(target)
                ack.callback(arrayOf(null))
            } else ack.callback(arrayOf(null, if (target in objects) JSONObject() else null))
        }
    }

    @Test
    fun parentsAreListedFromTopToBottom() {
        assertEquals(folders, IoBrokerFolders.parents(id))
        assertEquals(emptyList<String>(), IoBrokerFolders.parents("0_userdata.0.einzeln"))
        assertEquals(emptyList<String>(), IoBrokerFolders.parents("hue.0.Lampe.on"))
    }

    @Test
    fun onlyMissingFoldersAreCreatedAndAskedOnce() {
        val fake = Fake(mutableSetOf(folders.first()))
        var done = 0
        IoBrokerFolders.ensure("a", id, fake::emit) { done++ }
        assertEquals(folders.drop(1).map { "setObject $it" }, fake.log.filter { it.startsWith("setObject") })
        val calls = fake.log.size
        IoBrokerFolders.ensure("a", id, fake::emit) { done++ }
        assertEquals(calls, fake.log.size)
        assertEquals(2, done)
    }

    @Test
    fun anErrorNeverCreatesOrBlocksAnything() {
        val fake = Fake(mutableSetOf(), error = "timeout")
        var done = false
        IoBrokerFolders.ensure("b", id, fake::emit) { done = true }
        assertTrue(done)
        assertTrue(fake.log.none { it.startsWith("setObject") })
    }
}
