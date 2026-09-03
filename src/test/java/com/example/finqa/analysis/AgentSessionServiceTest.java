package com.example.finqa.analysis;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.example.finqa.synthetic.SyntheticFilingEvidence;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;

import static org.assertj.core.api.Assertions.assertThat;

class AgentSessionServiceTest {

    @TempDir
    Path sessionDirectory;

    @Test
    void springAiChatMemoryStoresConversationMessagesBySessionId() {
        ChatMemory chatMemory = MessageWindowChatMemory.builder()
                .maxMessages(20)
                .build();
        AgentSessionService service = new AgentSessionService(
                new ObjectMapper(), sessionDirectory, chatMemory);

        service.rememberUserMessage("demo-memory", "Analyze Acme profitability.");
        service.rememberAssistantMessage("demo-memory", "Acme profitability improved.");

        List<Message> messages = service.chatMemoryMessages("demo-memory");

        assertThat(messages)
                .extracting(Message::getMessageType)
                .containsExactly(MessageType.USER, MessageType.ASSISTANT);
        assertThat(messages)
                .extracting(Message::getText)
                .containsExactly("Analyze Acme profitability.", "Acme profitability improved.");
        assertThat(service.chatMemoryMessages("other-session")).isEmpty();
    }

    @Test
    void missingSpringAiChatMemoryKeepsSessionServiceOptionalForUnitTests() {
        AgentSessionService service = new AgentSessionService(new ObjectMapper(), sessionDirectory);

        service.rememberUserMessage("demo-memory", "Analyze Acme profitability.");

        assertThat(service.chatMemoryMessages("demo-memory")).isEmpty();
    }

    @Test
    void save_toleratesEvidenceWithMissingMemoryMetadata() {
        AgentSessionService service = new AgentSessionService(new ObjectMapper(), sessionDirectory);
        AgentSession session = service.getOrCreate("nullable-evidence-session");
        session.storeEvidence(List.of(new SyntheticFilingEvidence(
                "DOC-1",
                "Synthetic Company",
                null,
                null,
                "annual_report",
                "snippet",
                Map.of())));

        service.save(session);
        AgentSession reloaded = service.getOrCreate("nullable-evidence-session");

        assertThat(reloaded.knownTickers()).isEmpty();
        assertThat(reloaded.knownYears()).isEmpty();
        assertThat(reloaded.snapshot().evidence()).hasSize(1);
    }
}
