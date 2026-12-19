package com.velqon.repository;

import com.velqon.model.Project;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ProjectRepository extends MongoRepository<Project, String> {
    List<Project> findByUserIdOrderByUpdatedAtDesc(String userId);
}
