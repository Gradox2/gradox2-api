package com.example.gradox2.presentation.dto.files;

import java.util.List;

import org.springframework.data.domain.Page;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

/**
 * Página del catálogo de archivos publicados (GET /files).
 *
 * <p>El listado completo sin paginar no escala con el catálogo real; el cliente acumula páginas
 * y muestra «cargar más» mientras {@code last} sea falso.
 */
@Getter
@Builder
public class PagedFilesResponse {

    @Schema(description = "Archivos de la página pedida, con la visibilidad aplicada")
    private List<FileResponse> content;

    @Schema(description = "Número de página (0-based)", example = "0")
    private int page;

    @Schema(description = "Tamaño de página pedido", example = "24")
    private int size;

    @Schema(description = "Total de archivos que cumplen los filtros", example = "146")
    private long totalElements;

    @Schema(description = "Total de páginas con ese tamaño", example = "7")
    private int totalPages;

    @Schema(description = "true si esta es la última página")
    private boolean last;

    public static PagedFilesResponse of(Page<FileResponse> page) {
        return PagedFilesResponse.builder()
                .content(page.getContent())
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .build();
    }
}
