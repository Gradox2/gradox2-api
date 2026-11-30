package com.example.gradox2.support;

import java.nio.charset.StandardCharsets;

/**
 * Contenido de archivo válido para las subidas de los tests.
 *
 * <p>Las subidas validan el contenido contra los magic bytes del tipo declarado
 * ({@code UploadValidation}), no solo el content-type: un payload cualquiera con
 * {@code application/pdf} ya no pasa. Los tests usan estos payloads, que empiezan
 * con la firma real de cada formato.
 */
public final class TestFiles {

    private TestFiles() {
    }

    /** PDF mínimo con la firma {@code %PDF}. */
    public static byte[] pdf(String body) {
        return ("%PDF-1.4\n" + body).getBytes(StandardCharsets.ISO_8859_1);
    }

    public static byte[] pdf() {
        return pdf("%contenido-de-prueba\n");
    }

    /** PNG mínimo con su firma de 8 bytes. */
    public static byte[] png() {
        return new byte[]{
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D,
                0x49, 0x48, 0x44, 0x52
        };
    }
}
