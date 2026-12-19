package com.velqon.repository;

import com.velqon.model.TestRunDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface TestRunRepository extends MongoRepository<TestRunDocument, String> {
    List<TestRunDocument> findByProjectIdOrderByCreatedAtDesc(String projectId);
}
