package com.velqon.repository;

import com.velqon.model.PipelineJobDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PipelineJobRepository extends MongoRepository<PipelineJobDocument, String> {

    Optional<PipelineJobDocument> findByJobIdAndOwnerUsername(String jobId, String ownerUsername);

    boolean existsByProjectIdAndStateIn(String projectId, Collection<String> states);

    List<PipelineJobDocument> findByStateIn(Collection<String> states);
}
