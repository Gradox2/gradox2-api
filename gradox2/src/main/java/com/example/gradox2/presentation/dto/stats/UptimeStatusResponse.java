package com.example.gradox2.presentation.dto.stats;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

/**
 * Estado de la plataforma según el monitor externo de cron-job.org (GET /stats/uptime).
 *
 * <p>El frontend lo usa para un widget discreto: si el estado es UNKNOWN o la llamada falla, no se
 * pinta nada. Los datos vienen del propio proveedor del keep-alive de Render, que además mantiene
 * la página pública de estado.
 */
@Getter
@Builder
public class UptimeStatusResponse {

    @Schema(description = "UP, DEGRADED, DOWN o UNKNOWN (sin datos del monitor)")
    private String status;

    @Schema(description = "URL de la página pública de estado completa", example = "https://ejemplo.status.cron-job.org/")
    private String statusPageUrl;

    @Schema(description = "Disponibilidad de las últimas 24 h como fracción [0,1]; null si no hay datos", example = "0.997")
    private Double uptime24h;

    @Schema(description = "Latencia p90 de las últimas 24 h en ms; null si no hay datos", example = "132")
    private Long latencyP90Ms;

    @Schema(description = "Serie de las últimas 24 h en intervalos de 15 minutos (97 puntos)")
    private List<Point> series24h;

    /**
     * Un punto de la serie. Los contadores vienen del monitor: {@code ok}/{@code total} pings en
     * el intervalo; {@code total} cero significa sin datos en ese intervalo.
     */
    @Getter
    @Builder
    public static class Point {

        @Schema(description = "Inicio del intervalo (epoch segundos)", example = "1795993200")
        private long t;

        @Schema(description = "Latencia media del intervalo en ms; -1 si no hay datos", example = "118")
        private long latencyMs;

        @Schema(description = "Pings correctos en el intervalo", example = "1")
        private long ok;

        @Schema(description = "Pings totales en el intervalo", example = "1")
        private long total;
    }
}
