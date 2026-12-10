---
title: Evaluator Optimizer as a Graph
---

In the previous lab the evaluator optimizer was a recursive advisor of about 250 lines. It hid its loop inside `adviseCall`, copied the advisor chain for every attempt, and needed a skip rule so that it did not rate tool call requests.

In this section you build the same pattern as a **graph** of agents. The assistant answers, a judge rates the answer, and the assistant gets one more try when the rating is too low. Every step is a node of the graph, so the flow is visible in a few lines of code.

## Remove the Advisor

Start by deleting the advisor. The `advisor` package only holds this one file now, so the whole package goes.

```terminal:execute
command: rm -r ~/sample-app/src/main/java/com/example/support_assistant/advisor
session: 1
```

Then remove it from the `ChatClient`, together with the bean that created it.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
text: "import com.example.support_assistant.advisor.SelfRefineEvaluationAdvisor;"
description: Remove the advisor from the ChatClient
after: 5
cascade: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
hidden: true
cascade: true
text: |
  import org.springaicommunity.agent.tools.ShellTools;
  import org.springaicommunity.agent.tools.SkillsTool;
  import org.springaicommunity.agent.tools.TodoWriteTool;
  import org.springaicommunity.mcp.security.client.sync.config.McpClientOAuth2Configurer;
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
text: "SelfRefineEvaluationAdvisor selfRefineEvaluationAdvisor,"
after: 1
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
hidden: true
cascade: true
text: |2
                                   @Value("classpath:skills") Resource skillsResource) {
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
text: "                        ragAdvisor,"
after: 1
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
hidden: true
cascade: true
text: |2
                          ragAdvisor)
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
text: "SelfRefineEvaluationAdvisor selfRefineEvaluationAdvisor(ChatClient.Builder builder) {"
before: 3
after: 5
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAssistantConfiguration.java
hidden: true
text: |2
      }
```

The `ChatClient` is now a plain assistant again, with its system prompt, its advisors and its tools, and without any knowledge of a judge.

## Write the Prompt of the Judge

The judge is an agent of its own, with its own system prompt. Put the prompt into a file next to the other prompts.

```editor:append-lines-to-file
file: ~/sample-app/src/main/resources/prompts/judge-prompt.st
description: Create the prompt of the judge
text: |
  You rate how well the last answer of a Spring support assistant addresses the question of the user.
  Use a scale from 1 to 4.
  1 means the answer is irrelevant or covers only a small part of the question.
  2 means the answer misses key aspects of the question.
  3 means the answer is helpful but could still be improved.
  4 means the answer is relevant, direct and complete.

  You cannot see the tool calls and documents that the assistant used, and its facts are often newer than your own knowledge.
  So never lower the rating because you cannot verify a detail, a version or a date.
  Judge only whether the answer addresses the question in a clear, complete and useful way.
  Give specific feedback on how to improve the answer.
```

This is a short version of the prompt from the advisor of the previous lab. The scale is the same, and so is the important rule that the judge must not punish facts it cannot see.

## Build the Graph

Now replace the agent with a graph. Three things are new in the configuration. A second agent for the judge, the graph that connects the judge with the assistant, and two small records that carry the data between the steps.

```editor:insert-lines-before-line
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
line: 3
description: Build the evaluator optimizer graph
cascade: true
text: |
  import org.springframework.ai.agent.ExecutionContextPropagation;
  import org.springframework.ai.agent.graph.GraphAgent;
  import org.springframework.ai.agent.graph.builtins.AgentNodes;
  import org.springframework.ai.chat.client.AdvisorParams;
  import org.springframework.ai.chat.prompt.ChatOptions;
  import org.springframework.ai.graph.Graph;
  import org.springframework.ai.graph.Node;
  import org.springframework.beans.factory.annotation.Value;
  import org.springframework.core.io.Resource;
```

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "Agent<String, SupportResponse> supportAgent(ChatClient chatClient, SessionService sessionService) {"
before: 1
after: 6
cascade: true
hidden: true
```

```editor:replace-text-selection
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
hidden: true
text: |2
      @Bean
      Agent<String, Evaluation> judgeAgent(ChatClient.Builder builder,
                                           @Value("classpath:/prompts/judge-prompt.st") Resource judgePrompt) {
          var judgeClient = builder
                  .defaultSystem(judgePrompt)
                  .defaultAdvisors(AdvisorParams.toolCallingAdvisorAutoRegister(false))
                  .defaultOptions(ChatOptions.builder().temperature(0.0))
                  .build();
          return ChatClientAgent.of(judgeClient, Evaluation.class);
      }

      @Bean
      Agent<String, SupportResponse> supportAgent(ChatClient chatClient,
                                                  Agent<String, Evaluation> judgeAgent,
                                                  SessionService sessionService) {
          var assistant = ChatClientAgent.of(chatClient, SupportResponse.class);

          Node<String, SupportResponse> answer = AgentNodes.subAgent("answer", assistant);

          Node<SupportResponse, Review> review = AgentNodes.builder("review")
                  .inputType(SupportResponse.class)
                  .outputType(Review.class)
                  .action((response, context) -> new Review(response, judgeAgent
                          .nestedResult("Rate the last answer of the assistant.", context, "judge",
                                  ExecutionContextPropagation.FORKED)
                          .output()))
                  .build();

          Node<String, SupportResponse> improve = AgentNodes.subAgent("improve", assistant);

          Graph<String, SupportResponse> graph = Graph.builder()
                  .inputType(String.class)
                  .outputType(SupportResponse.class)
                  .build(g -> g
                          .edge(g.start, answer)
                          .edge(answer, review)
                          .edge(review, g.end, Review::passed, Review::response)
                          .transformingEdge(review, improve, Review::retryPrompt)
                          .edge(improve, g.end));

          return GraphAgent.builder(graph)
                  .enable(new SessionFeature(sessionService))
                  .build();
      }

      record Evaluation(int rating, String feedback) {
      }

      record Review(SupportResponse response, Evaluation evaluation) {

          boolean passed() {
              return evaluation.rating() >= 3;
          }

          String retryPrompt() {
              return "Your last answer did not pass the review. Answer the question again with this feedback in mind: "
                      + evaluation.feedback();
          }
      }
  }
```

Walk through it from the top.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "Agent<String, Evaluation> judgeAgent(ChatClient.Builder builder,"
description: The judge is an agent too
after: 8
```

The judge is a second `ChatClientAgent`, built from a fresh `ChatClient.Builder`. Its client has the judge prompt, no tools and a temperature of `0.0`, just like the judge client of the advisor. Its output type is the `Evaluation` record, so the judge answers with a rating and a feedback text.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "Node<String, SupportResponse> answer = AgentNodes.subAgent(\"answer\", assistant);"
description: A node that runs another agent
```

A graph is made of **nodes**, and a `Node<I, O>` is typed by its input and its output. `AgentNodes.subAgent(..)` creates a node that runs another agent, here the assistant. A subagent runs in a context nested in the one of the graph, and by default it is **delegated**. It starts from a copy of the conversation of the graph, and when it completes, only its request and its final answer go back into that conversation, not its tool calls.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "Node<SupportResponse, Review> review = AgentNodes.builder(\"review\")"
description: A node with your own code
after: 7
```

The review node is your own code. `AgentNodes.builder(..)` takes the input and output types and an action, which receives the input of the node and the execution context of the run. The action runs the judge with `nestedResult(..)` and puts the answer and its evaluation together into a `Review`.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "ExecutionContextPropagation.FORKED)"
description: What the judge gets to see
```

The judge runs **forked**. It starts from a copy of the conversation, so it sees the question of the user and the answer of the assistant, which the delegated answer step has just added. Nothing goes back from the judge, so its rating never ends up in the conversation of the user. That is why the judge only needs the short input "Rate the last answer of the assistant." There is a third mode, **isolated**, where an agent starts with an empty conversation.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: ".edge(g.start, answer)"
description: The edges are the control flow
after: 4
```

The **edges** are the control flow, and each graph has a `start` and an `end` node. The compiler checks every edge. `answer` returns a `SupportResponse` and `review` takes one, so the edge between them compiles. An edge from `start` to `review` would not compile, because the input of the graph is a `String`.

From the review node there are two edges, and they are tested in the order you add them. The first one has a condition and a transformation. When the review passed, it takes the `SupportResponse` out of the `Review` and ends the graph with it. Otherwise the second edge turns the `Review` into a new prompt with the feedback and sends it to the `improve` node, which runs the same assistant once more.

The graph allows one retry, so the costs are easy to predict. Cycles are allowed as well. An edge from `improve` back to `review` would retry until the judge is happy, and the `GraphWalker.MAX_ITERATIONS` attribute, 100 node executions by default, stops a cycle that never ends.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "return GraphAgent.builder(graph)"
description: An agent that orchestrates other agents
after: 2
```

A `GraphAgent` turns the graph into an agent, and it is still an `Agent<String, SupportResponse>`. The service and the controller do not change at all. A `GraphAgent` has no model of its own. It only decides which agent runs next.

Notice that the `SessionFeature` moved from the assistant to the graph agent. Features belong to the run of the top level agent, and they also see everything its subagents do. A subagent cannot have a feature like the `SessionFeature` that works on the whole run, and Spring AI Agent fails with an exception if you try.

```editor:select-matching-text
file: ~/sample-app/src/main/java/com/example/support_assistant/SupportAgentConfiguration.java
text: "record Review(SupportResponse response, Evaluation evaluation) {"
description: Records carry the data between the nodes
after: 10
```

The records carry the data between the nodes. The rule for a passing rating and the text of the retry prompt are plain Java methods, so you can unit test them without a model.

## Test It

DevTools restarts the application with the changes. Ask the same question as before.

```terminal:execute
command: |
  curl -G "http://localhost:8080/api/v1/chat" --data-urlencode "query=What are the key features of VMware Tanzu Spring?" -H "X-Conversation-Id: graph"
session: 1
```

The answer comes back like before, but this time it went through the graph. The logs of the `SimpleLoggerAdvisor` only show the requests of the assistant, because the judge client has no logger. The next section makes every step of the graph visible.
