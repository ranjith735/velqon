package com.velqon.repository;

import com.velqon.model.ArtifactDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ArtifactRepository extends MongoRepository<ArtifactDocument, String> {
    List<ArtifactDocument> findByProjectIdOrderByCreatedAtDesc(String projectId);
}
