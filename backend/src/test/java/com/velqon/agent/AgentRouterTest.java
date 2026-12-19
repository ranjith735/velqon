package com.velqon.agent;

import com.velqon.llm.LlmClient;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class AgentRouterTest {

    @Test
    void runAs_prependsRoleInstructionForAllFourRoles() {
        AtomicReference<String> captured = new AtomicReference<>();
        LlmClient fakeLlm = prompt -> {
            captured.set(prompt);
            return "ok";
        };
        AgentRouter router = new AgentRouter(fakeLlm);

        for (AgentRole role : AgentRole.values()) {
            router.runAs(role, "Do task");
            assertTrue(captured.get().contains(role.getSystemInstruction()));
            assertTrue(captured.get().endsWith("Do task"));
        }
    }
}
