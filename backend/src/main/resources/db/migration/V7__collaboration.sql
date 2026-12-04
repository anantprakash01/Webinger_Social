-- Collaboration around an order (Phase 1, Weeks 12–15, module 5; launch-readiness phase C): drafts shared for
-- approval before posting, product shipping, requests for more time and manual post results. None of these change
-- the order status or move money; each adds a timeline event. Mirrors the mock's handlers/collab.ts.

CREATE TABLE order_drafts (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id    VARCHAR(26)   NOT NULL,
  order_id     BIGINT        NOT NULL,
  note         VARCHAR(1000),
  status       VARCHAR(20)   NOT NULL,
  feedback     VARCHAR(2000),
  submitted_at DATETIME(6)   NOT NULL,
  reviewed_at  DATETIME(6),
  CONSTRAINT uq_order_drafts_public_id UNIQUE (public_id),
  CONSTRAINT fk_order_drafts_order FOREIGN KEY (order_id) REFERENCES orders (id)
);
CREATE INDEX ix_order_drafts_order ON order_drafts (order_id, id);

CREATE TABLE order_draft_items (
  draft_id BIGINT        NOT NULL,
  idx      INT           NOT NULL,
  type     VARCHAR(10)   NOT NULL,
  url      VARCHAR(2048) NOT NULL,
  name     VARCHAR(200),
  CONSTRAINT pk_order_draft_items PRIMARY KEY (draft_id, idx),
  CONSTRAINT fk_order_draft_items_draft FOREIGN KEY (draft_id) REFERENCES order_drafts (id)
);

-- The brand ships the product to the creator (when the brief says so).
CREATE TABLE order_shipments (
  order_id        BIGINT      NOT NULL PRIMARY KEY,
  courier         VARCHAR(60) NOT NULL,
  tracking_number VARCHAR(40) NOT NULL,
  shipped_at      DATETIME(6) NOT NULL,
  received_at     DATETIME(6),
  CONSTRAINT fk_order_shipments_order FOREIGN KEY (order_id) REFERENCES orders (id)
);

-- The creator asks for more time; the due date moves only when the brand accepts.
CREATE TABLE order_extensions (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id     BIGINT       NOT NULL,
  extra_days   INT          NOT NULL,
  reason       VARCHAR(500) NOT NULL,
  status       VARCHAR(10)  NOT NULL,
  requested_at DATETIME(6)  NOT NULL,
  decided_at   DATETIME(6),
  new_due_at   DATETIME(6)  NOT NULL,
  CONSTRAINT fk_order_extensions_order FOREIGN KEY (order_id) REFERENCES orders (id)
);
CREATE INDEX ix_order_extensions_order ON order_extensions (order_id, id);

-- Post results entered by the creator on a delivered post link.
ALTER TABLE delivery_items ADD COLUMN views BIGINT;
ALTER TABLE delivery_items ADD COLUMN likes BIGINT;
ALTER TABLE delivery_items ADD COLUMN comments BIGINT;
ALTER TABLE delivery_items ADD COLUMN shares BIGINT;
ALTER TABLE delivery_items ADD COLUMN reach BIGINT;
ALTER TABLE delivery_items ADD COLUMN metrics_recorded_at DATETIME(6);
