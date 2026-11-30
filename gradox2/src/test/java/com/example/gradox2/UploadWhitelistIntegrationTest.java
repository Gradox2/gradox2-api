package com.example.gradox2;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.example.gradox2.persistence.entities.Course;
import com.example.gradox2.persistence.entities.Degree;
import com.example.gradox2.persistence.entities.Subject;
import com.example.gradox2.persistence.entities.User;
import com.example.gradox2.persistence.entities.enums.FileType;
import com.example.gradox2.persistence.entities.enums.UserRole;
import com.example.gradox2.persistence.repository.CourseRepository;
import com.example.gradox2.persistence.repository.DegreeRepository;
import com.example.gradox2.persistence.repository.SubjectRepository;
import com.example.gradox2.persistence.repository.UserRepository;
import com.example.gradox2.security.InMemoryRateLimiter;
import com.example.gradox2.support.TestDatabaseCleaner;
import com.example.gradox2.support.TestDegrees;
import com.example.gradox2.support.TestFiles;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Whitelist de tipos en la subida de material (revisión P0).
 *
 * <p>El content-type del cliente es una afirmación: se acepta solo un conjunto cerrado de tipos y
 * el contenido debe empezar con los magic bytes del tipo declarado. Un HTML renombrado a .pdf no
 * entra al bucket, aunque venga con {@code application/pdf}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UploadWhitelistIntegrationTest {

    private static final String PASSWORD = "SecurePass1!";
    private static final AtomicInteger IP_COUNTER = new AtomicInteger(9600);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DegreeRepository degreeRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private SubjectRepository subjectRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private InMemoryRateLimiter rateLimiter;

    @Autowired
    private TestDatabaseCleaner databaseCleaner;

    private Long subjectId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        rateLimiter.clear();
        databaseCleaner.clean();

        Degree degree = TestDegrees.informatica(degreeRepository);
        User uploader = userRepository.save(User.builder()
                .username("uploader")
                .email("uploader@rai.usc.es")
                .passwordHash(passwordEncoder.encode(PASSWORD))
                .role(UserRole.USER)
                .degree(degree)
                .enabled(true)
                .build());
        Course course = courseRepository.save(Course.builder()
                .code("2").name("Segundo curso").degree(degree).build());
        Subject subject = subjectRepository.save(Subject.builder()
                .code("G4012209").name("Asignatura de prueba").course(course).build());
        subjectId = subject.getId();
        token = loginAndGetToken("uploader");
    }

    @Test
    void pdfUploadIsAccepted() throws Exception {
        mockMvc.perform(uploadRequest(new MockMultipartFile(
                "file", "apuntes.pdf", MediaType.APPLICATION_PDF_VALUE, TestFiles.pdf())))
                .andExpect(status().isOk());
    }

    @Test
    void pngUploadIsAccepted() throws Exception {
        mockMvc.perform(uploadRequest(new MockMultipartFile(
                "file", "examen.png", "image/png", TestFiles.png())))
                .andExpect(status().isOk());
    }

    @Test
    void htmlContentTypeIsRejected() throws Exception {
        mockMvc.perform(uploadRequest(new MockMultipartFile(
                "file", "pagina.html", "text/html", "<html>hola</html>".getBytes())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_FILE_OPERATION"));
    }

    @Test
    void executableRenamedToPdfIsRejected() throws Exception {
        // Un zip (o cualquier binario) declarado como PDF: el content-type miente, los magic bytes no.
        byte[] fakePdf = new byte[]{'P', 'K', 0x03, 0x04, 'n', 'o', 't', ' ', 'a', ' ', 'p', 'd', 'f'};
        mockMvc.perform(uploadRequest(new MockMultipartFile(
                "file", "material.pdf", MediaType.APPLICATION_PDF_VALUE, fakePdf)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_FILE_OPERATION"));
    }

    private org.springframework.test.web.servlet.RequestBuilder uploadRequest(MockMultipartFile file) {
        return multipart("/uploadProposal/upload")
                .file(file)
                .param("title", "Material")
                .param("description", "Descripción")
                .param("type", FileType.APUNTES.name())
                .param("subjectId", String.valueOf(subjectId))
                .header("Authorization", "Bearer " + token);
    }

    private String loginAndGetToken(String username) throws Exception {
        String ip = "10.80.0." + IP_COUNTER.incrementAndGet();
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(request -> {
                            request.setRemoteAddr(ip);
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }
}
