package com.velqon.repository;

import com.velqon.model.PromptLogDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface PromptLogRepository extends MongoRepository<PromptLogDocument, String> {
    List<PromptLogDocument> findByProjectIdOrderByCreatedAtDesc(String projectId);
}
