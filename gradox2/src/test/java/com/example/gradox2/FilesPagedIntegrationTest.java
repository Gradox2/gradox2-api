package com.example.gradox2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.example.gradox2.init.BackfillRunner;
import com.example.gradox2.persistence.entities.Course;
import com.example.gradox2.persistence.entities.Degree;
import com.example.gradox2.persistence.entities.File;
import com.example.gradox2.persistence.entities.Subject;
import com.example.gradox2.persistence.entities.User;
import com.example.gradox2.persistence.entities.enums.FileType;
import com.example.gradox2.persistence.entities.enums.FileVisibility;
import com.example.gradox2.persistence.repository.CourseRepository;
import com.example.gradox2.persistence.repository.DegreeRepository;
import com.example.gradox2.persistence.repository.FileRepository;
import com.example.gradox2.persistence.repository.SubjectRepository;
import com.example.gradox2.persistence.repository.UserRepository;
import com.example.gradox2.security.InMemoryRateLimiter;
import com.example.gradox2.support.TestDatabaseCleaner;
import com.example.gradox2.support.TestDegrees;
import com.example.gradox2.utils.SearchText;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Catálogo paginado con filtros y búsqueda servidor-side (GET /files, revisión P1).
 *
 * <p>{@code /files/all} trunca en 100 archivos y no escala con el catálogo real; este listado pagina,
 * filtra y busca en la base, con búsqueda insensible a acentos gracias al {@code search_text}
 * normalizado (V19).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FilesPagedIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DegreeRepository degreeRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private SubjectRepository subjectRepository;

    @Autowired
    private FileRepository fileRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private InMemoryRateLimiter rateLimiter;

    @Autowired
    private TestDatabaseCleaner databaseCleaner;

    @Autowired
    private BackfillRunner backfillRunner;

    private Degree informatica;
    private Subject algebra;
    private Subject quimica;
    private User uploader;

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
        databaseCleaner.clean();

        informatica = TestDegrees.informatica(degreeRepository);
        Degree quimicaDegree = TestDegrees.quimica(degreeRepository);
        Course curso1 = courseRepository.save(Course.builder()
                .code("1").name("Primer curso").degree(informatica).build());
        algebra = subjectRepository.save(Subject.builder()
                .code("G4012201").name("Álgebra").course(curso1).build());
        Course cursoQuimica = courseRepository.save(Course.builder()
                .code("1").name("Primer curso").degree(quimicaDegree).build());
        quimica = subjectRepository.save(Subject.builder()
                .code("G4022101").name("Química general").course(cursoQuimica).build());
        uploader = userRepository.save(User.builder()
                .username("pageduploader")
                .email("pageduploader@rai.usc.es")
                .passwordHash("hash")
                .role(com.example.gradox2.persistence.entities.enums.UserRole.USER)
                .degree(informatica)
                .enabled(true)
                .build());
    }

    @Test
    void pagesThroughTheCatalogue() throws Exception {
        publish("Apuntes de Álgebra", algebra, FileType.APUNTES, 3.0);
        publish("Examen de Álgebra", algebra, FileType.EXAMEN, 0.0);
        publish("Ejercicios de Álgebra", algebra, FileType.EJERCICIO, 1.0);
        publish("Química general", quimica, FileType.APUNTES, 0.0);
        publish("Otro material", quimica, FileType.OTRO, 5.0);

        // Página 0 con tamaño 2: dos archivos de los cinco totales, y no es la última.
        mockMvc.perform(get("/files").param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.last").value(false));

        // Última página: el archivo restante y last=true.
        mockMvc.perform(get("/files").param("page", "2").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.last").value(true));
    }

    @Test
    void filtersByTypeDegreeAndSubject() throws Exception {
        publish("Apuntes de Álgebra", algebra, FileType.APUNTES, 0.0);
        publish("Examen de Álgebra", algebra, FileType.EXAMEN, 0.0);
        publish("Química general", quimica, FileType.APUNTES, 0.0);

        mockMvc.perform(get("/files").param("type", "APUNTES"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/files").param("degreeId", String.valueOf(informatica.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/files").param("subjectId", String.valueOf(quimica.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].fileName").value("Química general"));
    }

    @Test
    void searchIsAccentAndCaseInsensitive() throws Exception {
        publish("Álgebra Lineal I", algebra, FileType.APUNTES, 0.0);

        // «algebra» (sin acento, minúsculas) encuentra «Álgebra».
        mockMvc.perform(get("/files").param("q", "ALGEBRA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].fileName").value("Álgebra Lineal I"));

        mockMvc.perform(get("/files").param("q", "inexistente"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void sortsByScoreWhenAsked() throws Exception {
        publish("Poco valorado", algebra, FileType.APUNTES, 1.0);
        publish("Muy valorado", algebra, FileType.APUNTES, 9.0);

        mockMvc.perform(get("/files").param("sort", "top"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].fileName").value("Muy valorado"))
                .andExpect(jsonPath("$.content[1].fileName").value("Poco valorado"));
    }

    @Test
    void backfillFillsSearchTextOfFilesPublishedBeforeV19() throws Exception {
        // Filas anteriores a la columna: se rellenan al arrancar y quedan buscables.
        publish("Manual de Álgebra", algebra, FileType.APUNTES, 0.0);
        File legacy = fileRepository.findAll().get(0);
        legacy.setSearchText(null);
        fileRepository.saveAndFlush(legacy);

        backfillRunner.run();

        File reloaded = fileRepository.findById(legacy.getId()).orElseThrow();
        assertThat(reloaded.getSearchText()).contains("algebra");
        mockMvc.perform(get("/files").param("q", "manual"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    private void publish(String title, Subject subject, FileType type, double score) {
        fileRepository.save(File.builder()
                .title(title)
                .description("Descripción de " + title)
                .type(type)
                .objectKey("files/" + title.toLowerCase().replace(' ', '-') + ".pdf")
                .originalFilename(title.toLowerCase().replace(' ', '-') + ".pdf")
                .sizeBytes(1024L)
                .fileHash("hash-" + title)
                .subject(subject)
                .uploader(uploader)
                .visibilityLevel(FileVisibility.PUBLIC)
                .score(score)
                .searchText(SearchText.of(title, title.toLowerCase().replace(' ', '-') + ".pdf",
                        subject.getName(), subject.getCode(),
                        subject.getCourse().getDegree().getName(),
                        subject.getCourse().getDegree().getCode()))
                .build());
    }
}
