package com.velqon.repository;

import com.velqon.model.UserDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface UserRepository extends MongoRepository<UserDocument, String> {
    Optional<UserDocument> findFirstByUsername(String username);

    default Optional<UserDocument> findByUsername(String username) {
        return findFirstByUsername(username);
    }
}
