package com.example.gradox2.service.interfaces;

import java.util.List;

import com.example.gradox2.persistence.entities.enums.FileType;
import com.example.gradox2.persistence.entities.enums.FileVisibility;
import com.example.gradox2.presentation.dto.fileProposal.FileProposalResponse;
import com.example.gradox2.presentation.dto.files.FileDownloadResponse;
import com.example.gradox2.presentation.dto.files.FileResponse;
import com.example.gradox2.presentation.dto.files.PagedFilesResponse;
import com.example.gradox2.presentation.dto.vote.VoteResponse;

public interface IFileService {

    FileProposalResponse requestFileDeletion(Long id);
    List<FileResponse> getAllFiles();
    FileResponse getFile(Long id);
    FileDownloadResponse downloadFile(Long id);
    VoteResponse voteFile(Long id, boolean upvote);
    VoteResponse retractVote(Long id);
    FileResponse updateFileVisibility(Long id, FileVisibility visibilityLevel);

    /**
     * Página del catálogo con filtros y búsqueda servidor-side (revisión P1). Todos los filtros son
     * opcionales; {@code sort} es uno de {@code recent|top|title|subject}.
     */
    PagedFilesResponse getFilesPaged(int page, int size, String query, FileType type,
            Long degreeId, Long courseId, Long subjectId, String sort);
}
