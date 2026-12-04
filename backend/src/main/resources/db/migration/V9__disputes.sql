-- Disputes workflow (v3.1, FR-81, FR-64): the creator's response, evidence from both sides, and the admin's decision.
ALTER TABLE disputes ADD COLUMN public_id VARCHAR(26);
ALTER TABLE disputes ADD COLUMN creator_response VARCHAR(2000);
ALTER TABLE disputes ADD COLUMN responded_at DATETIME(6);
ALTER TABLE disputes ADD COLUMN resolution_reason VARCHAR(30);
ALTER TABLE disputes ADD COLUMN resolution_note VARCHAR(1000);
ALTER TABLE disputes ADD COLUMN resolved_by BIGINT;
-- Rows opened before this migration get a stable 26-character id (new rows get a ULID).
UPDATE disputes SET public_id = CONCAT('01DSP', LPAD(CAST(id AS CHAR), 21, '0')) WHERE public_id IS NULL;
ALTER TABLE disputes ADD CONSTRAINT uq_disputes_public_id UNIQUE (public_id);
CREATE INDEX ix_disputes_status ON disputes (status, created_at);

CREATE TABLE dispute_evidence (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id   VARCHAR(26)   NOT NULL,
  dispute_id  BIGINT        NOT NULL,
  side        VARCHAR(10)   NOT NULL,
  kind        VARCHAR(10)   NOT NULL,
  url         VARCHAR(2048) NOT NULL,
  name        VARCHAR(200),
  note        VARCHAR(500),
  created_at  DATETIME(6)   NOT NULL,
  CONSTRAINT uq_dispute_evidence_public_id UNIQUE (public_id),
  CONSTRAINT fk_dispute_evidence_dispute FOREIGN KEY (dispute_id) REFERENCES disputes (id)
);
CREATE INDEX ix_dispute_evidence_dispute ON dispute_evidence (dispute_id, id);
