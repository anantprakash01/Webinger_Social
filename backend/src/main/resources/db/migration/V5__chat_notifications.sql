-- Chat and notifications (Phase 1, Weeks 12–15, module 3): FR-50 – FR-53, v3.0 pre-booking inquiries.
-- Mirrors the mock's handlers/chat.ts, notify.ts and deliver.ts.

-- One conversation per order (FR-50), or a pre-booking inquiry (v3.0: order_id null). Both sides are stored for both kinds.
CREATE TABLE conversations (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id       VARCHAR(26) NOT NULL,
  order_id        BIGINT,
  brand_user_id   BIGINT      NOT NULL,
  creator_user_id BIGINT      NOT NULL,
  created_at      DATETIME(6) NOT NULL,
  CONSTRAINT uq_conversations_public_id UNIQUE (public_id),
  CONSTRAINT uq_conversations_order UNIQUE (order_id),
  CONSTRAINT fk_conversations_order FOREIGN KEY (order_id) REFERENCES orders (id),
  CONSTRAINT fk_conversations_brand FOREIGN KEY (brand_user_id) REFERENCES users (id),
  CONSTRAINT fk_conversations_creator FOREIGN KEY (creator_user_id) REFERENCES users (id)
);
CREATE INDEX ix_conversations_brand ON conversations (brand_user_id, created_at);
CREATE INDEX ix_conversations_creator ON conversations (creator_user_id, created_at);

-- Messages are stored already masked (FR-51) while contact details are hidden.
CREATE TABLE messages (
  id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id             VARCHAR(26)   NOT NULL,
  conversation_id       BIGINT        NOT NULL,
  sender_user_id        BIGINT        NOT NULL,
  body                  VARCHAR(2000) NOT NULL,
  masked                BOOLEAN       NOT NULL,
  attachment_url        VARCHAR(2048),
  attachment_name       VARCHAR(200),
  attachment_type       VARCHAR(40),
  attachment_size_bytes BIGINT,
  created_at            DATETIME(6)   NOT NULL,
  read_at               DATETIME(6),
  CONSTRAINT uq_messages_public_id UNIQUE (public_id),
  CONSTRAINT fk_messages_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id),
  CONSTRAINT fk_messages_sender FOREIGN KEY (sender_user_id) REFERENCES users (id)
);
CREATE INDEX ix_messages_conversation ON messages (conversation_id, id);

-- In-app notifications (FR-52).
CREATE TABLE notifications (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  public_id  VARCHAR(26)  NOT NULL,
  user_id    BIGINT       NOT NULL,
  type       VARCHAR(30)  NOT NULL,
  title      VARCHAR(200) NOT NULL,
  body       VARCHAR(1000) NOT NULL,
  link       VARCHAR(300),
  read_at    DATETIME(6),
  created_at DATETIME(6)  NOT NULL,
  CONSTRAINT uq_notifications_public_id UNIQUE (public_id),
  CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id)
);
CREATE INDEX ix_notifications_user ON notifications (user_id, created_at);

-- FR-53 preferences: a phone number and, per category, email / SMS / WhatsApp. No row = the defaults.
CREATE TABLE notification_prefs (
  user_id BIGINT      NOT NULL PRIMARY KEY,
  phone   VARCHAR(16),
  CONSTRAINT fk_notification_prefs_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE notification_pref_channels (
  user_id  BIGINT      NOT NULL,
  category VARCHAR(16) NOT NULL,
  email    BOOLEAN     NOT NULL,
  sms      BOOLEAN     NOT NULL,
  whatsapp BOOLEAN     NOT NULL,
  CONSTRAINT pk_notification_pref_channels PRIMARY KEY (user_id, category),
  CONSTRAINT fk_notification_pref_channels_prefs FOREIGN KEY (user_id) REFERENCES notification_prefs (user_id)
);
