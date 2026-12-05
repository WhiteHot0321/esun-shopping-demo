-- Task 090 R1: policy documents become a third retrieval source, and every embedding row records the model that
-- produced it so rows from a different model are re-embedded instead of being compared with the wrong vectors.
-- Additive only: the ENUM gains a value at the end and the new column is nullable (NULL = model unknown, re-embed).
-- Legacy initdb equivalent: backend/DB/17_rag_policy_source.sql.
ALTER TABLE doc_embedding
    MODIFY COLUMN source_type ENUM('product', 'faq', 'policy') NOT NULL,
    ADD COLUMN embed_model VARCHAR(100) NULL AFTER embedding;
