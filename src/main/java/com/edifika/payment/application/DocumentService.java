package com.edifika.payment.application;

import com.edifika.payment.domain.StoredDocument;
import com.edifika.payment.infrastructure.DocumentRepository;
import com.edifika.payment.shared.exception.BusinessException;
import com.edifika.payment.shared.security.Access;
import com.edifika.payment.shared.security.CurrentUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional
public class DocumentService {

    private static final Set<String> TYPES = Set.of("VOUCHER", "INVOICE", "MINUTES", "REGULATION", "CONTRACT", "OTHER");
    private static final Set<String> RELATED = Set.of("NONE", "PAYMENT", "EXPENSE");
    private static final Set<String> EXT = Set.of("pdf", "png", "jpg", "jpeg", "xlsx", "docx", "csv", "txt");

    private final DocumentRepository documents;
    private final Access access;
    private final Path root;

    public DocumentService(DocumentRepository documents, Access access, @Value("${documents.storage-path}") String path) throws IOException {
        this.documents = documents;
        this.access = access;
        this.root = Path.of(path).toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    public StoredDocument upload(MultipartFile file, Long buildingId, String type, String name, String description,
                                 String relatedType, Long relatedId, boolean visibleToResidents) throws IOException {
        access.assertBuilding(buildingId);
        if (file == null || file.isEmpty()) throw new BusinessException("Selecciona un archivo");
        if (!TYPES.contains(type)) throw new BusinessException("Tipo de documento invalido");
        String rel = relatedType == null ? "NONE" : relatedType;
        if (!RELATED.contains(rel)) throw new BusinessException("Tipo de relacion invalido");
        if (!"NONE".equals(rel) && relatedId == null) throw new BusinessException("Indica el registro relacionado");
        String original = file.getOriginalFilename() == null ? "archivo" : Path.of(file.getOriginalFilename()).getFileName().toString();
        String ext = original.contains(".") ? original.substring(original.lastIndexOf('.') + 1).toLowerCase() : "";
        if (!EXT.contains(ext)) throw new BusinessException("Formato no permitido. Usa: " + String.join(", ", EXT));
        String stored = UUID.randomUUID() + "." + ext;
        Files.copy(file.getInputStream(), root.resolve(stored));

        var d = new StoredDocument();
        d.setBuildingId(buildingId);
        d.setType(type);
        d.setName(name == null || name.isBlank() ? original : name.trim());
        d.setDescription(description);
        d.setOriginalFilename(original);
        d.setContentType(file.getContentType() == null ? "application/octet-stream" : file.getContentType());
        d.setSizeBytes(file.getSize());
        d.setStoredFilename(stored);
        d.setRelatedType(rel);
        d.setRelatedId(relatedId);
        d.setVisibleToResidents(visibleToResidents);
        d.setUploadedBy(CurrentUser.id());
        return documents.save(d);
    }

    @Transactional(readOnly = true)
    public List<StoredDocument> list(Long buildingId) {
        var mine = access.myBuildingIds();
        if (CurrentUser.isAdmin()) return documents.findAllByOrderByCreatedAtDesc().stream()
                .filter(d -> mine.contains(d.getBuildingId()) && (buildingId == null || d.getBuildingId().equals(buildingId))).toList();
        if (mine.isEmpty()) return List.of();
        return documents.findByBuildingIdInAndVisibleToResidentsTrueOrderByCreatedAtDesc(mine).stream()
                .filter(d -> buildingId == null || d.getBuildingId().equals(buildingId)).toList();
    }

    @Transactional(readOnly = true)
    public StoredDocument get(Long id) {
        var d = documents.findById(id).orElseThrow(() -> BusinessException.notFound("Documento no encontrado"));
        access.assertBuilding(d.getBuildingId());
        if (!CurrentUser.isAdmin()) {
            if (!d.isVisibleToResidents()) throw BusinessException.forbidden("No tienes acceso a este documento");
        }
        return d;
    }

    @Transactional(readOnly = true)
    public Resource file(StoredDocument d) {
        var p = root.resolve(d.getStoredFilename()).normalize();
        if (!p.startsWith(root) || !Files.exists(p)) throw BusinessException.notFound("El archivo ya no existe en el almacenamiento");
        return new FileSystemResource(p);
    }

    public void delete(Long id) throws IOException {
        var d = documents.findById(id).orElseThrow(() -> BusinessException.notFound("Documento no encontrado"));
        access.assertBuilding(d.getBuildingId());
        Files.deleteIfExists(root.resolve(d.getStoredFilename()).normalize());
        documents.delete(d);
    }
}
