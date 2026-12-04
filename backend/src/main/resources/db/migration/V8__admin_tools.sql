-- Admin tools (Phase 1, Weeks 16–18, module 1): FR-80 – FR-85. Mirrors the mock's handlers/admin.ts.

-- FR-85: anyone signed in can report a creator, a brand, a message or a review; admins resolve reports.
CREATE TABLE reports (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id       VARCHAR(26)   NOT NULL,
  reporter_id     BIGINT        NOT NULL,
  target_type     VARCHAR(10)   NOT NULL,
  -- Creator username, brand user public id, message public id or review public id.
  target_id       VARCHAR(100)  NOT NULL,
  reason          VARCHAR(24)   NOT NULL,
  details         VARCHAR(1000),
  status          VARCHAR(14)   NOT NULL,
  created_at      DATETIME(6)   NOT NULL,
  resolved_at     DATETIME(6),
  resolved_by     BIGINT,
  resolution_note VARCHAR(1000),
  CONSTRAINT uq_reports_public_id UNIQUE (public_id),
  CONSTRAINT fk_reports_reporter FOREIGN KEY (reporter_id) REFERENCES users (id)
);
CREATE INDEX ix_reports_status ON reports (status, created_at);
CREATE INDEX ix_reports_reporter ON reports (reporter_id, target_type, target_id);
