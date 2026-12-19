package com.velqon.repository;

import com.velqon.model.DeploymentDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface DeploymentRepository extends MongoRepository<DeploymentDocument, String> {
    List<DeploymentDocument> findByProjectIdOrderByDeployedAtDesc(String projectId);
}
