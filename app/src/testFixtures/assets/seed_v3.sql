-- v3 种子库：给 DebugGroupFixture.installSeed 用，验证「v3 → v4（AI 群聊）」迁移。
-- 由 app/src/testFixtures 打包进 assets，只在 debug 包里存在。
PRAGMA user_version = 3;

CREATE TABLE IF NOT EXISTS `room_master_table` (
    `id` INTEGER PRIMARY KEY,
    `identity_hash` TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS `companions` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `name` TEXT NOT NULL,
    `avatarUri` TEXT,
    `personalityJson` TEXT NOT NULL,
    `relationshipStage` TEXT NOT NULL,
    `boundProviderId` INTEGER NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS `conversations` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `companionId` INTEGER NOT NULL,
    `title` TEXT NOT NULL,
    `summary` TEXT NOT NULL,
    `createdAt` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS `index_conversations_companionId` ON `conversations` (`companionId`);

CREATE TABLE IF NOT EXISTS `messages` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `conversationId` INTEGER NOT NULL,
    `role` TEXT NOT NULL,
    `content` TEXT NOT NULL,
    `attachmentIds` TEXT NOT NULL,
    `analyzed` INTEGER NOT NULL,
    `favorite` INTEGER NOT NULL,
    `createdAt` INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS `index_messages_conversationId` ON `messages` (`conversationId`);
CREATE INDEX IF NOT EXISTS `index_messages_createdAt` ON `messages` (`createdAt`);

CREATE TABLE IF NOT EXISTS `memories` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `companionId` INTEGER NOT NULL,
    `content` TEXT NOT NULL,
    `category` TEXT NOT NULL,
    `confidence` REAL NOT NULL,
    `sourceMessageId` INTEGER NOT NULL,
    `confirmed` INTEGER NOT NULL,
    `enabled` INTEGER NOT NULL,
    `createdAt` INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS `index_memories_companionId` ON `memories` (`companionId`);

CREATE TABLE IF NOT EXISTS `soul_insights` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `companionId` INTEGER NOT NULL,
    `dimension` TEXT NOT NULL,
    `description` TEXT NOT NULL,
    `evidenceMessageIds` TEXT NOT NULL,
    `evidenceCount` INTEGER NOT NULL,
    `confidence` REAL NOT NULL,
    `version` INTEGER NOT NULL,
    `enabled` INTEGER NOT NULL,
    `updatedAt` INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS `index_soul_insights_companionId` ON `soul_insights` (`companionId`);

CREATE TABLE IF NOT EXISTS `insight_history` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `insightId` INTEGER NOT NULL,
    `version` INTEGER NOT NULL,
    `description` TEXT NOT NULL,
    `confidence` REAL NOT NULL,
    `updatedAt` INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS `index_insight_history_insightId` ON `insight_history` (`insightId`);

CREATE TABLE IF NOT EXISTS `attachments` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `messageId` INTEGER NOT NULL,
    `localPath` TEXT NOT NULL,
    `mimeType` TEXT NOT NULL,
    `sizeBytes` INTEGER NOT NULL,
    `encryptedRef` TEXT NOT NULL,
    `createdAt` INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS `ai_providers` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `name` TEXT NOT NULL,
    `protocol` TEXT NOT NULL,
    `baseUrl` TEXT NOT NULL,
    `model` TEXT NOT NULL,
    `temperature` REAL NOT NULL,
    `maxOutputTokens` INTEGER NOT NULL,
    `streaming` INTEGER NOT NULL,
    `supportsVision` INTEGER NOT NULL,
    `thinkingMode` INTEGER NOT NULL,
    `apiKeyRef` TEXT NOT NULL,
    `isDefault` INTEGER NOT NULL,
    `createdAt` INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS `app_settings` (
    `key` TEXT NOT NULL,
    `value` TEXT NOT NULL,
    PRIMARY KEY(`key`)
);

INSERT INTO companions (name, avatarUri, personalityJson, relationshipStage, boundProviderId, createdAt, updatedAt)
VALUES ('种子角色', NULL, '{"styles":["温柔"]}', '亲密', 0, 1700000000000, 1700000000000);
INSERT INTO conversations (companionId, title, summary, createdAt, updatedAt)
VALUES (1, '种子会话', '', 1700000000000, 1700000100000);
INSERT INTO messages (conversationId, role, content, attachmentIds, analyzed, favorite, createdAt)
VALUES (1, 'user', '迁移前的旧消息', '', 0, 0, 1700000000000),
       (1, 'assistant', '旧消息也要完整保留', '', 0, 0, 1700000001000);
