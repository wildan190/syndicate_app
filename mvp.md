# Syndic Messenger — Phase 1 Event-Driven Blueprint (`blueprint.md`)

## 1. Project Overview & Scope
**Syndic Messenger** (`Syndic`) adalah aplikasi *exclusive private messenger* berkonsep nostalgia BBM modern (**PIN**, **`PING!!!`**, *circle* terbatas max 30, *feed* privat, gengsi & status).

- **Workspace:** `syndicate_app`
- **Backend App:** `syndic_core` (Elixir + Phoenix `--no-html --no-assets`)
- **Phase 1 Deliverables:**
  1. Register & unique 8-char PIN provisioning
  2. Authenticate (Token + Device ID)
  3. Profile (display name, bio status, avatar, presence)
  4. PIN networking (lookup PIN, request/accept contact)
  5. Chat (1-on-1 & Group **max 30**, *ephemeral store-and-forward*, `PING!!!`, ACK)
  6. Private Feed (status/moment khusus kontak `accepted`)

---

## 2. Event-Driven Architecture (EDA) Overview

Semua mutasi state penting di **Syndic Messenger** dimodelkan sebagai **Domain Events** yang immutable. Di Phase 1, kita memakai **Transactional Outbox + BEAM Event Bus (`Phoenix.PubSub` + GenStage/Broadway/Oban)**—bukan RabbitMQ/Kafka/MongoDB—agar konsisten, *at-least-once*, dan mudah di-*scale* ke multi-node.

### 2.1 End-to-End Event Flow (Command -> Outbox -> Bus -> Consumers)
1. **Command / Ingress:** REST Controller atau Phoenix Channel menerima perintah (`RegisterUser`, `SendMessage`, `DispatchPing`, `PublishFeed`).
2. **Atomic Write + Outbox:** Dalam satu transaksi PostgreSQL (`Ecto.Multi`), domain state diperbarui **dan** event ditulis ke tabel `outbox_events` (status: `pending`).
3. **Outbox Relay (Poller / Notify):** Worker membaca `outbox_events` yang belum terbit, men-dispatch ke **Internal Event Bus** (`SyndicCore.Events.Bus` via `Phoenix.PubSub` + `Registry`), lalu menandai `published_at`.
4. **Event Consumers (Decoupled Side Effects):**
   - **Realtime Fan-out Consumer:** Push ke `CircleChannel` / `PresenceChannel` (WebSocket).
   - **Feed Projection Consumer:** Update/invalidate read-model feed untuk kontak `accepted`.
   - **PING!!! Priority Consumer:** Trigger *fast-path* broadcast + hook Push Notification (FCM/APNs).
   - **Retention / Ephemeral Consumer:** Jadwalkan *cleanup* pesan setelah `delivered_at` / `expires_at` lewat `Oban`.
   - **Audit / Security Consumer:** Catat event sensitif (`auth.login_failed`, `pin.lookup`, `circle.member_added`) tanpa memblokir *hot path*.

### 2.2 Topology Diagram (Logical)
```text
[Kotlin / Swift / API Client]
        |                     \
   REST (Commands)        WebSocket (Channels)
        v                      v
+-----------------------------------------------+
|          SyndicCore.Web (Phoenix)             |
+-----------------------------------------------+
        |                      ^
        v                      | (Realtime Fan-out)
+-----------------------------------------------+
| Application / Command Handlers (Ecto.Multi)   |
+-----------------------------------------------+
   |         |                           ^
   | State   | Outbox Event              |
   v         v                           |
[PostgreSQL 16]              +--------------------+
  - domain tables            | Outbox Relay       |
  - outbox_events            | (Oban / GenServer) |
  - processed_events         +--------------------+
  - feed_projections                   |
                                       v
                         +---------------------------+
                         | Event Bus (PubSub/BEAM)   |
                         +---------------------------+
                          /         |          \
                         v          v           v
              [Chat/PING Fanout] [Feed Proj] [Retention/DLQ]