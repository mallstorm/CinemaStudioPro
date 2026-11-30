package com.mallstorm.cinemastudio

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class AiAssistantTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun colourProposalIsClampedAndLimitedToKnownFields() {
        val proposal = parseColorProposal("""```json
            {"look":"noir","strength":7,"exposure":-9,"contrast":3,"saturation":"x","scale":99,"comment":"ok"}
            ```""")
        assertEquals(StudioLook.NOIR, proposal.look)
        assertEquals(1f, proposal.strength)
        assertEquals(-2f, proposal.parameters().getValue("exposure"))
        assertEquals(.9f, proposal.parameters().getValue("contrast"))
        assertEquals(0f, proposal.parameters().getValue("saturation"))
        assertTrue(proposal.parameters().keys.all { it in CLIP_PARAMETER_DEFAULTS })
        assertFalse("scale" in proposal.parameters())
        assertThrows(IllegalArgumentException::class.java) { parseColorProposal("Не могу помочь") }
    }

    @Test fun onlyHttpsAddressesAreAccepted() {
        assertEquals("https://example.com/v1", normalizeAiAddress(" https://example.com/v1/chat/completions "))
        listOf("http://example.com/v1", "example.com", "https://user@example.com/v1", "").forEach {
            assertThrows(IllegalArgumentException::class.java) { normalizeAiAddress(it) }
        }
    }

    @Test fun keyIsStoredEncryptedAndNeverMovedToAnotherServer() {
        val prefs = context.getSharedPreferences("ai_connection", 0)
        val previous = prefs.all.toMap()
        try {
            prefs.edit().clear().commit()
            AiConnectionStore.save(context, "https://first.example/v1", "model", "test-secret-value")
            assertFalse(prefs.all.values.any { it.toString().contains("test-secret-value") })
            assertEquals("test-secret-value", AiConnectionStore.load(context).key)
            AiConnectionStore.save(context, "https://first.example/v2", "other", "")
            assertEquals("test-secret-value", AiConnectionStore.load(context).key)
            AiConnectionStore.save(context, "https://second.example/v1", "other", "")
            assertEquals("", AiConnectionStore.load(context).key)
        } finally {
            val edit = prefs.edit().clear()
            previous.forEach { (name, value) -> edit.putString(name, value as String) }
            edit.commit()
        }
    }

    @Test fun frameTravelsAsAnImagePart() {
        val request = aiChatRequest("model", "system", "text", byteArrayOf(1, 2, 3))
        val parts = request.getJSONArray("messages").getJSONObject(1).getJSONArray("content")
        assertEquals("data:image/jpeg;base64,AQID", parts.getJSONObject(1).getJSONObject("image_url").getString("url"))
    }
}
