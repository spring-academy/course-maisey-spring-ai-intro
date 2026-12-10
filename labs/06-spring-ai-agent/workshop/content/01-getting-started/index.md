---
title: Getting Started
---

In the previous lab you added agentic patterns to the support assistant with the building blocks of Spring AI. You wrote a recursive advisor for the evaluator optimizer, and a handler that keeps a thread waiting until a human answers.

This lab builds the same assistant again with **Spring AI Agent**. As the article explained, Spring AI Agent is an incubating project on top of Spring AI 2.1, and the plan is to merge it into Spring AI 3.0. Treat the code in this lab as a preview, because the API can still change before that release.

Your starting point in `~/sample-app` is the support assistant at the end of the previous lab.

## What You Build

The lab has four steps, and each one replaces code that you wrote yourself with a concept of Spring AI Agent.

1. **Your First Agent.** The existing `ChatClient` becomes an agent with a typed input and output, and the conversation memory moves from the chat memory advisor to the `SessionFeature`.
2. **Evaluator Optimizer as a Graph.** A small graph of agents replaces the recursive `SelfRefineEvaluationAdvisor`.
3. **Watch the Agent Work.** Listeners log every step of a run, the steps of the graph and the steps inside its agents.
4. **Human in the Loop.** An interrupt node pauses the run and saves a checkpoint. The HTTP request returns right away, and a second request resumes the run with the answer of the user. No thread waits in between.

Everything else in the assistant stays as it is. The MCP tools, the ticket tools, the Agent Skill with its shell tools, the `TodoWriteTool` and the RAG advisor all keep working, because the agent runs your `ChatClient` as it is.

## What This Lab Leaves Out

Spring AI Agent offers more than one lab can cover. To keep the code small and easy to follow, this lab does not use the following capabilities. The article describes all of them.

- **Asynchronous runs and streaming.** The lab only uses the synchronous `result(..)` method. It does not use `run(..)` and the stream of events it returns.
- **Parallel execution.** The graph runs one node after the other. There is no `AgentNodes.parallel(..)` node.
- **`ModelGraphAgent`.** Your `ChatClient` already has its tools, skills and advisors, so the lab wraps it in a `ChatClientAgent` instead of building the tool loop as a graph.
- **Agents as tools and A2A.** No agent is exposed as a tool, and the A2A client and server modules are not used.
- **Durable checkpoints and session compaction.** Checkpoints and sessions are kept in memory, so they are lost when the application restarts.
- **The `AskUserQuestionTool`.** In version 0.8.0, a `@Tool` method cannot pause a run, because Spring AI turns the exception of a tool into an error message for the model. So a version check in the graph replaces the question tool that the model called on its own.
- **The Kotlin DSL.** All code in the lab is Java.

## Upgrade to Spring AI 2.1

Spring AI Agent 0.8.0 builds on Spring AI 2.1, so update the Spring AI version first. Add a property for the version of Spring AI Agent next to it.

```editor:select-matching-text
file: ~/sample-app/pom.xml
text: "<spring-ai.version>2.0.1</spring-ai.version>"
description: Upgrade to Spring AI 2.1
after: 0
cascade: true
```

```editor:replace-text-selection
file: ~/sample-app/pom.xml
hidden: true
text: |2
  		<spring-ai.version>2.1.0</spring-ai.version>
  		<spring-ai-agent.version>0.8.0</spring-ai-agent.version>
```

Spring AI 2.1 is a minor release, so the code of the previous labs works without any change.

## Add the Spring AI Agent Dependencies

Spring AI Agent is split into small modules, and this lab needs three of them.

```editor:select-matching-text
file: ~/sample-app/pom.xml
text: "<artifactId>spring-ai-agent-utils</artifactId>"
description: Add the Spring AI Agent dependencies
before: 2
after: 1
cascade: true
```

```editor:replace-text-selection
file: ~/sample-app/pom.xml
hidden: true
text: |2
  		<dependency>
  			<groupId>org.springaicommunity</groupId>
  			<artifactId>spring-ai-agent-utils</artifactId>
  		</dependency>

  		<dependency>
  			<groupId>org.springframework.experimental.ai</groupId>
  			<artifactId>spring-ai-agent</artifactId>
  			<version>${spring-ai-agent.version}</version>
  		</dependency>
  		<dependency>
  			<groupId>org.springframework.experimental.ai</groupId>
  			<artifactId>spring-ai-agent-session</artifactId>
  			<version>${spring-ai-agent.version}</version>
  		</dependency>
  		<dependency>
  			<groupId>org.springframework.experimental.ai</groupId>
  			<artifactId>spring-ai-agent-checkpoint</artifactId>
  			<version>${spring-ai-agent.version}</version>
  		</dependency>
```

```editor:select-matching-text
file: ~/sample-app/pom.xml
text: "<artifactId>spring-ai-agent</artifactId>"
description: The core module
```

`spring-ai-agent` is the core. It contains the `Agent` interface, the agents, the graphs, the execution context and the features.

```editor:select-matching-text
file: ~/sample-app/pom.xml
text: "<artifactId>spring-ai-agent-session</artifactId>"
description: Conversation memory
```

`spring-ai-agent-session` contains the `SessionFeature`. It keeps the conversation of an agent in the Session API that Spring AI 2.1 introduced.

```editor:select-matching-text
file: ~/sample-app/pom.xml
text: "<artifactId>spring-ai-agent-checkpoint</artifactId>"
description: Durability
```

`spring-ai-agent-checkpoint` contains the `CheckpointFeature`, which saves the state of a run so that it can continue later. You need it for the human in the loop step at the end of the lab.

Notice the group id `org.springframework.experimental.ai`. It marks the project as incubating, and it is also the reason why there is no BOM yet and every dependency names its version. For a new project, you can also select **Spring AI Agent** on [start.spring.io](https://start.spring.io).

## Start the Spring Releases MCP Server

The support assistant is configured as an MCP client of the Spring Releases server, so start that server first.

```terminal:execute
command: cd ~/spring-releases-mcp-server && ./mvnw spring-boot:run
session: 3
```

You should see the embedded MCP server start on port 8090 and log one registered tool at startup.

You start the support assistant itself in the next section, once your first agent is in place.
