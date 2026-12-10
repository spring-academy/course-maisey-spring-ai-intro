package com.example.support_assistant;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.stereotype.Service;

@Service
class SupportAssistantService {

    private final Agent<String, SupportResponse> supportAgent;

    SupportAssistantService(Agent<String, SupportResponse> supportAgent) {
        this.supportAgent = supportAgent;
    }

    SupportResponse generateResponse(String query, String conversationId) {
        var question = "Answer the following question with a short, well-structured explanation: " + query;
        return supportAgent.result(question, RunIdentification.forSession(conversationId)).output();
    }

    SupportResponse resume(String conversationId, String runId, String answer) {
        return supportAgent.resumeResult(new RunIdentification(conversationId, runId), answer).output();
    }
}
