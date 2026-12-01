package com.edifika.payment.interfaces;

import com.edifika.payment.application.*;
import com.edifika.payment.domain.*;
import com.edifika.payment.interfaces.Dtos.*;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/payments/documents")
public class DocumentController {
    private final DocumentService service;
    public DocumentController(DocumentService service) { this.service = service; }

    @GetMapping
    public List<StoredDocument> list(@RequestParam(required = false) Long buildingId) { return service.list(buildingId); }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public StoredDocument upload(@RequestPart("file") MultipartFile file, @RequestParam Long buildingId, @RequestParam String type,
                                 @RequestParam(required = false) String name, @RequestParam(required = false) String description,
                                 @RequestParam(required = false) String relatedType, @RequestParam(required = false) Long relatedId,
                                 @RequestParam(defaultValue = "false") boolean visibleToResidents) throws IOException {
        return service.upload(file, buildingId, type, name, description, relatedType, relatedId, visibleToResidents);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<org.springframework.core.io.Resource> download(@PathVariable Long id) {
        var d = service.get(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(d.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(d.getOriginalFilename()).build().toString())
                .body(service.file(d));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void delete(@PathVariable Long id) throws IOException { service.delete(id); }
}
