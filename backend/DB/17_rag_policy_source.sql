USE esun_shop;

-- Task 090 R1: policy documents as a retrieval source + the embedding model of each row.
-- Idempotent like 16_member_admin.sql. Flyway/prod equivalent: db/migration/V3__rag_policy_source.sql.
-- Re-running the MODIFY is harmless: it only (re)states the ENUM with 'policy' appended at the end.
ALTER TABLE doc_embedding
    MODIFY COLUMN source_type ENUM('product', 'faq', 'policy') NOT NULL;

SET @add_embed_model = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE doc_embedding ADD COLUMN embed_model VARCHAR(100) NULL AFTER embedding',
        'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'doc_embedding' AND column_name = 'embed_model'
);
PREPARE add_embed_model_statement FROM @add_embed_model;
EXECUTE add_embed_model_statement;
DEALLOCATE PREPARE add_embed_model_statement;
