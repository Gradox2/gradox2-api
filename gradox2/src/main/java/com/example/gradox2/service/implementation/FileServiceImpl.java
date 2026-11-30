package com.example.gradox2.service.implementation;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.gradox2.persistence.entities.File;
import com.example.gradox2.persistence.entities.FileProposal;
import com.example.gradox2.persistence.entities.User;
import com.example.gradox2.persistence.entities.GlobalConfig;
import com.example.gradox2.persistence.entities.Score;
import com.example.gradox2.persistence.entities.enums.ActionType;
import com.example.gradox2.persistence.entities.enums.FileVisibility;
import com.example.gradox2.persistence.entities.enums.UserRole;
import com.example.gradox2.persistence.entities.enums.ProposalStatus;
import com.example.gradox2.persistence.repository.FileRepository;
import com.example.gradox2.persistence.repository.ScoreRepository;
import com.example.gradox2.persistence.repository.FileProposalRepository;
import com.example.gradox2.persistence.repository.UserRepository;
import com.example.gradox2.service.interfaces.IGlobalConfigService;
import com.example.gradox2.presentation.dto.files.FileDownloadResponse;
import com.example.gradox2.presentation.dto.files.FileResponse;
import com.example.gradox2.presentation.dto.vote.VoteResponse;
import com.example.gradox2.service.exceptions.InvalidFileOperation;
import com.example.gradox2.service.exceptions.InvalidRoleOperationException;
import com.example.gradox2.service.exceptions.NotFoundException;
import com.example.gradox2.service.interfaces.FileUrlSigner;
import com.example.gradox2.service.interfaces.IAuditService;
import com.example.gradox2.service.interfaces.IFileService;
import com.example.gradox2.utils.ContentDisposition;
import com.example.gradox2.utils.FileNames;
import com.example.gradox2.security.DegreeAccessGuard;
import com.example.gradox2.utils.GetAuthUser;
import com.example.gradox2.utils.IdentityVisibility;
import com.example.gradox2.utils.mapper.FileMapper;

@Service
public class FileServiceImpl implements IFileService {
    private static final int MAX_LIST_SIZE = 100;
    private static final int MAX_PAGE_SIZE = 50;

    private final FileRepository fileRepository;
    private final FileProposalRepository uploadProposalRepository;
    private final ScoreRepository scoreRepository;
    private final UserRepository userRepository;
    private final IGlobalConfigService voteConfigService;
    private final S3StorageService s3StorageService;
    private final FileUrlSigner fileUrlSigner;
    private final IAuditService auditService;
    private final DegreeAccessGuard degreeAccessGuard;

    public FileServiceImpl(FileRepository fileRepository,
            FileProposalRepository uploadProposalRepository,
            IGlobalConfigService voteConfigService, ScoreRepository scoreRepository,
            UserRepository userRepository, S3StorageService s3StorageService,
            FileUrlSigner fileUrlSigner, IAuditService auditService,
            DegreeAccessGuard degreeAccessGuard) {
        this.fileRepository = fileRepository;
        this.uploadProposalRepository = uploadProposalRepository;
        this.scoreRepository = scoreRepository;
        this.userRepository = userRepository;
        this.voteConfigService = voteConfigService;
        this.s3StorageService = s3StorageService;
        this.fileUrlSigner = fileUrlSigner;
        this.auditService = auditService;
        this.degreeAccessGuard = degreeAccessGuard;
    }

    @Transactional
    public FileDownloadResponse downloadFile(Long id) {
        File file = fileRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("File not found"));

        User viewer = GetAuthUser.getCurrentUserOrNull();
        if (!IdentityVisibility.canViewContent(file, viewer)) {
            // No revelar la existencia del archivo a quien no puede acceder a él.
            throw new NotFoundException("File not found");
        }

        file.incrementDownloadCount();
        fileRepository.save(file);

        String filename = file.getOriginalFilename() != null
                ? FileNames.sanitize(file.getOriginalFilename())
                : null;
        String url = fileUrlSigner.presignedGetUrl(file.getObjectKey(),
                ContentDisposition.attachmentOf(filename != null ? filename : file.getTitle()));
        return FileDownloadResponse.builder().url(url).build();
    }

    // WAVE2 S4: el mapeo lee `scores` (lazy, con @BatchSize). Sin transacción, la sesión se cierra
    // dentro del repositorio y el mapeo dependía de OSIV para no explotar: una consulta por archivo.
    @Transactional(readOnly = true)
    public List<FileResponse> getAllFiles() {
        User viewer = GetAuthUser.getCurrentUserOrNull();
        return fileRepository.findAllWithDetails(PageRequest.of(0, MAX_LIST_SIZE)).stream()
            .map(file -> FileMapper.toFileResponse(file, viewer))
                .collect(Collectors.toList());
    }

    /**
     * Página del catálogo (revisión P1: el listado completo no escala y /files/all trunca en 100).
     * Los filtros son opcionales y la búsqueda compara contra el search_text normalizado, así que
     * «algebra» encuentra «Álgebra» sin extensiones de SQL.
     */
    @Transactional(readOnly = true)
    public com.example.gradox2.presentation.dto.files.PagedFilesResponse getFilesPaged(
            int page, int size, String query, com.example.gradox2.persistence.entities.enums.FileType type,
            Long degreeId, Long courseId, Long subjectId, String sort) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String pattern = (query == null || query.isBlank())
                ? null
                : "%" + com.example.gradox2.utils.SearchText.normalize(query.trim()) + "%";
        var pageable = PageRequest.of(safePage, safeSize, sortOf(sort));

        User viewer = GetAuthUser.getCurrentUserOrNull();
        var result = fileRepository.searchFiles(type, subjectId, courseId, degreeId, pattern, pageable);
        return com.example.gradox2.presentation.dto.files.PagedFilesResponse.of(
                result.map(file -> FileMapper.toFileResponse(file, viewer)));
    }

    /** Orden permitido del catálogo: lista cerrada, nada de paths de ordenación arbitrarios. */
    private static org.springframework.data.domain.Sort sortOf(String sort) {
        if ("top".equals(sort)) {
            return org.springframework.data.domain.Sort.by(
                    org.springframework.data.domain.Sort.Order.desc("score"),
                    org.springframework.data.domain.Sort.Order.desc("uploadAt"));
        }
        if ("title".equals(sort)) {
            return org.springframework.data.domain.Sort.by(
                    org.springframework.data.domain.Sort.Order.asc("title"),
                    org.springframework.data.domain.Sort.Order.asc("id"));
        }
        if ("subject".equals(sort)) {
            return org.springframework.data.domain.Sort.by(
                    org.springframework.data.domain.Sort.Order.asc("subject.name"),
                    org.springframework.data.domain.Sort.Order.asc("title"),
                    org.springframework.data.domain.Sort.Order.asc("id"));
        }
        // Por defecto, lo más reciente primero.
        return org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Order.desc("uploadAt"),
                org.springframework.data.domain.Sort.Order.desc("id"));
    }

    @Transactional(readOnly = true)
    public FileResponse getFile(Long id) {
        File file = fileRepository.findByIdWithDetails(id)
                .orElseThrow(() -> new NotFoundException("File not found"));

        return FileMapper.toFileResponse(file, GetAuthUser.getCurrentUserOrNull());
    }

    @Transactional
    public com.example.gradox2.presentation.dto.fileProposal.FileProposalResponse requestFileDeletion(Long id) {
        File file = fileRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("File not found"));

        // El grado se deriva del archivo, nunca del payload (GRADOS.md §5.2).
        degreeAccessGuard.requireSameDegree(file.getSubject().getDegree());

        if (uploadProposalRepository.existsByFileAndStatus(file, ProposalStatus.PENDING)) {
            throw new InvalidFileOperation("An active deletion proposal already exists for this file");
        }

        User requester = GetAuthUser.getAuthUser();
        GlobalConfig config = voteConfigService.getConfig();

        FileProposal proposal = new FileProposal();
        proposal.setProposer(requester);
        proposal.setFile(file);
        proposal.setStatus(ProposalStatus.PENDING);
        proposal.setActionType(ActionType.DELETE);
        proposal.setQuorumRequired(config.getQuorumRequired());
        proposal.setApprovalThreshold(config.getApprovalThreshold());

        uploadProposalRepository.save(proposal);
        auditService.record(ActionType.DELETE, "File", file.getId(), "Propuesta de borrado creada");
        return com.example.gradox2.utils.mapper.FileProposalMapper.toFileProposalResponse(proposal, requester);
    }

    @Transactional
    public VoteResponse voteFile(Long id, boolean upvote) {
        File file = fileRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("File not found"));

        User user = degreeAccessGuard.requireSameDegree(file.getSubject().getDegree());

        // D12: puntuar un archivo también es votar, y el ADMIN no vota.
        if (user.getRole() == UserRole.ADMIN) {
            throw new InvalidRoleOperationException(
                    "El administrador de plataforma no participa en las votaciones.");
        }

        // Comprobar si ya existe voto
        Score existingScore = scoreRepository.findByFileAndUser(file, user);

        if (existingScore != null) {
            // Repetir la misma puntuación es idempotente, no un error (WAVE1 S6): en una carrera entre
            // dos peticiones del mismo usuario, la que lee después del commit de la otra ve el score
            // existente y devuelve el estado sin tocar nada; la que pierde la carrera en la inserción
            // recibe 409 del índice único (uk_scores_file_voter). Antes este camino respondía 400
            // INVALID_FILE_OPERATION y el resultado de la carrera dependía del interleaving.
            if ((upvote && existingScore.getScore() == 1.0) ||
                (!upvote && existingScore.getScore() == -1.0)) {
                return new VoteResponse(existingScore.getId(), id, user.getUsername(), upvote,
                        existingScore.getScoredAt());
            }

            // Si quiere cambiar el voto, actualizarlo
            existingScore.setScore(upvote ? 1.0 : -1.0);
            scoreRepository.save(existingScore);
            fileRepository.save(file);
            return new VoteResponse(existingScore.getId(), id, user.getUsername(), upvote, existingScore.getScoredAt());
        }

        // Nuevo voto
        Score score = Score.builder()
                .user(user)
                .file(file)
                .score(upvote ? 1.0 : -1.0)
                .build();

        file.addScore(score);
        scoreRepository.save(score);
        fileRepository.save(file);

        user.setReputation(Math.max(0, user.getReputation() + 1.0));
        userRepository.save(user);

        return new VoteResponse(score.getId(), id, user.getUsername(), upvote, score.getScoredAt());
    }


    @Transactional
    public VoteResponse retractVote(Long id) {
        // Obtener el archivo
        File file = fileRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("File not found"));

        // Obtener el usuario autenticado
        User user = GetAuthUser.getAuthUser();

        // Buscar el voto existente
        Score existingScore = scoreRepository.findByFileAndUser(file, user);
        if (existingScore == null) {
            throw new NotFoundException("No existing vote to retract");
        }

        // Eliminar el score
        file.removeScore(existingScore);
        scoreRepository.delete(existingScore);
        fileRepository.save(file);

        return new VoteResponse(existingScore.getId(), id, user.getUsername(), false, existingScore.getScoredAt());
    }

    @Transactional
    public FileResponse updateFileVisibility(Long id, FileVisibility visibilityLevel) {
        File file = fileRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("File not found"));

        User requester = degreeAccessGuard.requireSameDegree(file.getSubject().getDegree());

        if (!IdentityVisibility.isSameUser(file.getUploader(), requester) && !IdentityVisibility.isMaster(requester)) {
            throw new InvalidFileOperation("Only the uploader or a master can change visibility");
        }

        file.setVisibilityLevel(visibilityLevel);
        fileRepository.save(file);

        return FileMapper.toFileResponse(file, requester);
    }
}
