package com.example.gradox2.persistence.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.gradox2.persistence.entities.File;
import com.example.gradox2.persistence.entities.enums.FileType;

public interface FileRepository extends JpaRepository<File, Long> {
    //Find methods
    List<File> findByTitle(String title);
    List<File> findByType(FileType type);
    List<File> findBySubjectId(Long subjectId);
    List<File> findByUploaderId(Long uploaderId);
    List<File> findByUploaderIdAndSubjectId(Long uploaderId, Long subjectId);
    List<File> findBySizeBytesIsNull();

    /**
     * Listado y detalle con asignatura, curso y grado precargados: el mapper expone los tres, así que sin
     * el fetch serían tres consultas por archivo.
     */
    @Query("select f from File f join fetch f.subject s join fetch s.course c join fetch c.degree "
            + "join fetch f.uploader order by f.id desc")
    List<File> findAllWithDetails(Pageable pageable);

    /**
     * Listado paginado del catálogo (GET /files). Todos los filtros son opcionales: un parámetro nulo
     * no restringe. Los fetch son ManyToOne, seguros junto a la paginación; el score es una columna
     * desnormalizada, así que ordenar por valoración no requiere agregar nada.
     */
    @Query("select f from File f join fetch f.subject s join fetch s.course c join fetch c.degree "
            + "join fetch f.uploader "
            + "where (:type is null or f.type = :type) "
            + "and (:subjectId is null or s.id = :subjectId) "
            + "and (:courseId is null or s.course.id = :courseId) "
            + "and (:degreeId is null or c.degree.id = :degreeId) "
            + "and (:pattern is null or f.searchText like :pattern)")
    org.springframework.data.domain.Page<File> searchFiles(
            @Param("type") FileType type,
            @Param("subjectId") Long subjectId,
            @Param("courseId") Long courseId,
            @Param("degreeId") Long degreeId,
            @Param("pattern") String pattern,
            Pageable pageable);

    /**
     * Filas anteriores a V19, cuyo texto de búsqueda se rellena al arrancar (BackfillRunner).
     */
    List<File> findBySearchTextIsNull();

    @Query("select f from File f join fetch f.subject s join fetch s.course c join fetch c.degree "
            + "join fetch f.uploader left join fetch f.scores where f.id = :id")
    java.util.Optional<File> findByIdWithDetails(@Param("id") Long id);

    //Stats
    @Query("SELECT COALESCE(SUM(f.sizeBytes), 0) FROM File f")
    Long sumSizeBytes();

    @Query("SELECT COALESCE(SUM(f.downloadCount), 0) FROM File f")
    Long sumDownloadCount();

    @Query("SELECT f.type AS type, COUNT(f) AS count FROM File f GROUP BY f.type ORDER BY COUNT(f) DESC")
    List<FileTypeCount> countByType();

    @Query("SELECT s.code AS code, s.name AS name, c.name AS courseName, COUNT(f) AS count "
            + "FROM Subject s "
            + "LEFT JOIN s.resources f "
            + "LEFT JOIN s.course c "
            + "GROUP BY s.id, s.code, s.name, c.name "
            + "ORDER BY COUNT(f) DESC")
    List<SubjectFileCount> countBySubject();

    interface FileTypeCount {
        FileType getType();
        long getCount();
    }

    interface SubjectFileCount {
        String getCode();
        String getName();
        String getCourseName();
        long getCount();
    }
}
