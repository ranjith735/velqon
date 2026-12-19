package com.velqon.repository;

import com.velqon.model.RequirementDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface RequirementRepository extends MongoRepository<RequirementDocument, String> {
    List<RequirementDocument> findByProjectIdOrderByCreatedAtDesc(String projectId);
}
