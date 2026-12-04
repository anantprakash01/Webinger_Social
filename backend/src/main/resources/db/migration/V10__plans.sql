-- Brand plans and subscriptions (FR-66, v3.2). The brand's current plan stays on brand_profiles.plan (fees, limits).
CREATE TABLE subscriptions (
  id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
  brand_user_id        BIGINT       NOT NULL,
  plan                 VARCHAR(10)  NOT NULL,
  cycle                VARCHAR(10)  NOT NULL,
  period_start         DATETIME(6)  NOT NULL,
  period_end           DATETIME(6)  NOT NULL,
  cancel_at_period_end BOOLEAN      NOT NULL,
  next_plan            VARCHAR(10),
  next_cycle           VARCHAR(10),
  method_label         VARCHAR(120) NOT NULL,
  created_at           DATETIME(6)  NOT NULL,
  updated_at           DATETIME(6)  NOT NULL,
  CONSTRAINT uq_subscriptions_brand UNIQUE (brand_user_id),
  CONSTRAINT fk_subscriptions_brand FOREIGN KEY (brand_user_id) REFERENCES users (id)
);
CREATE INDEX ix_subscriptions_period_end ON subscriptions (period_end);

-- One row per charge (new, upgrade, renewal); the ledger reference is sub_<public_id>.
CREATE TABLE subscription_invoices (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id     VARCHAR(40)  NOT NULL,
  number        VARCHAR(40)  NOT NULL,
  brand_user_id BIGINT       NOT NULL,
  plan          VARCHAR(10)  NOT NULL,
  cycle         VARCHAR(10)  NOT NULL,
  period_start  DATETIME(6)  NOT NULL,
  period_end    DATETIME(6)  NOT NULL,
  price_cents   BIGINT       NOT NULL,
  gst_cents     BIGINT       NOT NULL,
  intra_state   BOOLEAN      NOT NULL,
  method_label  VARCHAR(120) NOT NULL,
  kind          VARCHAR(10)  NOT NULL,
  created_at    DATETIME(6)  NOT NULL,
  CONSTRAINT uq_subscription_invoices_public_id UNIQUE (public_id),
  CONSTRAINT uq_subscription_invoices_number UNIQUE (number),
  CONSTRAINT fk_subscription_invoices_brand FOREIGN KEY (brand_user_id) REFERENCES users (id)
);
CREATE INDEX ix_subscription_invoices_brand ON subscription_invoices (brand_user_id, created_at);
