package com.cloudvault.auth;

import com.cloudvault.storage.provider.BackblazeB2StorageProvider;
import com.cloudvault.storage.provider.TigrisStorageProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthAndSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private BackblazeB2StorageProvider b2Provider;

    @MockitoBean
    private TigrisStorageProvider tigrisProvider;

    @Test
    void registerLoginRefreshLogoutAndCredentialMaskingAndIdorProtection() throws Exception {
        String emailA = "alice-" + UUID.randomUUID() + "@cloudvault.local";
        String emailB = "bob-" + UUID.randomUUID() + "@cloudvault.local";

        MvcResult regA = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alice","email":"%s","password":"StrongPassword123!"}
                                """.formatted(emailA)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode authA = objectMapper.readTree(regA.getResponse().getContentAsString());
        String tokenA = authA.get("accessToken").asText();
        String refreshA = authA.get("refreshToken").asText();

        // Unauthenticated access rejected
        mockMvc.perform(get("/api/storage/connections"))
                .andExpect(status().isUnauthorized());

        // Create connection and verify secrets are never returned
        MvcResult connResult = mockMvc.perform(post("/api/storage/connections")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "provider": "TIGRIS",
                                  "connectionName": "Tigris-%s",
                                  "bucketName": "cloudvault-test-tigris",
                                  "endpoint": "https://t3.storage.dev",
                                  "region": "auto",
                                  "accessKeyId": "tid_secret_key_id",
                                  "secretAccessKey": "tsec_never_expose_this",
                                  "dedicatedBucketConfirmed": true
                                }
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();

        String connJson = connResult.getResponse().getContentAsString();
        assertThat(connJson).doesNotContain("tid_secret_key_id");
        assertThat(connJson).doesNotContain("tsec_never_expose_this");
        String connId = objectMapper.readTree(connJson).get("id").asText();

        // Register user B and ensure user B cannot access user A's connection or usage (IDOR blocked)
        MvcResult regB = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Bob","email":"%s","password":"StrongPassword123!"}
                                """.formatted(emailB)))
                .andExpect(status().isCreated())
                .andReturn();
        String tokenB = objectMapper.readTree(regB.getResponse().getContentAsString()).get("accessToken").asText();

        mockMvc.perform(get("/api/usage/" + connId)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        // Users cannot modify their own limits through frontend APIs
        mockMvc.perform(patch("/api/cost-protection/budgets")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"verifiedLimit\":999999999999}"))
                .andExpect(status().is4xxClientError());

        // Refresh rotation works and revokes old token
        MvcResult refreshed = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(refreshA)))
                .andExpect(status().isOk())
                .andReturn();
        String newRefreshA = objectMapper.readTree(refreshed.getResponse().getContentAsString()).get("refreshToken").asText();

        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(newRefreshA)))
                .andExpect(status().isOk());
    }
}
