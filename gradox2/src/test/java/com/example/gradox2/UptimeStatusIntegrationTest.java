package com.example.gradox2;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Proxy del estado externo (GET /stats/uptime) contra un doble del proveedor embebido.
 *
 * <p>El contrato viene de la SPA pública de cron-job.org: POST con cabecera X-API-Method y una
 * serie de puntos {@code [ts, latencia(-1 sin datos), ok, total]}. El test fija la normalización
 * (uptime ponderado, p90 por rango más cercano, umbrales del monitor), el carácter público del
 * endpoint, la caché de 10 minutos y la degradación: si el proveedor falla, UNKNOWN y nada de 5xx.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UptimeStatusIntegrationTest {

    private static final AtomicInteger UPSTREAM_CALLS = new AtomicInteger();
    private static final AtomicBoolean UPSTREAM_BROKEN = new AtomicBoolean(false);
    private static HttpServer upstream;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CacheManager cacheManager;

    @BeforeAll
    static void startUpstream() throws Exception {
        upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/", UptimeStatusIntegrationTest::handle);
        upstream.start();
    }

    @AfterAll
    static void stopUpstream() {
        if (upstream != null) {
            upstream.stop(0);
        }
    }

    @DynamicPropertySource
    static void upstreamProperties(DynamicPropertyRegistry registry) {
        registry.add("app.status-page.api-url", () -> "http://127.0.0.1:" + upstream.getAddress().getPort() + "/");
        registry.add("app.status-page.domain", () -> "test.status.cron-job.org");
    }

    @BeforeEach
    void cleanCacheAndCounter() {
        Cache uptime = cacheManager.getCache("uptime");
        if (uptime != null) {
            uptime.clear();
        }
        UPSTREAM_CALLS.set(0);
        UPSTREAM_BROKEN.set(false);
    }

    private static void handle(HttpExchange exchange) {
        UPSTREAM_CALLS.incrementAndGet();
        try {
            if (UPSTREAM_BROKEN.get()) {
                exchange.sendResponseHeaders(500, -1);
                exchange.close();
                return;
            }
            byte[] body = FIXTURE_HOLDER.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        } catch (Exception ignored) {
            exchange.close();
        }
    }

    @Test
    void anonymousRequestIsNormalizedWithWeightedUptimeAndP90() throws Exception {
        mockMvc.perform(get("/stats/uptime"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEGRADED"))
                .andExpect(jsonPath("$.statusPageUrl").value("https://test.status.cron-job.org/"))
                // 2 de 3 pings correctos: 0.6667 <= warning (0.9) -> DEGRADED, no DOWN (>0.5).
                .andExpect(jsonPath("$.uptime24h").value(2.0 / 3.0))
                // p90 por rango más cercano sobre [118, 240, 300]: ceil(0.9*3) = 3 -> 300.
                .andExpect(jsonPath("$.latencyP90Ms").value(300))
                .andExpect(jsonPath("$.series24h.length()").value(3))
                .andExpect(jsonPath("$.series24h[0].t").value(1000))
                .andExpect(jsonPath("$.series24h[0].latencyMs").value(118))
                .andExpect(jsonPath("$.series24h[2].ok").value(0))
                .andExpect(jsonPath("$.series24h[2].total").value(1));
    }

    @Test
    void responseIsCachedSoRepeatedCallsHitUpstreamOnce() throws Exception {
        mockMvc.perform(get("/stats/uptime")).andExpect(status().isOk());
        mockMvc.perform(get("/stats/uptime")).andExpect(status().isOk());

        org.assertj.core.api.Assertions.assertThat(UPSTREAM_CALLS.get())
                .as("la segunda petición se sirve de la caché de 10 minutos")
                .isEqualTo(1);
    }

    @Test
    void providerFailureDegradesToUnknownInsteadOfAnError() throws Exception {
        UPSTREAM_BROKEN.set(true);

        mockMvc.perform(get("/stats/uptime"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNKNOWN"))
                .andExpect(jsonPath("$.uptime24h").doesNotExist())
                .andExpect(jsonPath("$.series24h").doesNotExist());
    }

    @Test
    void monitorWithoutDataIsUnknown() throws Exception {
        // Sin puntos: monitor recién creado o pausado. Nada que mostrar.
        FIXTURE_HOLDER.set(EMPTY_FIXTURE);

        try {
            mockMvc.perform(get("/stats/uptime"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UNKNOWN"));
        } finally {
            FIXTURE_HOLDER.set(FIXTURE);
        }
    }

    private static final java.util.concurrent.atomic.AtomicReference<String> FIXTURE_HOLDER =
            new java.util.concurrent.atomic.AtomicReference<>();

    private static final String FIXTURE = """
        {
          "statusPage": {
            "statusPageMeta": {"title": "Gradox2"},
            "statusPageMonitors": [{
              "title": "Gradox2",
              "enabled": true,
              "thresholds": {
                "uptime": {"error": 0.5, "warning": 0.9},
                "latency": {"error": 20000, "warning": 2000}
              },
              "percentile": 0.9,
              "timeSeriesData": {
                "last24Hours": [
                  [1000, 118, 1, 1],
                  [2000, 240, 1, 1],
                  [3000, 300, 0, 1]
                ]
              }
            }],
            "incidents": []
          }
        }
        """;

    private static final String EMPTY_FIXTURE = """
        {
          "statusPage": {
            "statusPageMeta": {"title": "Gradox2"},
            "statusPageMonitors": [{
              "title": "Gradox2",
              "enabled": true,
              "thresholds": {
                "uptime": {"error": 0.5, "warning": 0.9},
                "latency": {"error": 20000, "warning": 2000}
              },
              "percentile": 0.9,
              "timeSeriesData": {"last24Hours": []}
            }],
            "incidents": []
          }
        }
        """;

    static {
        FIXTURE_HOLDER.set(FIXTURE);
    }
}
