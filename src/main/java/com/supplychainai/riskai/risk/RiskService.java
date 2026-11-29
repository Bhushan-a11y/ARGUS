package com.supplychainai.riskai.risk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.supplychainai.riskai.news.RssAsyncService;
import com.supplychainai.riskai.risk.internal.ArticlesDTO;
import com.supplychainai.riskai.risk.internal.DSU;
import com.supplychainai.riskai.risk.internal.EmbeddingService;
import com.supplychainai.riskai.shared.RedisService;

@Service
public class RiskService {

    private static final Logger log = LoggerFactory.getLogger(RiskService.class);

    private final EmbeddingModel embeddingModel;
    private final EmbeddingService embeddingService;
    private final PgVectorStore pgVectorStore;
    private final RssAsyncService rssAsyncService;
    private final ChatClient chatClient;
    private final RedisService redisService;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    private Response response;

    public RiskService(
            RedisService redisService,
            ChatClient.Builder chatClient,
            RssAsyncService rssAsyncService,
            PgVectorStore pgVectorStore,
            EmbeddingModel embeddingModel,
            EmbeddingService embeddingService,
            ApplicationEventPublisher eventPublisher,
            ObjectMapper objectMapper) {
        this.redisService = redisService;
        this.chatClient = chatClient.build();
        this.rssAsyncService = rssAsyncService;
        this.pgVectorStore = pgVectorStore;
        this.embeddingModel = embeddingModel;
        this.embeddingService = embeddingService;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    @Value("classpath:prompts/searchquerydemo.st")
    public Resource queryprompt;

    @Value("classpath:prompts/riskanalysis.st")
    public Resource riskPrompt;

    public record Query(String query) {}
    public record Response(List<Query> queries) {}

    public List<Document> fetch() {
        if (response == null || response.queries() == null) {
            getQ();
        }

        List<CompletableFuture<List<Document>>> future = new ArrayList<>();
        for (Query query : response.queries()) {
            future.add(rssAsyncService.fetch(query.query()));
        }
        CompletableFuture<Void> allResults = CompletableFuture.allOf(future.toArray(new CompletableFuture[0]));
        allResults.join();

        List<Document> documents = future.stream().map(CompletableFuture::join).flatMap(List::stream).toList();
        List<Document> currDocuments = documents;

        TokenTextSplitter textSplitter = TokenTextSplitter.builder().build();
        List<Document> chunkDoc = textSplitter.apply(documents);
        pgVectorStore.add(chunkDoc);

        List<float[]> embeddings = new ArrayList<>();
        List<ArticlesDTO> aDtos = new ArrayList<>();
        for (Document docs : currDocuments) {
            float[] embeds = embeddingModel.embed(docs.getText());
            embeddings.add(embeds);
            ArticlesDTO articlesDTO = new ArticlesDTO();
            articlesDTO.setArticleId(docs.getId());
            articlesDTO.setArticleText(docs.getText());
            articlesDTO.setArticleEmbeddings(embeds);
            aDtos.add(articlesDTO);
        }

        DSU dsu = new DSU(embeddings.size());
        for (int i = 0; i < embeddings.size(); i++) {
            for (int j = i + 1; j < embeddings.size(); j++) {
                double similarity = embeddingService.cosineSimalarity(
                        aDtos.get(i).getArticleEmbeddings(),
                        aDtos.get(j).getArticleEmbeddings());
                if (similarity > 0.7669) {
                    dsu.union(i, j);
                }
            }
        }

        Map<Integer, List<Document>> eventMap = new HashMap<>();
        for (int i = 0; i < currDocuments.size(); i++) {
            int root = dsu.find(i);
            eventMap.computeIfAbsent(root, k -> new ArrayList<>()).add(currDocuments.get(i));
        }

        List<Document> multi = new ArrayList<>();
        for (List<Document> group : eventMap.values()) {
            multi.add(group.get(0));
        }

        return multi;
    }

    public Response getQ() {
        response = redisService.get("qwenResponse", Response.class);
        if (response == null) {
            QueryResponse queryResponse = chatClient.prompt().user(queryprompt).call().entity(QueryResponse.class);
            if (queryResponse != null && queryResponse.queries() != null) {
                response = new Response(queryResponse.queries().stream().map(Query::new).toList());
            } else {
                response = new Response(List.of());
            }
            try {
                String json = objectMapper.writeValueAsString(response);
                redisService.set("qwenResponse", json, 60L);
            } catch (Exception ex) {
                log.warn("Failed to cache qwenResponse in Redis: {}", ex.getMessage());
            }
            return response;
        } else {
            return response;
        }
    }

    public List<RiskResponse> getRiskScore() {
        List<RiskResponse> responses = new ArrayList<>();
        getQ();
        List<Document> multi = fetch();
        for (Document doc : multi) {
            RiskResponse riskResponse = chatClient.prompt()
                    .system("You are an expert supply-chain risk assessment assistant.\n\n"
                            + "Analyze the provided information objectively and do not invent facts.\n"
                            + "Follow the user's instructions and required output format exactly.")
                    .user(u -> u
                            .param("supplierName", "Shenzhen Semiconductor Components Ltd.")
                            .param("supplierLocation", "Shenzhen, Guangdong, China")
                            .param("goods", "semiconductor chips, microcontrollers, PCB components")
                            .param("destination", "Bangalore, India")
                            .param("transport", "sea, road")
                            .param("rssJson", doc.getText())
                            .text(riskPrompt))
                    .call()
                    .entity(RiskResponse.class);
            if (riskResponse != null) {
                responses.add(riskResponse);
            }
            break;
        }

        eventPublisher.publishEvent(new RiskAssessmentCompletedEvent(responses.size()));
        return responses;
    }
}
