-- Promo codes and referral credits (v3.3). Both are platform-funded discounts: the order keeps its full total,
-- fees and creator payout; the brand pays total - discount and the PROMOTIONS ledger account funds the rest.
ALTER TABLE users ADD COLUMN referral_code VARCHAR(20);
ALTER TABLE users ADD COLUMN referred_by BIGINT;
ALTER TABLE users ADD COLUMN referral_rewarded_at DATETIME(6);
ALTER TABLE users ADD CONSTRAINT uq_users_referral_code UNIQUE (referral_code);
CREATE INDEX ix_users_referred_by ON users (referred_by);

CREATE TABLE promo_codes (
  id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id          VARCHAR(40)  NOT NULL,
  code               VARCHAR(20)  NOT NULL,
  description        VARCHAR(120) NOT NULL,
  kind               VARCHAR(10)  NOT NULL,
  percent_bps        INT,
  flat_cents         BIGINT,
  max_discount_cents BIGINT,
  min_order_cents    BIGINT,
  first_order_only   BOOLEAN      NOT NULL,
  max_redemptions    INT,
  valid_until        DATE,
  active             BOOLEAN      NOT NULL,
  created_by         BIGINT,
  created_at         DATETIME(6)  NOT NULL,
  CONSTRAINT uq_promo_codes_public_id UNIQUE (public_id),
  CONSTRAINT uq_promo_codes_code UNIQUE (code)
);

-- APPLIED while the order stands; RELEASED when it closes unaccepted or is fully refunded (the code can be used again).
CREATE TABLE promo_redemptions (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  code_id        BIGINT      NOT NULL,
  brand_user_id  BIGINT      NOT NULL,
  order_id       BIGINT      NOT NULL,
  discount_cents BIGINT      NOT NULL,
  status         VARCHAR(10) NOT NULL,
  created_at     DATETIME(6) NOT NULL,
  CONSTRAINT fk_promo_redemptions_code FOREIGN KEY (code_id) REFERENCES promo_codes (id),
  CONSTRAINT fk_promo_redemptions_order FOREIGN KEY (order_id) REFERENCES orders (id)
);
CREATE INDEX ix_promo_redemptions_code ON promo_redemptions (code_id, status);
CREATE INDEX ix_promo_redemptions_order ON promo_redemptions (order_id);

-- Brand credit as an append-only list of changes; the balance is the sum. Credits cannot be bought or withdrawn.
CREATE TABLE credits (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id   VARCHAR(26)  NOT NULL,
  user_id     BIGINT       NOT NULL,
  delta_cents BIGINT       NOT NULL,
  reason      VARCHAR(20)  NOT NULL,
  note        VARCHAR(200) NOT NULL,
  order_ref   VARCHAR(26),
  created_at  DATETIME(6)  NOT NULL,
  CONSTRAINT uq_credits_public_id UNIQUE (public_id),
  CONSTRAINT fk_credits_user FOREIGN KEY (user_id) REFERENCES users (id)
);
CREATE INDEX ix_credits_user ON credits (user_id, created_at);
CREATE INDEX ix_credits_order ON credits (order_ref);
