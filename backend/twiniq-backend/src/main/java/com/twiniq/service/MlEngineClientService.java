package com.twiniq.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

@Service
public class MlEngineClientService {

    private static final Logger log = LoggerFactory.getLogger(MlEngineClientService.class);

    private final RestClient restClient;
    private final String mlEngineUrl;

    public MlEngineClientService(@Value("${twiniq.ml.engine-url:http://localhost:8000}") String mlEngineUrl) {
        this.mlEngineUrl = mlEngineUrl.replaceAll("/+$", "");
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(25000);
        this.restClient = RestClient.builder()
                .baseUrl(this.mlEngineUrl)
                .requestFactory(factory)
                .build();
    }

    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> predictSimulation(Map<String, Object> payload) {
        return postJson("/api/ml/simulate", payload);
    }

    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> predictRecommendation(Map<String, Object> payload) {
        return postJson("/api/ml/recommend", payload);
    }

    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> forecast(Map<String, Object> payload) {
        return postJson("/api/ml/forecast", payload);
    }

    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> calibrate(Map<String, Object> payload) {
        return postJson("/api/ml/calibrate", payload);
    }

    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> retrieveDecisionMemory(Map<String, Object> payload) {
        return postJson("/api/ml/memory/retrieve", payload);
    }

    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> train(boolean forceDownload) {
        return postJson("/api/ml/train", Map.of("force_download", forceDownload));
    }

    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> getStatus() {
        return getJson("/api/ml/status");
    }

    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> getDatasets(int limit) {
        return getJson("/api/ml/datasets?limit=" + limit);
    }

    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> uploadAndTrainCsv(byte[] csvBytes, String filename, String industry) {
        try {
            ByteArrayResource resource = new ByteArrayResource(csvBytes) {
                @Override
                public String getFilename() {
                    return filename != null ? filename : "upload.csv";
                }
            };
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", resource);
            body.add("industry", industry != null ? industry : "Custom Enterprise");

            Map<String, Object> resp = restClient.post()
                    .uri("/api/ml/upload-train")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            return Optional.ofNullable(resp);
        } catch (Exception ex) {
            log.warn("ML Engine CSV upload-train unavailable at {}: {}", mlEngineUrl, ex.getMessage());
            return Optional.empty();
        }
    }

    @SuppressWarnings("unchecked")
    private Optional<Map<String, Object>> postJson(String path, Map<String, Object> payload) {
        try {
            Map<String, Object> resp = restClient.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(Map.class);
            return Optional.ofNullable(resp);
        } catch (Exception ex) {
            log.debug("ML Engine endpoint {} unavailable ({}): falling back to baseline logic.", path, ex.getMessage());
            return Optional.empty();
        }
    }

    @SuppressWarnings("unchecked")
    private Optional<Map<String, Object>> getJson(String path) {
        try {
            Map<String, Object> resp = restClient.get()
                    .uri(path)
                    .retrieve()
                    .body(Map.class);
            return Optional.ofNullable(resp);
        } catch (Exception ex) {
            log.debug("ML Engine GET {} unavailable: {}", path, ex.getMessage());
            return Optional.empty();
        }
    }

    public Map<String, Object> offlineStatusFallback() {
        return Collections.singletonMap("status", "OFFLINE");
    }
}
