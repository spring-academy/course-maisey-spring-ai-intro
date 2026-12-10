package com.example.support_assistant;

import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
class SupportAssistantController {

    private static final String CONVERSATION_ID_HEADER = "X-Conversation-Id";

    private final SupportAssistantService service;

    SupportAssistantController(SupportAssistantService service) {
        this.service = service;
    }

    // curl -G "http://localhost:8080/api/v1/chat" --data-urlencode "query=Tell me about Spring AI" -H "X-Conversation-Id: 1234"
    @GetMapping(path = "/api/v{version}/chat")
    ResponseEntity<SupportResponse> chat(@RequestParam String query,
                                         @RequestHeader(value = CONVERSATION_ID_HEADER, required = false) String conversationId) {
        var id = (conversationId != null) ? conversationId : UUID.randomUUID().toString();
        var response = service.generateResponse(query, id);
        return ResponseEntity.ok().header(CONVERSATION_ID_HEADER, id).body(response);
    }

    // curl -X POST "http://localhost:8080/api/v1/chat/answers?runId=<runId>" -H "X-Conversation-Id: 1234" \
    //   -H "Content-Type: text/plain" -d "Spring Boot 4"
    @PostMapping(path = "/api/v{version}/chat/answers")
    ResponseEntity<SupportResponse> answer(@RequestParam String runId,
                                           @RequestHeader(CONVERSATION_ID_HEADER) String conversationId,
                                           @RequestBody String answer) {
        var response = service.resume(conversationId, runId, answer);
        return ResponseEntity.ok().header(CONVERSATION_ID_HEADER, conversationId).body(response);
    }

    @ExceptionHandler
    ResponseEntity<FollowUpQuestion> followUpQuestion(InteractionRequiredException interruption) {
        var runId = interruption.getRunId();
        return ResponseEntity.accepted()
                .header(CONVERSATION_ID_HEADER, runId.sessionId())
                .body(new FollowUpQuestion(runId.runId(), String.valueOf(interruption.getPayload())));
    }

    record FollowUpQuestion(String runId, String question) {
    }
}
