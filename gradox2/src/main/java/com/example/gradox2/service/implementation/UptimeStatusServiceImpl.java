package com.example.gradox2.service.implementation;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.example.gradox2.presentation.dto.stats.UptimeStatusResponse;
import com.example.gradox2.service.interfaces.IUptimeStatusService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Proxy del monitor público de cron-job.org (GET /stats/uptime).
 *
 * <p>La página de estado es una SPA que pinta sus datos con una llamada pública sin credenciales
 * ({@code POST api.cron-job.org} con la cabecera {@code X-API-Method: GetPublicStatusPage}). Esa API
 * solo autoriza CORS para los dominios de sus propias páginas de estado, así que el navegador no
 * puede consumirla: el backend la trae y normaliza.
 *
 * <p>Es un contrato interno del proveedor (no documentado para terceros): cualquier fallo o cambio
 * de forma se traduce en UNKNOWN y el widget del frontend simplemente no se pinta. Los datos se
 * refrescan cada 15 minutos (el intervalo del cron); la respuesta se cachea 10 minutos para no
 * depender de que el proveedor responda en cada visita.
 */
@Service
public class UptimeStatusServiceImpl implements IUptimeStatusService {

    private static final Logger logger = LoggerFactory.getLogger(UptimeStatusServiceImpl.class);

    private final RestClient client;
    private final String domain;
    private final ObjectMapper objectMapper;

    public UptimeStatusServiceImpl(
            @Value("${app.status-page.api-url:https://api.cron-job.org/}") String apiUrl,
            @Value("${app.status-page.domain:lypl73vv.status.cron-job.org}") String domain,
            ObjectMapper objectMapper) {
        this.domain = domain;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder()
                .baseUrl(apiUrl)
                .requestFactory(factory)
                .build();
    }

    /**
     * @return estado normalizado; UNKNOWN en cualquier fallo del proveedor (nunca lanza).
     */
    @Override
    @Cacheable(cacheNames = "uptime")
    public UptimeStatusResponse getStatus() {
        try {
            String body = client.post()
                    .header("X-API-Method", "GetPublicStatusPage")
                    .header("X-UI-Language", "en")
                    .header("Content-Type", "application/json")
                    .body(Map.of("domain", domain))
                    .retrieve()
                    .body(String.class);
            return normalize(body);
        } catch (Exception ex) {
            logger.warn("No se pudo obtener el estado del monitor externo: {}", ex.getMessage());
            return unknown();
        }
    }

    /**
     * Normaliza la respuesta del proveedor. Cada punto de la serie es
     * {@code [timestamp, latencia_ms(-1 sin datos), ok, total]}; la disponibilidad es
     * {@code sum(ok)/sum(total)} y el estado sigue los umbrales del propio monitor
     * (error/warning de uptime y latencia p90), igual que su página de estado.
     */
    private UptimeStatusResponse normalize(String body) throws com.fasterxml.jackson.core.JsonProcessingException {
        JsonNode root = objectMapper.readTree(body == null ? "" : body);
        JsonNode monitor = root.path("statusPage").path("statusPageMonitors").path(0);
        if (monitor.isMissingNode()) {
            return unknown();
        }

        JsonNode series = monitor.path("timeSeriesData").path("last24Hours");
        List<UptimeStatusResponse.Point> points = new ArrayList<>();
        long okSum = 0;
        long totalSum = 0;
        List<Long> latencies = new ArrayList<>();

        for (JsonNode point : series) {
            if (point.size() < 4) {
                continue;
            }
            long latency = point.get(1).asLong(-1);
            long ok = point.get(2).asLong(0);
            long total = point.get(3).asLong(0);
            points.add(UptimeStatusResponse.Point.builder()
                    .t(point.get(0).asLong(0))
                    .latencyMs(latency)
                    .ok(ok)
                    .total(total)
                    .build());
            okSum += ok;
            totalSum += total;
            if (latency >= 0) {
                latencies.add(latency);
            }
        }

        if (totalSum <= 0) {
            // Monitor sin datos todavía (recién creado o pausado): no hay nada que mostrar.
            return unknown();
        }

        double uptime = (double) okSum / totalSum;
        Long latencyP90 = latencies.isEmpty() ? null : percentile(latencies, 0.9);

        double uptimeError = monitor.path("thresholds").path("uptime").path("error").asDouble(0.5);
        double uptimeWarning = monitor.path("thresholds").path("uptime").path("warning").asDouble(0.9);
        long latencyError = monitor.path("thresholds").path("latency").path("error").asLong(20_000);
        long latencyWarning = monitor.path("thresholds").path("latency").path("warning").asLong(2_000);

        String status;
        if (uptime <= uptimeError || (latencyP90 != null && latencyP90 >= latencyError)) {
            status = "DOWN";
        } else if (uptime <= uptimeWarning || (latencyP90 != null && latencyP90 >= latencyWarning)) {
            status = "DEGRADED";
        } else {
            status = "UP";
        }

        return UptimeStatusResponse.builder()
                .status(status)
                .statusPageUrl("https://" + domain + "/")
                .uptime24h(uptime)
                .latencyP90Ms(latencyP90)
                .series24h(points)
                .build();
    }

    /** Percentil por rango más cercano. */
    private static long percentile(List<Long> values, double percentile) {
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(Long::compare);
        int rank = (int) Math.ceil(percentile * sorted.size());
        return sorted.get(Math.min(Math.max(rank, 1), sorted.size()) - 1);
    }

    private UptimeStatusResponse unknown() {
        return UptimeStatusResponse.builder()
                .status("UNKNOWN")
                .statusPageUrl("https://" + domain + "/")
                .build();
    }
}
