---
title: Watch the Agent Work
---

A graph of agents does several things for one request, and right now you only see the final answer. In this section you add **listeners** that log the steps of a run.

Spring AI already gives you observability for every model call and tool call, as you saw in the observability lab. Spring AI Agent adds events on top of that, which tell you what an agent does. Each run publishes events when a node starts and completes, when a model or a tool is called, when a message is added to the conversation, and when the run itself starts, completes or is interrupted.

## Add the Listeners

```editor:insert-lines-before-line
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
line: 3
description: Log the steps of every run
cascade: true
text: |
  import org.slf4j.Logger;
  import org.slf4j.LoggerFactory;
  import org.springframework.ai.agent.AgentListener;
  import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
  import org.springframework.ai.agent.graph.NodeEvent.NodeCompletedEvent;
  import org.springframework.ai.agent.tools.ToolEvent.ToolCallStartedEvent;
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "class SupportAgentConfiguration {"
after: 0
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
hidden: true
cascade: true
text: |
  class SupportAgentConfiguration {

      private static final Logger log = LoggerFactory.getLogger(SupportAgentConfiguration.class);
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: ".enable(new SessionFeature(sessionService))"
after: 1
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
hidden: true
text: |2
                  .enable(new SessionFeature(sessionService))
                  .listener(AgentListener.of(NodeCompletedEvent.class,
                          event -> log.info("Node {}{} completed with {}", event.path(), event.node(), event.output())))
                  .listener(AgentListener.of(ToolCallStartedEvent.class,
                          event -> log.info("Tool {} called in {}", event.name(), event.path())))
                  .listener(AgentListener.of(RunCompletedEvent.class,
                          event -> log.info("Run completed with {} tokens", event.result().usage().getTotalTokens())))
                  .build();
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: ".listener(AgentListener.of(NodeCompletedEvent.class,"
description: One listener per kind of event
after: 5
```

`AgentListener.of(..)` takes the type of event and a lambda. Each event is a record. A node event has the name of the node and its input or output, a tool event has the name of the tool and its arguments, and the completed run carries the whole `AgentRunResult` with the token usage of all agents of the run.

Every event also has a **path**. It is empty for the steps of the graph itself, and it names the subagent for everything that happens inside one, like `answer/` for a tool that the assistant calls in the answer step. The listeners of the top level agent see the events of all its subagents, so one place is enough to watch the whole run.

Listeners only observe. They run asynchronously on another thread, and an exception in a listener is logged but does not stop the run. To change what happens, Spring AI Agent has two other mechanisms, **hooks** at the start and the end of a run, and **interceptors** around model calls, tool calls and nodes. The `SessionFeature` is built from a hook and an interceptor, for example.

## Test It

After DevTools restarted the application, send a request that makes the assistant use a tool.

```terminal:execute
command: |
  curl -G "http://localhost:8080/api/v1/chat" --data-urlencode "query=Open a high-priority ticket for an auth issue with the Spring Enterprise Repository." -H "X-Conversation-Id: ticket"
session: 1
```

Now look at the logs of the assistant. Between the logs of the advisors you see the run step by step.

1. `Tool createTicket called in answer/` shows the tool call inside the answer step.
2. `Node answer completed` shows the `SupportResponse` of the assistant.
3. `Node review completed` shows the `Review` with the rating and the feedback of the judge. When the rating is below 3, you also see `Node improve completed` with the second answer.
4. `Run completed` shows the tokens that all agents of the run used together.
