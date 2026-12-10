In the previous sections you built agentic patterns with the building blocks that Spring AI offers today. The `ChatClient` runs the tool loop, advisors wrap every call, and structured output turns the answer into a Java object. With these building blocks you can build almost any pattern. But the logic of the pattern lives in your own code, often hidden inside an advisor. And some things are not part of the framework at all, like a pause for a human or a run that continues after a restart.

**Spring AI Agent** adds these missing parts. It is a new agentic layer on top of Spring AI. The Spring team built it together with JetBrains, and its design is inspired by Koog, the agent framework of JetBrains. It gives you agents that can call other agents, typed graphs that describe the control flow, a conversation that belongs to the run, and features like sessions, checkpoints and human in the loop.

The project is **incubating**, which means that it is still new and can change. The current version is `0.8.0`. For the next few months the project stays in the [spring-projects-experimental](https://github.com/spring-projects-experimental/spring-ai-agent) organization on GitHub. The plan is to then move it into **Spring AI 3.0**, which is planned for May 2027. With that release it becomes generally available. Until then the API can still change, so see the code in this article as the current state and not as a stable API.

## How It Fits With Spring AI

Spring AI Agent does not replace the `ChatClient` or the `ChatModel`. Your application still uses them to talk to a model. Spring AI Agent adds a layer above them. This layer decides which model call happens when, and what happens between the calls.

There are two ways to bring a model into an agent. The first way uses the `ChatClient` you already have. A `ChatClientAgent` wraps a configured `ChatClient` and turns it into an agent. The client keeps its system prompt, its advisors, its tools and its MCP tools. Nothing in the client changes, so you can move an existing application to Spring AI Agent one step at a time. This is the way the lab takes. The second way starts from a `ChatModel`. A `ModelGraphAgent` calls the model itself and runs the tool loop as a graph, so you control every single step. In both cases your tools are still `@Tool` methods or MCP tools, and structured output still turns the answer into a Java object.

Spring AI Agent adds everything around the model calls. You get agents that run other agents, a typed graph for the control flow, a conversation that belongs to the run instead of a memory advisor, and features for sessions, checkpoints, human in the loop and for watching a run.

All of this is already built for the programming model of Spring AI 3.0. This model works well with virtual threads, and it no longer requires Project Reactor. So the asynchronous runs of an agent do not use reactive types like `Flux`. Instead they use the simple blocking streams of [stream-source](https://github.com/spring-projects-experimental/stream-source), a new experimental project of the Spring team. Reading such a stream blocks the thread that reads it. On a virtual thread this costs almost nothing, and your code stays as simple as a loop. In version `0.8.0` only model streaming still uses Reactor internally, and the plan is to remove it with Spring AI 3.0.

## When a Graph Helps

A model that calls tools in a loop is a good fit for open problems, where the model should find its own way. But many applications need more control. Maybe the first step must always call a certain tool. Maybe an answer must pass a check before the user sees it, a human must approve an action, or each step should use a different model. In these cases a **graph** helps. Nodes do the work. Edges decide where the run goes next, based on the output of a node. Cycles are allowed, but they are limited.

A graph gives you three benefits. The compiler checks that the steps fit together. Every completed node is a natural point to save the state of the run. And you can see the structure of the agent in the code. Still, a graph is not always the right choice. When the control flow is not the hard part of your problem, plain code that calls a model is often simpler.

Spring AI Agent uses graphs at two levels. At the large level, a `GraphAgent` coordinates several agents. It has no model of its own, and each of its nodes runs an agent with its own model and tools. At the small level, a `ModelGraphAgent` has one model and its tools, and its graph controls every single model call and every tool call. Both levels use the same nodes, graphs and execution context, so what you learn about one level also applies to the other.

![A GraphAgent without a model whose nodes run a researcher agent and a reviewer agent, each with its own model, next to a ModelGraphAgent with one model whose graph runs a model call and a check written in your own code](https://raw.githubusercontent.com/spring-academy/course-maisey-spring-ai-intro/refs/heads/main/metadata/lms/06-agentic-ai/08-spring-ai-agent-article/assets/graph-levels.svg)

## Getting Started

Spring AI Agent requires Spring AI 2.1. All its modules use the `org.springframework.experimental.ai` group id. There is no BOM yet, so you set the version yourself. On [start.spring.io](https://start.spring.io) you find it as the **Spring AI Agent** dependency.

```xml
<dependency>
    <groupId>org.springframework.experimental.ai</groupId>
    <artifactId>spring-ai-agent</artifactId>
    <version>0.8.0</version>
</dependency>
```

The core module contains everything for agents, graphs, runs and events. Optional modules add more, like `spring-ai-agent-session` for sessions, `spring-ai-agent-checkpoint` for checkpoints, and further modules for A2A and for testing.

## Agents

Everything starts with the `Agent<I, O>` interface. An agent has a type for its input and a type for its output. An `Agent<String, SupportResponse>` takes a question and returns your structured answer. The compiler checks these types wherever you combine agents.

```java
AgentRunResult<O> result(I input);                                      // run, synchronous
<R> AgentRunResult<O> resumeResult(RunIdentification runId, R value);   // resume a paused run

AgentRun<O> run(I input);                                               // run, asynchronous
<R> AgentRun<O> resumeRun(RunIdentification runId, R value);            // resume, asynchronous

AgentRunResult<O> nestedResult(I input, ...);                           // run inside another run
```

Each call of an agent is a **run**. Every run has a `RunIdentification` with two ids. The **session id** identifies the conversation, similar to the conversation id of a chat memory. The **run id** identifies this single run, and you need it to resume the run. `RunIdentification.forSession("user-42")` creates a new run in an existing session. If you do not pass any ids, both are generated.

The result of a run is an `AgentRunResult`. It contains the `output()`, the `runId()`, the `messages()` of the conversation after the run, and the `usage()` of all model calls of the run, including the calls of every subagent.

Spring AI Agent offers four kinds of agents.

| Agent | Use case | Who runs the tool loop |
| --- | --- | --- |
| `ChatClientAgent` | Turns an existing `ChatClient` into an agent | The `ChatClient`, with all its advisors |
| `ModelGraphAgent` | An agent whose steps are a graph, like model calls, tool calls, checks and pauses | The graph, for example the built-in `ToolCallLoop` |
| `GraphAgent` | Coordinates other agents, and has no model of its own | Each of its subagents |
| `A2ARemoteAgent` | A remote A2A agent behind the same interface | The remote agent |

The **`ChatClientAgent`** is the easiest way to start, because it reuses the `ChatClient` you already have. Its system prompt is the default system prompt of the client, and its tools and advisors stay the same.

```java
Agent<String, SupportResponse> assistant = ChatClientAgent.of(chatClient, SupportResponse.class);

SupportResponse response = assistant
        .result("How do I enable virtual threads?", RunIdentification.forSession("user-42"))
        .output();
```

There is one important rule. A `ChatClientAgent` must not have a memory advisor, because the conversation is already part of the run. You will soon see where the history comes from instead.

The **`ModelGraphAgent`** is the alternative to a `ChatClient`. Its graph is the agent itself, so you can mix model calls and tool calls with plain Java steps. `ToolCallLoop.create()` gives you the usual tool loop as a graph. The section about graphs shows what is inside it.

```java
Agent<String, String> researcher = ModelGraphAgent.builder(ToolCallLoop.create(), chatModel)
        .instructions("You research Spring release dates")
        .tools(new ReleaseTools())
        .build();
```

An agent works with the types of your domain, not with messages. `ToolCallLoop.builder()` takes the input type and the output type of the loop. The input is sent to the model as JSON, unless you pass a function that writes the text of the user message. The final answer is converted into the output type. The messages themselves are stored in the conversation of the run. They are not part of the inputs and outputs of the steps.

```java
Agent<Trip, Forecast> forecaster = ModelGraphAgent.builder(
                ToolCallLoop.builder().inputType(Trip.class).outputType(Forecast.class).build(), chatModel)
        .instructions("You forecast the weather for a trip")
        .tools(new WeatherTools())
        .build();
```

## The Execution Context

Each run has an **`ExecutionContext`**. It holds everything that the steps of a run share. This is the run identification, the **conversation** of the run, a storage for data that the run produces, typed attributes, and the pipeline that publishes the events of the run.

The conversation is the most important part. A `ChatClient` with a memory advisor loads the history at the start of every call and saves it at the end. In Spring AI Agent, the conversation belongs to the run instead. Every model call of every agent in the run reads the conversation and adds to it. The system prompt and the tools are not part of the conversation. They belong to the agent, and the agent sends them with each of its model calls.

Contexts form a tree. The top level agent has the **root context**. Every subagent, subgraph and parallel branch runs in a **nested context**. Each context has a **path** from the root, like `answer/` for a subagent that runs in the `answer` node. The path of the root context is empty. You will find these paths again in the events of a run.

Advisors and tools can also read the context. It is available under the key `ExecutionContext.KEY` in the context map of a tool or an advisor.

## Graphs

A graph describes the control flow of a run. It consists of **nodes** and **edges**, and just like an agent it has types. A `Node<I, O>` takes an input and returns an output, and a `Graph<I, O>` does the same for the whole graph.

```java
Node<String, Forecast> forecast = AgentNodes.builder("forecast")
        .inputType(String.class)
        .outputType(Forecast.class)
        .actionWithModel((city, ctx) -> ctx.callStructured(new UserMessage("Forecast in " + city), Forecast.class).value())
        .build();

Node<Forecast, Boolean> umbrella = AgentNodes.builder("umbrella")
        .inputType(Forecast.class)
        .outputType(Boolean.class)
        .action(f -> !f.sunny())
        .build();

Graph<String, Boolean> graph = Graph.builder()
        .inputType(String.class)
        .outputType(Boolean.class)
        .build(g -> g.edge(g.start, forecast).edge(forecast, umbrella).edge(umbrella, g.end));
```

Each graph has a `start` node and an `end` node. The compiler checks the edges. For example, `g.edge(g.start, umbrella)` would not compile, because the input of the graph is a `String` and not a `Forecast`.

![A typed graph where the start passes a String to the forecast node, the forecast node passes a Forecast to the umbrella node, and the umbrella node passes a Boolean to the end. A dashed edge from the start directly to the umbrella node is crossed out, because a String is not a Forecast and the edge does not compile](https://raw.githubusercontent.com/spring-academy/course-maisey-spring-ai-intro/refs/heads/main/metadata/lms/06-agentic-ai/08-spring-ai-agent-article/assets/typed-graph.svg)

A node also declares what it needs from the run. An `action(..)` that only takes the input needs nothing. An `action(..)` that takes the input and the context gets the `ExecutionContext`. And `actionWithModel(..)` gets a `ModelExecutionContext`, which can also call the model. A `GraphAgent` has no model, so it fails to build when one of its nodes needs one.

There are three kinds of edges. A normal `edge(..)` always connects two nodes. A `conditionalEdge(..)` is only used when a condition on the output is true. A `transformingEdge(..)` converts the output of one node into the input of the next node. The edges of a node are checked in the order in which you add them, and the first edge that matches is used. **Cycles** are allowed, and the built-in tool loop is a cycle itself.

For a simple chain of steps, `Graph.sequence(..)` is shorter.

```java
Graph<String, String> graph = Graph.sequence(AgentNodes.subAgent("research", researcher))
        .then(AgentNodes.subAgent("review", reviewer))
        .build();
```

`AgentNodes` offers ready to use nodes for common steps.

| Node | What it does |
| --- | --- |
| `subAgent(name, agent)` | Runs another agent |
| `subgraph(name, graph)` | Runs a part of the same agent, with the same model, tools and conversation |
| `parallel(name, nodes, policy)` | Runs several nodes at the same time and combines their outputs |
| `interrupt(name, ..)` | Pauses the run with a question for a human |
| `contributeMessage(name, ..)` | Adds a message to the conversation |
| `callModel(..)`, `callModelStructured(..)`, `executeToolCalls(..)` | Model and tool steps, for a `ModelGraphAgent` only |

A `GraphAgent` turns a graph into an agent. It has no model, no tools and no system prompt. It only decides which node runs next.

```java
Agent<String, String> agent = GraphAgent.builder(graph).build();
```

### Talking to the Model

Inside `actionWithModel(..)`, the `ModelExecutionContext` offers three methods. `call(..)` sends the conversation to the model and returns its reply. `callStructured(..)` also asks for a typed answer. Its result contains either the converted value or the tool calls that the model requested. `executeToolCalls(..)` runs these tools. The agent sends its system prompt with each call, and the request and the reply are added to the conversation together. When a tool fails with an exception, the message of the exception goes back to the model as the result of the tool. This way the model can react to the error. The built-in nodes `callModel(..)`, `callModelStructured(..)` and `executeToolCalls(..)` use these methods for the common cases.

### The Tool Loop Is Just a Graph

A `ChatClient` runs its tool loop internally, where you cannot see it. In Spring AI Agent the tool loop is visible. `ToolCallLoop` is a normal graph with three nodes.

![The tool call loop as a graph. The first model call either ends the graph with an answer or asks for tools. The tools run, their results go back to a second model call, and that call either asks for more tools, which closes the cycle, or ends the graph with the answer](https://raw.githubusercontent.com/spring-academy/course-maisey-spring-ai-intro/refs/heads/main/metadata/lms/06-agentic-ai/08-spring-ai-agent-article/assets/tool-call-loop.svg)

`nodeSendInput` sends the input to the model. When the model answers without tool calls, the graph ends with that answer. Otherwise `nodeExecuteTool` runs the tools, and `nodeSendToolResult` sends their results back to the model. This repeats as long as the model asks for more tools. The edge back to the tools creates a cycle, and the iteration budget stops the cycle if it never ends. The names of the nodes are constants of `ToolCallLoop`, so interceptors and listeners can recognize each step.

Because the tool loop is just a graph, you can use it as the whole graph of a `ModelGraphAgent`, or as a subgraph inside a larger graph. A guardrail that checks the answer before the user sees it is then simply the next node.

```java
Node<String, String> guardrail = AgentNodes.builder("guardrail")
        .inputType(String.class)
        .outputType(String.class)
        .action(answer -> answer.contains("password") ? "I cannot share this." : answer)
        .build();

Graph<String, String> graph = Graph.sequence(AgentNodes.subgraph("answer", ToolCallLoop.create()))
        .then(guardrail)
        .build();

Agent<String, String> agent = ModelGraphAgent.builder(graph, chatModel)
        .tools(new ReleaseTools())
        .build();
```

### The Iteration Budget

A graph with a cycle could run forever. The `GraphWalker.MAX_ITERATIONS` attribute limits the number of node executions of a run to 100 by default, and this includes the nodes of subagents. That is enough for long tool loops, and it stops a cycle that never ends. A subagent can set a lower limit for itself, but it can never raise the limit of the agents it runs in.

## Three Ways to Compose

There are three ways to combine graphs and agents.

| | `AgentNodes.subgraph(name, graph)` | `AgentNodes.subAgent(name, agent)` | `AgentTools.asToolCallback(agent)` |
| --- | --- | --- | --- |
| What runs | A part of the same agent | Another agent | Another agent |
| Model, tools and system prompt | The ones of the parent | Its own | Its own |
| Who decides to call it | The graph | The graph | The model of the parent agent |
| Input and output | Typed | Typed | JSON that the model chooses |
| Conversation | The one of the parent | Delegated by default | Isolated, the subagent only knows what the model passes |

A subgraph gives structure to a single agent, like the tool loop above. The other two ways run a **subagent**. A subagent is another agent that runs inside the run of its parent, with its own model, tools, system prompt and conversation.

The third way is the subagents pattern you know from the agentic patterns sections. The model decides when it needs a specialist, and the specialist is just one more tool.

```java
Agent<String, String> releaseExpert = ChatClientAgent.builder(releaseClient)
        .name("releaseExpert")
        .description("Knows the release dates of all Spring projects")
        .build();

ChatClient chatClient = builder
        .defaultTools(AgentTools.asToolCallback(releaseExpert))
        .build();
```

The **propagation** of a subagent decides how much of the conversation of its parent the subagent sees.

| Mode | Conversation of the subagent |
| --- | --- |
| `DELEGATED` | Starts with a copy of the conversation of the parent. When it completes, only its request and its final answer go back to the parent, not its tool calls. |
| `FORKED` | Starts with a copy of the conversation of the parent. Nothing goes back. |
| `ISOLATED` | Starts with an empty conversation and only sees its input. |

![Three propagation modes. With DELEGATED the subagent starts with a copy of the parent conversation, and its request and final answer go back to the parent. With FORKED it also starts with a copy, but nothing goes back. With ISOLATED it starts with an empty conversation and only gets its input](https://raw.githubusercontent.com/spring-academy/course-maisey-spring-ai-intro/refs/heads/main/metadata/lms/06-agentic-ai/08-spring-ai-agent-article/assets/propagation.svg)

`DELEGATED` is the default for a subagent node, because for the user it feels like one conversation. `FORKED` is a good fit for a judge that rates an answer. The judge must see the answer, but its rating must not end up in the conversation. `ISOLATED` fits a specialist that should only work with the input you give it. A custom propagation can also give a subagent a private conversation, or a lower iteration budget.

```java
Node<String, String> pack = AgentNodes.subAgent("pack", packer, ExecutionContextPropagation.FORKED);
```

In your own nodes you run a subagent with `nestedResult(..)`. It takes the input, the context of the node, a name and the propagation.

```java
Evaluation evaluation = judgeAgent
        .nestedResult("Rate the last answer of the assistant.", context, "judge", ExecutionContextPropagation.FORKED)
        .output();
```

## Parallel Execution

A graph runs only one node at a time. For parallel steps there is a special node, which you create with `AgentNodes.parallel(..)`. It contains other nodes and starts each of them as a branch on its own thread, a virtual thread on Java 21 and later. It returns when its **selection policy** is satisfied.

![A parallel node that sends its input to a security review, a performance review and a style review, each running as a branch on its own thread. A selection policy collects the outputs of the branches and returns the output of the node](https://raw.githubusercontent.com/spring-academy/course-maisey-spring-ai-intro/refs/heads/main/metadata/lms/06-agentic-ai/08-spring-ai-agent-article/assets/parallel.svg)

```java
// All outputs, in the order of the branches
Node<String, List<Review>> reviews = AgentNodes.parallel("reviews", List.of(security, performance, style),
        SelectionPolicy.all());

// The first successful output wins, the other branches are cancelled
Node<String, List<Answer>> fastest = AgentNodes.parallel("fastest", List.of(modelA, modelB),
        SelectionPolicy.first());

// At least two outputs within 30 seconds
Node<String, List<Answer>> answers = AgentNodes.parallel("answers", List.of(modelA, modelB, modelC),
        SelectionPolicy.atLeast(2, Duration.ofSeconds(30)));
```

These are the parallelization pattern and its voting variant from the agentic patterns sections. Other policies are `firstMatching(..)` and `succeededWithin(..)`, and `withTimeout(..)` adds a timeout to any policy. A combiner function can turn the outputs of branches with different types into one result, like a trip made of a flight and a hotel.

Each branch starts with a forked or isolated copy of the conversation, and only its output comes back. For checkpoints, a parallel node counts as one single step. So when a run is resumed, the parallel node runs again completely.

## Features

Everything that is not the main work of an agent is a **feature**, like sessions, checkpoints, logging, metrics or guardrails. A feature plugs into the pipeline of an agent in three ways.

| Mechanism | Purpose | How it runs |
| --- | --- | --- |
| Hooks | Take part at the start and the end of a run or an agent, and change its context | On the agent thread, an exception fails the run |
| Interceptors | Wrap an operation like a model call, a tool call or a node, change its arguments or result, retry or skip it | On the agent thread, the last installed one is the outermost |
| Listeners | Observe events for logging, tracing, metrics or a user interface | Asynchronous, a failure is only logged |

You enable a feature on the builder of an agent with `.enable(..)`. The shortcuts `.hook(..)`, `.interceptor(..)` and `.listener(..)` add a single one.

```java
Agent<String, SupportResponse> agent = GraphAgent.builder(graph)
        .enable(new SessionFeature(sessionService))
        .listener(AgentListener.of(NodeCompletedEvent.class,
                event -> log.info("Node {}{} completed", event.path(), event.node())))
        .build();
```

Features belong to the **run** of the top level agent. Its hooks, interceptors and listeners also see everything that its subagents do, so you only need one place to watch the whole run. Some features work on the whole run, like the `SessionFeature` or the `CheckpointFeature`. You cannot enable them on a subagent, and Spring AI Agent throws an exception if you try.

Every step of a run publishes **events**. Events are immutable records, and each event contains the path of its context.

| Events | Published |
| --- | --- |
| `RunStartedEvent`, `RunCompletedEvent`, `RunFailedEvent`, `RunInterruptedEvent` | By the top level agent, at the start and at the end of a run |
| `AgentStartedEvent`, `AgentCompletedEvent` and more | By every agent, subagents included |
| `NodeStartedEvent`, `NodeCompletedEvent`, `NodeFailedEvent` | Before and after each node |
| `ModelCallStartedEvent`, `ModelCallCompletedEvent`, `ModelFrameEvent` | Before and after each model call, and for each part of a model response |
| `ToolCallStartedEvent`, `ToolCallCompletedEvent`, `ToolCallFailedEvent` | Before and after each tool call, in a graph or in a `ChatClient` |
| `MessageEvent` | For each message that is added to a conversation |
| `TurnProgressedEvent` | When a `ChatClientAgent` completes a round of its tool loop |

Listeners run on other threads than the agent, so they normally do not slow it down. Still, a run only ends after all listeners have handled its events, so you never miss the last events. Interceptors are the place for work that changes the run, like retries, a fallback model, a guardrail or the approval of a tool call.

## Sessions

The **`SessionFeature`** connects a run with the Session API of Spring AI. At the start of a run it loads the conversation of the session id into the run. At the end of the run it adds the new messages to the session.

```java
@Bean
SessionService sessionService() {
    return DefaultSessionService.builder()
            .sessionRepository(InMemorySessionRepository.builder().build())
            .build();
}

Agent<String, SupportResponse> agent = ChatClientAgent.builder(chatClient)
        .outputType(SupportResponse.class)
        .enable(new SessionFeature(sessionService))
        .build();
```

For production you switch to the JDBC repository with the `spring-ai-starter-model-session-jdbc` starter, and the code stays the same. Long conversations can be made shorter. For this you pass a trigger and a strategy to the feature. After each run, the feature compacts the session when the trigger fires.

```java
new SessionFeature(sessionService, new TurnCountTrigger(20), WindowCompactionStrategy.builder().lastTurns(10).build())
```

Only the main conversation is stored. The private conversations of forked and isolated subagents are not stored and not compacted.

## Durability and Human in the Loop

The **`CheckpointFeature`** saves a checkpoint after each node of a graph and after each tool round of a `ChatClientAgent`. If the application crashes and you run the same `RunIdentification` again, the run continues after the last completed step. This also works deep inside subgraphs and subagents. Tools of completed rounds do not run again. When the run completes, its checkpoints are deleted. Today there are two stores, the default `InMemoryCheckpointStore` and a `FileCheckpointStore`. A store in memory is lost when the application restarts, so it only helps with a pause for a human. With a `FileCheckpointStore`, a paused run also survives a restart of the application. The answer of a human can then even come days later.

```java
Agent<String, SupportResponse> agent = GraphAgent.builder(graph)
        .enable(new CheckpointFeature(new FileCheckpointStore(new File("checkpoints"))))
        .build();
```

The same mechanism makes **human in the loop** possible. A node throws an `InteractionRequiredException` with a question, and the run stops. `result(..)` throws the exception to your code, and your code sends the question to the user. When the answer arrives, `resumeResult(runId, answer)` continues the run, and the node reads the answer with `consumeResumeValue(..)`.

![A graph with a model call that checks the question, an interrupt node and a model call that answers. A checkpoint is saved after the check. The interrupt node pauses the run with a question for a human, and the answer of the human resumes the run at the last checkpoint, so the interrupt node runs again](https://raw.githubusercontent.com/spring-academy/course-maisey-spring-ai-intro/refs/heads/main/metadata/lms/06-agentic-ai/08-spring-ai-agent-article/assets/human-in-the-loop.svg)

```java
Node<String, String> askVersion = AgentNodes.interrupt("askVersion", String.class, String.class,
        question -> "Which Spring Boot version do you use?");

try {
    agent.result(question, runId);
}
catch (InteractionRequiredException ex) {
    // send ex.getPayload() to the user, later
    agent.resumeResult(runId, "Spring Boot 4");
}
```

A resumed run starts again from its last checkpoint and runs the step that paused it once more. This has two consequences. A run can only be resumed when a node or a tool round completed before the pause, so the built-in `interrupt` node cannot be the first node of a graph. And the conditions and transformations of edges must not have side effects, because a resumed graph follows its edges again.

The design also allows a tool to pause a run by throwing the exception. But in version `0.8.0` this does not work for a normal `@Tool` method, because Spring AI turns the exception of a tool method into an error message for the model. So for now, a pause for a human must be a node of a graph.

## Asynchronous Runs and Model Streaming

`result(..)` runs the agent on the thread of the caller. `run(..)` runs the same code on its own thread, a virtual thread on Java 21 and later, and returns an `AgentRun` immediately. You read an `AgentRun` through one of its views. These are the stream of all `events()`, the stream of `messages()`, or just the `output()` or the `result()`.

The streams are the `Source`s of stream-source that you met at the beginning of this article. This is not a reactive API, so you read a stream in a simple loop.

```java
try (AgentRun<String> run = agent.run("Weather in Paris?")) {
    Source<AgentEvent> events = run.events();
    while (events.receiveNext()) {
        if (events.next() instanceof ModelFrameEvent event && event.frame() instanceof TextDelta delta) {
            System.out.print(delta.text());
        }
    }
}
```

An asynchronous run asks the model to **stream** its responses. So the events contain each new piece of text as soon as it arrives. This is what you need for a chat user interface. A paused run ends with a `RunInterruptedEvent` instead of an exception, and `AgentRun#cancel()` stops a run from any thread.

## Attributes and Storage

A run has two places for data. The **storage** holds data that the run produces, like an intermediate result. It belongs to its context, and it is restored from a checkpoint when the run resumes. **Attributes** hold objects that the run receives, like a tenant, the user, a clock or a limit. Nested contexts inherit them, and they cannot change once they are set. They are not part of a checkpoint, so they can hold live objects.

Whenever you can, pass data from one node to the next through the outputs of the nodes. When other steps also need a value, put it into the storage under a typed key. The storage is saved with every checkpoint, so its values must be serializable to JSON.

```java
static final SerializableStorage.Key<Integer> ATTEMPTS = SerializableStorage.Key.of("attempts", Integer.class);

// inside the action of a node
Integer attempts = context.getStorage().get(ATTEMPTS);
context.getStorage().set(ATTEMPTS, attempts == null ? 1 : attempts + 1);
```

You set an attribute on the builder of an agent, in a hook of a feature, or in the propagation of a subagent. You can read it anywhere in the run, also in tools and advisors.

## A2A

The two A2A modules connect agents with the A2A protocol from the previous sections, in both directions. An A2A task is a run, the context id of the task is the session id, and a task that needs input is a paused run.

On the client side, an **`A2ARemoteAgent`** puts a remote agent behind the `Agent<I, O>` interface. You can use it as a subagent, as a graph node or as a tool, just like a local agent.

```java
Agent<String, String> billing = A2ARemoteAgent.builder(agentCard)
        .inputType(String.class)
        .outputType(String.class)
        .build();
```

When the remote task asks for input, the run pauses with an `InteractionRequiredException`. When you resume the run, the answer goes to the same task.

On the server side, a **`ConvertingAgent`** adapts any agent to the types of the protocol, and an **`AgentExecutorAdapter`** passes it to the A2A Java SDK. Enable the features for the whole run on the converting agent. Then a task that asks for input can be resumed, and the conversation is kept for each context id.

```java
Agent<List<Part<?>>, List<Artifact>> a2aAgent = ConvertingAgent.builder(supportAgent)
        .enable(new CheckpointFeature())
        .enable(new SessionFeature(sessionService))
        .build();
AgentExecutor executor = new AgentExecutorAdapter(a2aAgent);
```

## Kotlin

For Kotlin there are extensions with reified type parameters, and a small DSL that builds a graph or an agent without builders.

```kotlin
val agent = modelGraphAgent<String, Boolean>(chatModel) {
    instructions("You are a weather forecaster")
    val forecast = node<String, Forecast>("forecast") { city, ctx -> ctx.callStructured<Forecast>(UserMessage("Forecast in $city")).value() }
    val umbrella = node<Forecast, Boolean>("umbrella") { !it.sunny() }
    start then forecast then umbrella then end
}
```

## What to Expect

Spring AI Agent is young, and version `0.8.0` still has some known gaps and limits.

- `ThreadLocal`s, like the ones of tracing or logging, are not passed to the threads of parallel branches.
- A run cannot resume from a checkpoint inside an agent that the model calls as a tool.
- Model streaming still uses Project Reactor internally. The plan is to replace it in Spring AI 3.0.
- Checkpoints can only be stored in memory or in files for now.
- A `@Tool` method cannot pause a run for a human yet.

The team asks for feedback as issues on the [GitHub project](https://github.com/spring-projects-experimental/spring-ai-agent/issues). The [design document](https://github.com/spring-projects-experimental/spring-ai-agent/blob/main/DESIGN.md) describes every concept in more detail. On the Spring blog, the [announcement](https://spring.io/blog/2026/12/03/spring-ai-agent-announcement) and a [look inside the `ModelGraphAgent`](https://spring.io/blog/2026/12/09/spring-ai-modelgraphagent) give more background. The integration tests of the project, like `TripPlannerTests`, `ParallelTests` and `HumanInTheLoopTests`, show complete examples that run without a real model. In the next lab you move the support assistant to Spring AI Agent step by step.
