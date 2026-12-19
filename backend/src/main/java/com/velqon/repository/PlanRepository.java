package com.velqon.repository;

import com.velqon.model.PlanDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface PlanRepository extends MongoRepository<PlanDocument, String> {
    List<PlanDocument> findByProjectIdOrderByCreatedAtDesc(String projectId);
}
