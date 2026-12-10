---
title: Your First Agent
---

Until now `SupportAssistantService` called the `ChatClient` directly. It added the RAG advisor, the ticket tools and the conversation id to every call, and read the answer as a `SupportResponse`.

Spring AI Agent puts one abstraction on top of that, the `Agent<I, O>` interface. An agent takes an input of type `I` and returns an output of type `O`, and every call of an agent is a **run**. The `ChatClientAgent` is the simplest kind of agent. It exposes a `ChatClient` that you already have as an `Agent`, so all your advisors, tools and the structured output keep working.

## Prepare the ChatClient

A `ChatClientAgent` builds the request to the `ChatClient` itself. It sends the conversation of the run followed by the new input, so you cannot add advisors or tools per call anymore. Everything the assistant needs moves into the defaults of the `ChatClient`.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
text: "import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;"
description: Move the RAG advisor and the ticket tools into the ChatClient
after: 1
cascade: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
hidden: true
cascade: true
text: |
  import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
  import org.springframework.ai.chat.prompt.PromptTemplate;
  import org.springframework.ai.vectorstore.SearchRequest;
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
text: "public ChatClient chatClient(ChatClient.Builder builder,"
before: 1
after: 19
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
hidden: true
text: |2
      @Bean
      public ChatClient chatClient(ChatClient.Builder builder,
                                   @Value("classpath:/prompts/system-prompt.st") Resource systemPrompt,
                                   @Value("classpath:/prompts/rag-prompt.st") Resource ragPrompt,
                                   VectorStore vectorStore,
                                   SupportTicketService supportTicketService,
                                   ToolCallbackProvider tools,
                                   SelfRefineEvaluationAdvisor selfRefineEvaluationAdvisor,
                                   @Value("classpath:skills") Resource skillsResource) {
          var ragAdvisor = QuestionAnswerAdvisor.builder(vectorStore)
                  .searchRequest(SearchRequest.builder().topK(4).similarityThreshold(0.4).build())
                  .promptTemplate(PromptTemplate.builder().resource(ragPrompt).build())
                  .build();
          return builder
                  .defaultSystem(systemPrompt)
                  .defaultAdvisors(AdvisorParams.ENABLE_NATIVE_STRUCTURED_OUTPUT)
                  .defaultAdvisors(
                          new SimpleLoggerAdvisor(Ordered.LOWEST_PRECEDENCE),
                          ragAdvisor,
                          selfRefineEvaluationAdvisor)
                  .defaultTools(
                          supportTicketService,
                          tools,
                          SkillsTool.builder().addSkillsResource(skillsResource).build(),
                          ShellTools.builder().build(),
                          TodoWriteTool.builder().build())
                  .build();
      }
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
text: "var ragAdvisor = QuestionAnswerAdvisor.builder(vectorStore)"
description: The RAG advisor is now a default advisor
after: 3
```

The RAG advisor is the same one the service created before, with the same search request and the same prompt template. It is now a default advisor, so it runs for every request of this client.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
text: "                        supportTicketService,"
description: The ticket tools are now default tools
```

The ticket tools join the other default tools in the same way.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
text: "                        ragAdvisor,"
description: No more chat memory advisor
before: 2
after: 1
```

One advisor is gone, the `MessageChatMemoryAdvisor`. An agent carries the conversation in its run, so a memory advisor would add the history a second time. You keep the conversation across requests with a feature of the agent instead, in the next step.

The `SelfRefineEvaluationAdvisor` is still in place. It keeps working inside the agent, and the next section replaces it with a graph.

## Create the Agent

Create a new configuration class for the agent.

```editor:append-lines-to-file
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
description: Create the SupportAgentConfiguration
text: |
  package com.example.support_assistant;

  import org.springframework.ai.agent.Agent;
  import org.springframework.ai.agent.chatclient.ChatClientAgent;
  import org.springframework.ai.agent.session.SessionFeature;
  import org.springframework.ai.chat.client.ChatClient;
  import org.springframework.ai.session.DefaultSessionService;
  import org.springframework.ai.session.InMemorySessionRepository;
  import org.springframework.ai.session.SessionService;
  import org.springframework.context.annotation.Bean;
  import org.springframework.context.annotation.Configuration;

  @Configuration
  class SupportAgentConfiguration {

      @Bean
      SessionService sessionService() {
          return DefaultSessionService.builder()
                  .sessionRepository(InMemorySessionRepository.builder().build())
                  .build();
      }

      @Bean
      Agent<String, SupportResponse> supportAgent(ChatClient chatClient, SessionService sessionService) {
          return ChatClientAgent.builder(chatClient)
                  .outputType(SupportResponse.class)
                  .enable(new SessionFeature(sessionService))
                  .build();
      }
  }
```

The class is short, but it shows the line between what Spring AI provides and what Spring AI Agent adds on top.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "SessionService sessionService() {"
description: The Session API of Spring AI
after: 4
```

The `SessionService` is part of **Spring AI 2.1** itself, in the `org.springframework.ai.session` package. It stores the messages of a conversation as events of a session and replaces the older `ChatMemory`. This lab keeps the sessions in memory. For production, Spring AI 2.1 also offers a JDBC repository with its own starter.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "return ChatClientAgent.builder(chatClient)"
description: The ChatClient becomes an agent
after: 1
```

This is the part that **Spring AI Agent** adds. `ChatClientAgent.builder(..)` wraps your `ChatClient`, and `outputType(..)` makes it an `Agent<String, SupportResponse>`. The agent converts the answer of the model into the record for you, so you no longer call `.entity(..)` yourself.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: ".enable(new SessionFeature(sessionService))"
description: A feature joins the run
```

A **feature** adds behavior to every run of an agent, without changing the agent itself. The `SessionFeature` loads the conversation of the session when a run starts and appends the new messages to it when the run completes. It is the bridge between the Session API of Spring AI and the runs of Spring AI Agent.

## Use the Agent in the Service

The service no longer needs the `ChatClient`, the vector store or the ticket service. It only needs the agent.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantService.java
text: "package com.example.support_assistant;"
description: Call the agent from the service
after: 54
cascade: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantService.java
hidden: true
text: |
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
  }
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantService.java
text: "return supportAgent.result(question, RunIdentification.forSession(conversationId)).output();"
description: One run of the agent
```

`result(..)` runs the agent on the current thread and returns an `AgentRunResult`. Besides the `output()`, the result also holds the messages of the conversation and the token usage of the whole run.

The `RunIdentification` names the run. It has two parts. The **session id** keys the conversation that the `SessionFeature` keeps, so here it is the conversation id from the HTTP header. The **run id** keys the checkpoints of a run, and `forSession(..)` generates a new one. You need the run id again at the end of the lab.

## Remove the Old Human in the Loop

The `AskUserQuestionToolAdvisor` from the previous lab was added per call, and an agent does not accept advisors per call. So remove the old human in the loop for now. The last section of this lab brings it back in a way that fits an agent much better.

First, the controller goes back to a single endpoint.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantController.java
text: "package com.example.support_assistant;"
description: Remove the question and answer endpoints
after: 69
cascade: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantController.java
hidden: true
text: |
  package com.example.support_assistant;

  import org.springframework.http.ResponseEntity;
  import org.springframework.web.bind.annotation.GetMapping;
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
  }
```

Then delete the handler and the advisor.

```terminal:execute
command: rm -r ~/sample-app/src/main/java/com/example/support_assistant/tools ~/sample-app/src/main/java/com/example/support_assistant/advisor/AskUserQuestionToolAdvisor.java
session: 1
```

## Run the Support Assistant

```terminal:execute
command: cd ~/sample-app && ./mvnw spring-boot:run
session: 2
```

{{< note >}}
Wait for "Started SupportAssistantApplication" in the logs before continuing.
{{< /note >}}

## Test It

Ask a question that the knowledge base can answer, and send a conversation id with it.

```terminal:execute
command: |
  curl -G "http://localhost:8080/api/v1/chat" --data-urlencode "query=What are the key features of VMware Tanzu Spring?" -H "X-Conversation-Id: tanzu"
session: 1
```

The answer looks the same as before, with its category and its text. In the logs you can still see the evaluation of the `SelfRefineEvaluationAdvisor`, because the agent runs the `ChatClient` with all its advisors.

Now ask a follow up question in the same conversation.

```terminal:execute
command: |
  curl -G "http://localhost:8080/api/v1/chat" --data-urlencode "query=Which of these features help with security?" -H "X-Conversation-Id: tanzu"
session: 1
```

The question only makes sense together with the first one, and the assistant still understands it. The `SessionFeature` loaded the first question and answer from the session when the second run started.
