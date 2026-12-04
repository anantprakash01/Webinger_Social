# Chat and notifications in the backend (Phase 1, Weeks 12–15, module 3)

> Builds on `payouts`, which builds on `orders-payments`. Merge those PRs first.

## What changes
- **Database (Flyway V5):** conversations, messages, notifications, and notification preferences (a phone number plus, per category, email, SMS and WhatsApp).
- **Chat (FR-50, FR-51), matching the mock:**
  - Every order gets a conversation when it is placed. `GET /orders/{id}` now returns the conversation's id.
  - `GET /conversations`: newest activity first, with unread counts and the other side's name and picture.
  - `GET` and `POST /conversations/{id}/messages`: `after` returns only newer messages. A message is text, an image or PDF attachment, or both.
  - `POST /conversations/{id}/read` marks the other side's messages as read; the sender sees when.
  - Emails and phone numbers are hidden before a message is stored, until the order is completed. Inquiries always hide them. The rules are the same as the frontend's `maskContacts`.
  - Admins can read conversations but not post in them.
- **Message before booking (v3.0):**
  - `POST /conversations/inquiries`: one conversation per brand and creator, brands only, verified email needed. The creator is notified.
  - `GET /conversations/inquiries/allowance`: new inquiries per 30 days depend on the plan (Free 5, Pro 50, Premium unlimited); over the limit the answer is 429 `INQUIRY_LIMIT`.
  - A creator's profile now shows the brand's existing inquiry (`myInquiryId`).
- **Notifications (FR-52, FR-53):**
  - Sent for every order change, worded as in the mock's `notify.ts`: to whoever didn't cause the change, and to both sides for expiry and auto-approval.
  - Also sent for new inquiries, profile approval or rejection, and payouts.
  - `GET /notifications` (page, unread only) and `POST /notifications/read` (some ids, or all).
  - `GET` and `PUT /me/notification-preferences`: an Indian mobile number is needed for SMS or WhatsApp, and categories left out are switched off. Emails, SMS and WhatsApp messages go to the outbox (the demo inbox).
- **Real time:**
  - STOMP over WebSocket at `/api/v1/ws`. The sign-in token is checked when the client connects.
  - New messages arrive on `/user/queue/messages` and notifications on `/user/queue/notifications`. Each user receives only their own, and only after the change has been saved.
  - **Frontend:** the Vite dev proxy now forwards `/ws` to `/api/v1/ws`. This is the only frontend change.
- **Demo:** a short chat on one of Leo's active orders, including a masked phone number and unread messages.

## Checks
- `./mvnw test`: **211 tests pass** (16 new).
  - Ported from the mock's `engagement.test.ts` (chat and notifications), `inquiries.test.ts` and `retention.test.ts` (preferences).
  - Plus cases for attachments, admins being read-only, notifications to both sides on expiry, vetting and payout notifications, and the masking rules.
  - An end-to-end test on a real port: a STOMP client connects like the frontend, receives a message sent over REST (already masked) and a notification, and a connection with a bad token is refused.
- **Live check** on the running app: unread counts, demo notifications, and a masked inquiry over HTTP.

## Not yet
- Notifications for drafts, shipping and deadline extensions, and for the dispute steps, come with those modules.
- A Redis relay for STOMP, needed before running more than one instance.
- An SMS and WhatsApp provider with DLT template registration (CLAUDE.md §16). Until then those messages only reach the outbox.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
