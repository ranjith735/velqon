package com.velqon.repository;

import com.velqon.model.ConversationDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface ConversationRepository extends MongoRepository<ConversationDocument, String> {

    List<ConversationDocument> findByOwnerUsernameOrderByUpdatedAtDesc(String ownerUsername);

    Optional<ConversationDocument> findByIdAndOwnerUsername(String id, String ownerUsername);
}
