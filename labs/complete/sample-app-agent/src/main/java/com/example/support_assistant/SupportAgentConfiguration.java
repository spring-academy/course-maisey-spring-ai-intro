package com.example.support_assistant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.ExecutionContextPropagation;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.NodeEvent.NodeCompletedEvent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.session.SessionFeature;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallStartedEvent;
import org.springframework.ai.chat.client.AdvisorParams;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.Resource;

@Configuration
class SupportAgentConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SupportAgentConfiguration.class);

    @Bean
    SessionService sessionService() {
        return DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .build();
    }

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
        var assistant = ChatClientAgent.of(chatClient, SupportResponse.class);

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
                        .edge(g.start, check)
                        .conditionalEdge(check, askVersion, Question::versionMissing)
                        .transformingEdge(check, answer, Question::text)
                        .edge(askVersion, answer)
                        .edge(answer, review)
                        .edge(review, g.end, Review::passed, Review::response)
                        .transformingEdge(review, improve, Review::retryPrompt)
                        .edge(improve, g.end));

        return GraphAgent.builder(graph)
                .enable(new SessionFeature(sessionService))
                .enable(new CheckpointFeature())
                .listener(AgentListener.of(NodeCompletedEvent.class,
                        event -> log.info("Node {}{} completed with {}", event.path(), event.node(), event.output())))
                .listener(AgentListener.of(ToolCallStartedEvent.class,
                        event -> log.info("Tool {} called in {}", event.name(), event.path())))
                .listener(AgentListener.of(RunCompletedEvent.class,
                        event -> log.info("Run completed with {} tokens", event.result().usage().getTotalTokens())))
                .build();
    }

    record VersionCheck(boolean versionMissing, String followUpQuestion) {
    }

    record Question(String text, VersionCheck versionCheck) {

        boolean versionMissing() {
            return versionCheck.versionMissing();
        }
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
