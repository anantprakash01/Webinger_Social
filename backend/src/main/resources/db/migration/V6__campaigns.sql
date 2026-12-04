-- Campaigns (Phase 1, Weeks 12–15, module 4): FR-40 – FR-43, plus creators' reviews of brands (v2.5).
-- Mirrors the mock's handlers/campaigns.ts and the invite and brand-review parts of handlers/retention.ts.

CREATE TABLE campaigns (
  id                       BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id                VARCHAR(26)   NOT NULL,
  brand_user_id            BIGINT        NOT NULL,
  title                    VARCHAR(100)  NOT NULL,
  brief                    VARCHAR(4000) NOT NULL,
  budget_per_creator_cents BIGINT        NOT NULL,
  -- Last day to apply (inclusive).
  deadline                 DATE          NOT NULL,
  status                   VARCHAR(10)   NOT NULL,
  created_at               DATETIME(6)   NOT NULL,
  closed_at                DATETIME(6),
  CONSTRAINT uq_campaigns_public_id UNIQUE (public_id),
  CONSTRAINT fk_campaigns_brand FOREIGN KEY (brand_user_id) REFERENCES users (id)
);
CREATE INDEX ix_campaigns_brand ON campaigns (brand_user_id, created_at);
CREATE INDEX ix_campaigns_open ON campaigns (status, deadline);

CREATE TABLE campaign_platforms (
  campaign_id BIGINT      NOT NULL,
  idx         INT         NOT NULL,
  platform    VARCHAR(12) NOT NULL,
  CONSTRAINT pk_campaign_platforms PRIMARY KEY (campaign_id, idx),
  CONSTRAINT fk_campaign_platforms_campaign FOREIGN KEY (campaign_id) REFERENCES campaigns (id)
);

CREATE TABLE campaign_niches (
  campaign_id BIGINT      NOT NULL,
  idx         INT         NOT NULL,
  niche       VARCHAR(20) NOT NULL,
  CONSTRAINT pk_campaign_niches PRIMARY KEY (campaign_id, idx),
  CONSTRAINT fk_campaign_niches_campaign FOREIGN KEY (campaign_id) REFERENCES campaigns (id)
);

CREATE TABLE campaign_deliverables (
  campaign_id BIGINT       NOT NULL,
  idx         INT          NOT NULL,
  deliverable VARCHAR(120) NOT NULL,
  CONSTRAINT pk_campaign_deliverables PRIMARY KEY (campaign_id, idx),
  CONSTRAINT fk_campaign_deliverables_campaign FOREIGN KEY (campaign_id) REFERENCES campaigns (id)
);

-- FR-41: one application per creator per campaign; a withdrawn one is re-used when they apply again.
CREATE TABLE campaign_applications (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id       VARCHAR(26)   NOT NULL,
  campaign_id     BIGINT        NOT NULL,
  creator_user_id BIGINT        NOT NULL,
  pitch           VARCHAR(1000) NOT NULL,
  price_cents     BIGINT        NOT NULL,
  delivery_days   INT           NOT NULL,
  status          VARCHAR(10)   NOT NULL,
  order_public_id VARCHAR(26),
  created_at      DATETIME(6)   NOT NULL,
  decided_at      DATETIME(6),
  CONSTRAINT uq_campaign_applications_public_id UNIQUE (public_id),
  CONSTRAINT uq_campaign_applications_creator UNIQUE (campaign_id, creator_user_id),
  CONSTRAINT fk_campaign_applications_campaign FOREIGN KEY (campaign_id) REFERENCES campaigns (id),
  CONSTRAINT fk_campaign_applications_creator FOREIGN KEY (creator_user_id) REFERENCES users (id)
);
CREATE INDEX ix_campaign_applications_creator ON campaign_applications (creator_user_id, status);

-- FR-43: a brand invites a creator to apply; once per campaign.
CREATE TABLE campaign_invites (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id       VARCHAR(26) NOT NULL,
  campaign_id     BIGINT      NOT NULL,
  creator_user_id BIGINT      NOT NULL,
  message         VARCHAR(500),
  status          VARCHAR(10) NOT NULL,
  created_at      DATETIME(6) NOT NULL,
  CONSTRAINT uq_campaign_invites_public_id UNIQUE (public_id),
  CONSTRAINT uq_campaign_invites_creator UNIQUE (campaign_id, creator_user_id),
  CONSTRAINT fk_campaign_invites_campaign FOREIGN KEY (campaign_id) REFERENCES campaigns (id),
  CONSTRAINT fk_campaign_invites_creator FOREIGN KEY (creator_user_id) REFERENCES users (id)
);

-- v2.5: the creator rates the brand once per completed order.
CREATE TABLE brand_reviews (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id       VARCHAR(26)   NOT NULL,
  order_id        BIGINT        NOT NULL,
  brand_user_id   BIGINT        NOT NULL,
  creator_user_id BIGINT        NOT NULL,
  rating          INT           NOT NULL,
  comment         VARCHAR(1000),
  created_at      DATETIME(6)   NOT NULL,
  CONSTRAINT uq_brand_reviews_public_id UNIQUE (public_id),
  CONSTRAINT uq_brand_reviews_order UNIQUE (order_id),
  CONSTRAINT fk_brand_reviews_order FOREIGN KEY (order_id) REFERENCES orders (id)
);
CREATE INDEX ix_brand_reviews_brand ON brand_reviews (brand_user_id);
