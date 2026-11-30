package com.example.gradox2.utils;

import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

import com.example.gradox2.service.exceptions.InvalidFileOperation;

/**
 * Whitelist de tipos de archivo para las subidas de material (revisión P0).
 *
 * <p>El content-type que manda el cliente es una afirmación, no evidencia: cualquier petición puede
 * declarar {@code text/html} con un {@code .pdf} de nombre, y un archivo así publicado se serviría
 * después desde el bucket. Se acepta solo un conjunto cerrado de tipos y, para cada uno, se comprueba
 * que el contenido empiece con sus magic bytes: un archivo renombrado no pasa.
 *
 * <p>Los permalinks de descarga ya fuerzan {@code Content-Disposition: attachment} y el bucket vive en
 * un dominio propio, así que un archivo malicioso no puede ejecutarse en el origen de la web; esta
 * clase cierra la puerta de que entre siquiera al bucket.
 */
public final class UploadValidation {

    private UploadValidation() {
    }

    /**
     * Tipos permitidos, con su comprobación de magic bytes. PDF para el material y los formatos de
     * imagen que produce un móvil (fotos de exámenes y apuntes escaneados). Añadir un tipo es una
     * decisión consciente, no un valor por defecto.
     */
    private static final Map<String, Predicate<byte[]>> ALLOWED = Map.of(
            "application/pdf", startsWith("%PDF"),
            "image/png", startsWithBytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            "image/jpeg", startsWithBytes(0xFF, 0xD8, 0xFF),
            "image/gif", magic -> startsWith("GIF87a").or(startsWith("GIF89a")).test(magic),
            "image/webp", magic -> startsWith("RIFF").test(magic) && hasWebpSignature(magic));

    private static final String ALLOWED_MESSAGE =
            "Tipo de archivo no permitido: solo PDF e imágenes (png, jpg, webp, gif).";

    /**
     * Valida el content-type declarado contra la whitelist y el contenido contra sus magic bytes.
     *
     * @throws InvalidFileOperation si el tipo no está permitido o el contenido no coincide con él.
     */
    public static void assertAllowed(String contentType, byte[] data) {
        String normalized = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        Predicate<byte[]> magic = ALLOWED.get(normalized);
        if (magic == null) {
            throw new InvalidFileOperation(ALLOWED_MESSAGE);
        }
        if (data == null || data.length == 0 || !magic.test(data)) {
            throw new InvalidFileOperation(
                    "El contenido no coincide con el tipo declarado: el archivo puede estar dañado o haber sido renombrado.");
        }
    }

    private static Predicate<byte[]> startsWith(String prefix) {
        return magic -> new String(magic, 0, Math.min(prefix.length(), magic.length), java.nio.charset.StandardCharsets.ISO_8859_1)
                .startsWith(prefix);
    }

    private static Predicate<byte[]> startsWithBytes(int... prefix) {
        return magic -> {
            if (magic.length < prefix.length) {
                return false;
            }
            for (int i = 0; i < prefix.length; i++) {
                if ((magic[i] & 0xFF) != prefix[i]) {
                    return false;
                }
            }
            return true;
        };
    }

    /** WEBP: {@code RIFF} + 4 bytes de tamaño + la firma {@code WEBP} en los bytes 8..11. */
    private static boolean hasWebpSignature(byte[] magic) {
        return magic.length >= 12 && new String(magic, 8, 4, java.nio.charset.StandardCharsets.ISO_8859_1).equals("WEBP");
    }
}
