package com.example.finqa.analysis;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.core.env.Environment;

@Service
public class AgentSessionService {

    private final ConcurrentMap<String, AgentSession> sessions = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;
    private final Path sessionDirectory;
    private final ChatMemory chatMemory;

    @Autowired
    public AgentSessionService(
            ObjectMapper objectMapper,
            Environment environment,
            ObjectProvider<ChatMemory> chatMemoryProvider) {
        this(
                objectMapper,
                Path.of(environment.getProperty("agent.sessions.path", "data/agent-sessions")),
                chatMemoryProvider.getIfAvailable());
    }

    public AgentSessionService(ObjectMapper objectMapper, Path sessionDirectory) {
        this(objectMapper, sessionDirectory, null);
    }

    AgentSessionService(ObjectMapper objectMapper, Path sessionDirectory, ChatMemory chatMemory) {
        this.objectMapper = objectMapper;
        this.sessionDirectory = sessionDirectory;
        this.chatMemory = chatMemory;
    }

    public AgentSession getOrCreate(String requestedSessionId) {
        String sessionId = requestedSessionId == null || requestedSessionId.isBlank()
                ? UUID.randomUUID().toString()
                : requestedSessionId.trim();
        return sessions.computeIfAbsent(sessionId, this::loadOrCreate);
    }

    public void save(AgentSession session) {
        try {
            Files.createDirectories(sessionDirectory);
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(sessionPath(session.sessionId()).toFile(),
                    session.snapshot());
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to persist agent session " + session.sessionId(), ex);
        }
    }

    public Path sessionPath(String sessionId) {
        String encoded = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(sessionId.getBytes(StandardCharsets.UTF_8));
        return sessionDirectory.resolve(encoded + ".json");
    }

    public void rememberUserMessage(String sessionId, String content) {
        if (chatMemory != null) {
            chatMemory.add(sessionId, new UserMessage(content));
        }
    }

    public void rememberAssistantMessage(String sessionId, String content) {
        if (chatMemory != null) {
            chatMemory.add(sessionId, new AssistantMessage(content));
        }
    }

    public java.util.List<Message> chatMemoryMessages(String sessionId) {
        if (chatMemory == null) {
            return java.util.List.of();
        }
        return chatMemory.get(sessionId);
    }

    private AgentSession loadOrCreate(String sessionId) {
        Path path = sessionPath(sessionId);
        if (!Files.exists(path)) {
            return new AgentSession(sessionId);
        }
        try {
            AgentSessionSnapshot snapshot = objectMapper.readValue(path.toFile(), AgentSessionSnapshot.class);
            return AgentSession.fromSnapshot(snapshot);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load agent session " + sessionId, ex);
        }
    }
}
