package com.example.gradox2.utils;

import java.text.Normalizer;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Normalización del texto de búsqueda de los archivos publicados (revisión P1: listado paginado).
 *
 * <p>La búsqueda servidor-side tiene que comportarse como la que hacía el cliente: «algebra»
 * encuentra «Álgebra». Como unaccent no es portable entre H2 y PostgreSQL, el archivo guarda un
 * {@code searchText} ya normalizado y la consulta compara contra esa columna con un LIKE simple.
 */
public final class SearchText {

    private SearchText() {
    }

    /**
     * Compone el texto de búsqueda de un archivo publicado: título, nombre de archivo original,
     * asignatura y grado. La descripción se omite a propósito (texto libre, ruido).
     */
    public static String of(String title, String originalFilename, String subjectName,
            String subjectCode, String degreeName, String degreeCode) {
        return normalize(Stream.of(title, originalFilename, subjectName, subjectCode, degreeName, degreeCode)
                .filter(value -> value != null && !value.isBlank())
                .reduce((left, right) -> left + " " + right)
                .orElse(""));
    }

    /**
     * Minúsculas, sin diacríticos y con espacios colapsados: «Álgebra  Lineal» → «algebra lineal».
     */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .trim();
    }
}
