# VELQON — Conversation Persistence Report

## 1. Backend Persistence Architecture
- **Model**: `backend/src/main/java/com/velqon/model/ConversationDocument.java` mapped to MongoDB collection `conversations` (`@Document(collection = "conversations")`), with indexed `ownerUsername` and `projectId`, `title`, `archived`, `messages` (storing `role`, `content`, `provider`, `model`, `executionId`, `toolsUsed`, `attachedFiles`, `inputTokens`, `outputTokens`, `latencyMs`, `timestamp`), `createdAt`, and `updatedAt`.
- **Repository**: `backend/src/main/java/com/velqon/repository/ConversationRepository.java` providing `findByOwnerUsernameOrderByUpdatedAtDesc` and `findByIdAndOwnerUsername`.
- **Service**: `backend/src/main/java/com/velqon/service/ConversationService.java` supporting:
  - `list(projectId, archived, query, page, size)` with keyword search, active/archived filtering, and pagination.
  - `get(id)`, `archive(id, archived)`, and `delete(id)` with strict authenticated owner verification.
  - `sendMessage(conversationId, projectId, message, attachedFiles)` integrating `QuotaAndSubscriptionService`, `ProjectContextRetriever`, `AgentRouter`, and `ModelSelector`.
- **Controller**: `backend/src/main/java/com/velqon/controller/ConversationController.java` exposing:
  - `GET /api/conversations`
  - `POST /api/conversations`
  - `GET /api/conversations/{id}`
  - `PUT /api/conversations/{id}/archive`
  - `DELETE /api/conversations/{id}`

## 2. Frontend Integration
- `frontend/src/components/ConversationsPanel.jsx` provides conversation listing, search, active/archived tabs, pagination, conversation continuation, file attachment, archive/restore, and delete with confirmation.

## 3. Verification Evidence
- Unit tests in `ConversationAndDatabaseTest.java`:
  - Verified conversation creation, persistence across reconstructed `ConversationService` instances (restart simulation), multi-turn continuation, quota consumption, search/archive/pagination/delete, cross-user access rejection, and unauthenticated rejection (`mvn clean test -B`: `66/66` passed).
- Live HTTP checks against `velqon-backend-1`:
  - Unauthenticated `GET /api/conversations` returned `403`.
  - Authenticated `GET /api/conversations` returned `200` (`total: 0` for new test user).
