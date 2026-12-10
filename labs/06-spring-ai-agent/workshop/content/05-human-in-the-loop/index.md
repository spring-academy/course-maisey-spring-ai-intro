---
title: Human In The Loop
---

In the previous lab the assistant could ask the user for the Spring Boot version. The price was high. A handler kept the thread of the request waiting on a `CompletableFuture`, the client had to poll for the question on a second endpoint, and the answer had to arrive within five minutes, while the application was not restarted.

Spring AI Agent solves this with two concepts that work together. An **interrupt** ends the run with a question for the user, and a **checkpoint** saves the state of the run, so that it can continue later. The HTTP request returns the question right away, and a second request resumes the run with the answer.

In this section you put a version check in front of the graph. A small agent decides whether the question needs a Spring Boot version that the user did not give yet, and if so, the graph asks for it.

## Write the Prompt of the Version Check

```editor:append-lines-to-file
file: ~/sample-app/src/main/resources/prompts/version-check-prompt.st
description: Create the prompt of the version check
text: |
  You check the questions for a Spring support assistant before it answers them.
  The right answer to many Spring questions depends on the Spring Boot version, for example how to configure a feature.
  Decide whether the latest question of the user needs the Spring Boot version, and whether the user did not tell you the version yet, neither in the question nor earlier in the conversation.
  Only if both are true, set versionMissing to true and write a short followUpQuestion that asks the user for the Spring Boot version.
  Otherwise set versionMissing to false and leave followUpQuestion empty.
```

## Extend the Graph

The graph gets a third agent for the version check, two new nodes in front of the answer step, and the `CheckpointFeature`.

```editor:insert-lines-before-line
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
line: 3
description: Add the version check to the graph
cascade: true
text: |
  import org.springframework.ai.agent.InteractionRequiredException;
  import org.springframework.ai.agent.checkpoint.CheckpointFeature;
  import org.springframework.core.ParameterizedTypeReference;
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "Agent<String, SupportResponse> supportAgent(ChatClient chatClient,"
before: 1
after: 2
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
hidden: true
cascade: true
text: |2
      @Bean
      Agent<String, VersionCheck> versionCheckAgent(ChatClient.Builder builder,
                                                    @Value("classpath:/prompts/version-check-prompt.st") Resource versionCheckPrompt) {
          var versionCheckClient = builder
                  .defaultSystem(versionCheckPrompt)
                  .defaultAdvisors(AdvisorParams.toolCallingAdvisorAutoRegister(false))
                  .defaultOptions(ChatOptions.builder().temperature(0.0))
                  .build();
          return ChatClientAgent.of(versionCheckClient, VersionCheck.class);
      }

      @Bean
      Agent<String, SupportResponse> supportAgent(ChatClient chatClient,
                                                  Agent<String, Evaluation> judgeAgent,
                                                  Agent<String, VersionCheck> versionCheckAgent,
                                                  SessionService sessionService) {
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "Node<String, SupportResponse> answer = AgentNodes.subAgent(\"answer\", assistant);"
after: 0
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
hidden: true
cascade: true
text: |2
          Node<String, Question> check = AgentNodes.builder("check")
                  .inputType(String.class)
                  .outputType(Question.class)
                  .action((text, context) -> new Question(text, versionCheckAgent
                          .nestedResult(text, context, "versionCheck", ExecutionContextPropagation.FORKED)
                          .output()))
                  .build();

          Node<Question, String> askVersion = AgentNodes.builder("askVersion")
                  .inputType(Question.class)
                  .outputType(String.class)
                  .action((question, context) -> {
                      String version = context.consumeResumeValue(ParameterizedTypeReference.forType(String.class));
                      if (version == null) {
                          throw new InteractionRequiredException(question.versionCheck().followUpQuestion(),
                                  context.getRunId(), context.getPath() + "askVersion");
                      }
                      return question.text() + " I use " + version + ".";
                  })
                  .build();

          Node<String, SupportResponse> answer = AgentNodes.subAgent("answer", assistant);
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: ".edge(g.start, answer)"
after: 0
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
hidden: true
cascade: true
text: |2
                          .edge(g.start, check)
                          .conditionalEdge(check, askVersion, Question::versionMissing)
                          .transformingEdge(check, answer, Question::text)
                          .edge(askVersion, answer)
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: ".enable(new SessionFeature(sessionService))"
after: 0
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
hidden: true
cascade: true
text: |2
                  .enable(new SessionFeature(sessionService))
                  .enable(new CheckpointFeature())
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "record Evaluation(int rating, String feedback) {"
after: 1
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
hidden: true
text: |2
      record VersionCheck(boolean versionMissing, String followUpQuestion) {
      }

      record Question(String text, VersionCheck versionCheck) {

          boolean versionMissing() {
              return versionCheck.versionMissing();
          }
      }

      record Evaluation(int rating, String feedback) {
      }
```

Walk through the new parts.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "Agent<String, VersionCheck> versionCheckAgent(ChatClient.Builder builder,"
description: A small agent with one job
after: 8
```

The version check is a third `ChatClientAgent`, built like the judge. It has a focused prompt, no tools, and it answers with the `VersionCheck` record.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "Node<String, Question> check = AgentNodes.builder(\"check\")"
description: The check node
after: 6
```

The check node runs the version check forked, so it sees the earlier messages of the conversation without adding anything to it. It returns a `Question`, which keeps the text of the question together with the result of the check, because the nodes after it need both.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "Node<Question, String> askVersion = AgentNodes.builder(\"askVersion\")"
description: The interrupt node
after: 11
```

The askVersion node is where the run pauses, and it runs twice.

The first time, there is no resume value yet, so `consumeResumeValue(..)` returns `null`. The node throws an `InteractionRequiredException` with the follow up question as its payload. This is not an error. It ends the run as **interrupted**, and `result(..)` throws the exception to your code.

The second time is after you resumed the run with the answer of the user. Now `consumeResumeValue(..)` returns that answer, and the node adds the version to the question for the answer step.

For the common case, where the answer of the user is all that the next node needs, Spring AI Agent has the built-in `AgentNodes.interrupt(..)` node. This graph also needs the text of the question, so it uses its own node with the same logic.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: ".edge(g.start, check)"
description: The new start of the graph
after: 3
```

The graph now starts with the check. A conditional edge goes to askVersion when the version is missing. Otherwise the next edge takes the text of the question and goes straight to the answer step. After askVersion, the question with the version goes to the answer step as well, and from there on the graph is the one you already know.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: ".enable(new CheckpointFeature())"
description: Checkpoints make the run resumable
```

The `CheckpointFeature` saves a checkpoint after every node, with the output of the node, the conversation and the storage of the run. When a run is resumed, the graph continues from the last checkpoint and executes the node that interrupted it again. The check before it is not repeated, so its model call is not paid twice.

This is also the reason why the check is a node of its own. A run can only resume from a checkpoint, so at least one node has to complete before a run is interrupted.

By default the checkpoints are kept in memory and deleted when the run completes. With `new CheckpointFeature(new FileCheckpointStore(directory))` they are written to files, and a run can even be resumed after a restart of the application.

## Return the Question and Resume the Run

Now the service needs a second method, which resumes a run.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantService.java
text: "return supportAgent.result(question, RunIdentification.forSession(conversationId)).output();"
description: Resume a run with the answer of the user
after: 1
cascade: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantService.java
hidden: true
text: |2
          return supportAgent.result(question, RunIdentification.forSession(conversationId)).output();
      }

      SupportResponse resume(String conversationId, String runId, String answer) {
          return supportAgent.resumeResult(new RunIdentification(conversationId, runId), answer).output();
      }
```

`resumeResult(..)` takes the `RunIdentification` of the interrupted run and the answer of the user, which becomes the resume value. Both ids matter here. The run id finds the checkpoint, and the session id lets the `SessionFeature` continue the right conversation.

The controller turns an interrupted run into an HTTP response, and offers an endpoint for the answer.

```editor:insert-lines-before-line
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantController.java
line: 3
description: Add the follow up question and the answer endpoint
cascade: true
text: |
  import org.springframework.ai.agent.InteractionRequiredException;
  import org.springframework.web.bind.annotation.ExceptionHandler;
  import org.springframework.web.bind.annotation.PostMapping;
  import org.springframework.web.bind.annotation.RequestBody;
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantController.java
text: "return ResponseEntity.ok().header(CONVERSATION_ID_HEADER, id).body(response);"
after: 2
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantController.java
hidden: true
text: |2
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
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantController.java
text: "ResponseEntity<FollowUpQuestion> followUpQuestion(InteractionRequiredException interruption) {"
description: An interrupted run becomes an HTTP response
before: 1
after: 5
```

The chat endpoint did not change at all. When a run is interrupted, the `InteractionRequiredException` leaves the service, and this exception handler turns it into a response with the status `202 Accepted`. The body holds the run id and the question. The client shows the question to the user and sends the answer to the new endpoint, together with the run id.

Compare this with the previous lab. There is no `CompletableFuture`, no thread that waits, no polling endpoint, and no map of handlers per conversation. The state of the paused run lives in the checkpoint, and nowhere else.

## Test It

Wait until DevTools restarted the application, then ask a question that depends on the Spring Boot version, without naming the version.

```terminal:execute
command: |
  curl -s -w "\nHTTP %{http_code}\n" -G "http://localhost:8080/api/v1/chat" \
    --data-urlencode "query=How do I configure virtual threads in my Spring Boot application?" \
    -H "X-Conversation-Id: threads" | tee /tmp/follow-up.json
session: 1
```

The request returns right away with the status `202` and a follow up question. In the logs you see `Node check completed`, and then the run stops. The thread that handled the request is free again.

Answer the question. The command reads the run id from the response you just got.

```terminal:execute
command: |
  curl -s -X POST "http://localhost:8080/api/v1/chat/answers?runId=$(head -n 1 /tmp/follow-up.json | jq -r .runId)" \
    -H "X-Conversation-Id: threads" -H "Content-Type: text/plain" -d "Spring Boot 4"
session: 1
```

The run continues where it stopped. In the logs you see `Node askVersion completed` with the question and the version, followed by the answer and the review steps. The check is not executed a second time.

Now ask a follow up question in the same conversation.

```terminal:execute
command: |
  curl -s -w "\nHTTP %{http_code}\n" -G "http://localhost:8080/api/v1/chat" \
    --data-urlencode "query=How do I use virtual threads for scheduled tasks?" \
    -H "X-Conversation-Id: threads"
session: 1
```

This time the answer comes with the status `200`. The version check saw the earlier messages of the session, including the version you gave, so there was nothing to ask.

## What You Built

The support assistant is now an agent built from other agents. The `ChatClient` from the previous labs does the real work as a `ChatClientAgent`, a graph adds a version check and a judge around it, and two features add conversation memory and checkpoints to every run.

The `SelfRefineEvaluationAdvisor`, the `AskUserQuestionToolAdvisor` and the `AskUserQuestionHandler` are gone. Their job is done by a few nodes and edges, which you can read from top to bottom.

To go further, look at the capabilities that this lab left out. Stream the events of a run to a user interface with `run(..)`, run nodes in parallel with `AgentNodes.parallel(..)`, write checkpoints to files, and call or expose agents over A2A. The article describes all of them, and so does the [design document](https://github.com/spring-projects-experimental/spring-ai-agent/blob/main/DESIGN.md) of the project.
