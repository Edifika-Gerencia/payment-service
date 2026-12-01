package com.edifika.payment.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "documents", indexes = @Index(name = "idx_doc_building", columnList = "building_id"))
@Getter @Setter
public class StoredDocument {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long buildingId;
    /** VOUCHER | INVOICE | MINUTES | REGULATION | CONTRACT | OTHER */
    @Column(nullable = false, length = 20) private String type;
    @Column(nullable = false, length = 150) private String name;
    @Column(length = 300) private String description;
    @Column(nullable = false, length = 255) private String originalFilename;
    @Column(nullable = false, length = 100) private String contentType;
    @Column(nullable = false) private long sizeBytes;
    @Column(nullable = false, length = 80) private String storedFilename;
    /** NONE | PAYMENT | EXPENSE */
    @Column(nullable = false, length = 20) private String relatedType = "NONE";
    private Long relatedId;
    @Column(nullable = false) private boolean visibleToResidents = false;
    @Column(nullable = false) private Long uploadedBy;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
}
