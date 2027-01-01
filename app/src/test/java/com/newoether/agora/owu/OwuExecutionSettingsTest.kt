package com.newoether.agora.owu

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class OwuExecutionSettingsTest {
    @Test fun disabledTerminalExcludesAgentsAndClearsItsDirectory() {
        val ordinary = OwuChoice("api-model", "API")
        val agent = OwuChoice("agent:telegram:codex:model", "Codex")
        assertTrue(ordinary.availableForMachine(""))
        assertFalse(agent.availableForMachine(""))
        val patch = OwuExecutionSettings(directory = "/old", toolIds = emptyList()).patch()
        assertEquals("", patch.string("machine_id"))
        assertEquals("", patch.string("working_directory"))
        assertEquals(JsonArray(emptyList()), patch["tool_ids"])
    }

    @Test fun switchingTerminalNeverOffersAnotherTerminalsAgent() {
        val first = OwuChoice("agent:telegram:codex:model", "Codex")
        val second = OwuChoice("agent:other:codex:model", "Codex")
        assertTrue(first.availableForMachine("telegram"))
        assertFalse(first.availableForMachine("other"))
        assertTrue(second.availableForMachine("other"))
    }

    @Test fun encodedMachineIdsAndServerMetadataAreRespected() {
        assertTrue(OwuChoice("agent:template%3Awork:codex:model", "Codex").availableForMachine("template:work"))
        val metadata = jsonObject("agent" to jsonObject("machine_id" to "actual".j()))
        assertTrue(OwuChoice("agent:old:codex:model", "Codex", metadata).availableForMachine("actual"))
        assertFalse(OwuChoice("agent:old:codex:model", "Codex", metadata).availableForMachine("old"))
    }

    @Test fun explicitlyEmptyToolsDoNotReenableUserDefaults() {
        val defaults = jsonObject("tool_ids" to JsonArray(listOf("search".j())))
        val disabled = jsonObject("machine_id" to "".j(), "tool_ids" to JsonArray(emptyList()))
        assertEquals(emptyList<String>(), OwuExecutionSettings.fromChat(disabled, defaults).toolIds)
        assertEquals(listOf("search"), OwuExecutionSettings.fromChat(JsonObject(emptyMap()), defaults).toolIds)
    }
}
