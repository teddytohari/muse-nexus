# MUSE NEXUS — Database & Data Model

**Versi:** 1.0 (Stage 2 Draft)  
**Mesin Penyimpanan:** Room (SQLite) untuk data relasional durable + Jetpack DataStore untuk preferensi ringan non-secret + Android Keystore Vault untuk API key.

---

## 1. Prinsip Desain Data

1. **Zero secrets di SQLite & DataStore:** Tabel `provider_configs` hanya menyimpan `credentialRef` (ID alias menuju `SecretVault`), **bukan** plaintext atau ciphertext API key langsung.
2. **Persistensi jujur (Honest State):** Tidak ada kolom yang mengklaim biaya/kuota "eksak" tanpa kolom sumber (`usageSource`).
3. **Durable Execution:** Setiap run (`chat`, `broadcast`, `task_chain`) mencatat status di DB sebelum/selama/sesudah panggilan jaringan sehingga aman terhadap *process death*.
4. **Snapshot immutability pada Run:** Saat `TaskChainRun` dimulai, snapshot prompt dan parameter langkah disimpan agar pengeditan template tidak mengubah sejarah eksekusi.
5. **Tanpa destructive migration:** `fallbackToDestructiveMigration()` **dilarang** di release build. Seluruh perubahan skema wajib memiliki file migrasi + test migrasi Room.

---

## 2. Diagram Relasi Entitas (ER Diagram)

```mermaid
erDiagram
    PROVIDER_CONFIG ||--o{ AGENT_PROFILE : configures
    PROVIDER_CONFIG ||--o{ EXECUTION_RUN : executes
    AGENT_PROFILE ||--o{ CONVERSATION : owns
    CONVERSATION ||--o{ MESSAGE : contains
    BROADCAST_RUN ||--o{ BROADCAST_ITEM : fans_out
    AGENT_PROFILE ||--o{ BROADCAST_ITEM : targets
    TASK_CHAIN_TEMPLATE ||--o{ TASK_CHAIN_STEP_DEF : defines
    TASK_CHAIN_TEMPLATE ||--o{ TASK_CHAIN_RUN : instantiates
    TASK_CHAIN_RUN ||--o{ TASK_CHAIN_STEP_RUN : tracks
    EXECUTION_RUN ||--o{ EXECUTION_EVENT : logs

    PROVIDER_CONFIG {
        string id PK
        string displayName
        string adapterType
        string baseUrl
        string credentialRef
        boolean allowCleartextLocal
        string status
        string capabilitiesJson
        string cachedModelsJson
        long updatedAtEpochMs
    }
    AGENT_PROFILE {
        string id PK
        string name
        string roleDescription
        string providerId FK
        string modelId
        string systemPrompt
        double temperature
        int maxOutputTokens
        boolean isArchived
        long updatedAtEpochMs
    }
    CONVERSATION {
        string id PK
        string title
        string agentId FK
        long createdAtEpochMs
        long updatedAtEpochMs
    }
    MESSAGE {
        string id PK
        string conversationId FK
        string role
        string content
        string status
        string executionRunId FK
        long createdAtEpochMs
    }
    BROADCAST_RUN {
        string id PK
        string prompt
        string status
        int maxConcurrency
        long createdAtEpochMs
        long completedAtEpochMs
    }
    BROADCAST_ITEM {
        string id PK
        string broadcastRunId FK
        string agentId FK
        string executionRunId FK
        string status
        string outputText
        string errorCode
        int sortOrder
    }
    TASK_CHAIN_TEMPLATE {
        string id PK
        string name
        string description
        int maxHandoffChars
        long updatedAtEpochMs
    }
    TASK_CHAIN_STEP_DEF {
        string id PK
        string templateId FK
        int stepOrder
        string agentId FK
        string instructionTemplate
    }
    TASK_CHAIN_RUN {
        string id PK
        string templateId FK
        string templateNameSnapshot
        string initialInput
        string status
        int currentStepIndex
        int maxHandoffCharsSnapshot
        long createdAtEpochMs
        long completedAtEpochMs
    }
    TASK_CHAIN_STEP_RUN {
        string id PK
        string chainRunId FK
        int stepOrder
        string agentIdSnapshot
        string agentNameSnapshot
        string providerIdSnapshot
        string modelIdSnapshot
        string instructionSnapshot
        string inputPayload
        string outputText
        boolean wasTruncated
        string truncationAckByUser
        string status
        string executionRunId FK
    }
    EXECUTION_RUN {
        string id PK
        string kind
        string providerId FK
        string modelId
        string idempotencyKey UK
        string status
        long latencyMs
        int inputTokens
        int outputTokens
        string usageSource
        string errorCategory
        string errorCode
        string sanitizedErrorMessage
        long startedAtEpochMs
        long endedAtEpochMs
    }
    EXECUTION_EVENT {
        long id PK
        string executionRunId FK
        string eventType
        string detailSanitized
        long timestampEpochMs
    }
    PROMPT_PRESET {
        string id PK
        string title
        string category
        string bodyTemplate
        long updatedAtEpochMs
    }
```

---

## 3. State Machine & Semantik Idempotency

### A. `ExecutionRunStatus` (Digunakan Chat, Broadcast Item, & Chain Step)

```mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> RUNNING : acquired scheduler slot
    QUEUED --> CANCELED : user canceled before start
    RUNNING --> STREAMING : first chunk received
    RUNNING --> SUCCEEDED : non-stream response complete
    RUNNING --> FAILED : error (network/auth/429/5xx)
    RUNNING --> CANCELED : user pressed Stop
    RUNNING --> INTERRUPTED : process death recovery
    STREAMING --> SUCCEEDED : stream done event
    STREAMING --> FAILED : stream error mid-flight
    STREAMING --> CANCELED : user stopped (partial kept)
    STREAMING --> INTERRUPTED : process death (partial kept)
    FAILED --> [*]
    CANCELED --> [*]
    INTERRUPTED --> [*]
    SUCCEEDED --> [*]
```

- **Aturan Idempotency:** Setiap permintaan eksekusi menghasilkan UUID `idempotencyKey`. Retry manual oleh pengguna selalu membuat `ExecutionRun` baru (dengan tautan ke run lama jika diperlukan) sehingga riwayat tidak pernah tertimpa dan tidak ada auto-retry duplikat setelah `INTERRUPTED`.
- **Aturan Pemulihan Restart (`StartupRecoveryCoordinator`):** Saat app dibuka kembali, query mencari baris dengan `status IN ('RUNNING', 'STREAMING')` dan mengubahnya ke `INTERRUPTED` dengan catatan `"Proses berhenti sebelum respons selesai."`.

### B. `TaskChainRunStatus`
- `PENDING` → `RUNNING`
- `RUNNING` → `AWAITING_TRUNCATION_APPROVAL` (jika `inputPayload.length > maxHandoffCharsSnapshot`)
- `AWAITING_TRUNCATION_APPROVAL` → `RUNNING` (hanya setelah pengguna menekan **Lanjutkan dengan Truncation** atau **Batal**)
- `RUNNING` → `FAILED` (step gagal; step berikutnya tetap `BLOCKED`)
- `RUNNING` → `PAUSED` / `CANCELED` / `INTERRUPTED`
- `RUNNING` → `COMPLETED` (seluruh step `SUCCEEDED`)

---

## 4. Enum Penting & Nullability Jujur

- `UsageSource`:
  - `REPORTED_BY_PROVIDER` — nilai `inputTokens` / `outputTokens` benar-benar dikirim oleh respons provider.
  - `UNAVAILABLE` — provider tidak mengembalikan token usage (kolom token = `NULL`, UI menampilkan `N/A`).
- `MessageStatus`: `LOCAL_USER`, `PENDING`, `STREAMING`, `COMPLETE`, `PARTIAL_CANCELED`, `PARTIAL_INTERRUPTED`, `FAILED`.
- `ProviderStatus`: `VERIFIED`, `CUSTOM_UNVERIFIED`, `AUTH_INVALID`, `DEGRADED`, `DISABLED`.

---

## 5. Indeks & Batas Pertumbuhan Database (RAM 6 GB)

- Indeks wajib:
  - `messages(conversationId, createdAtEpochMs)`
  - `broadcast_items(broadcastRunId, sortOrder)`
  - `task_chain_step_runs(chainRunId, stepOrder)`
  - `execution_runs(status)` (untuk pemulihan restart cepat)
  - `execution_runs(startedAtEpochMs)` (untuk analitik lokal 7/30 hari)
  - `execution_events(executionRunId, timestampEpochMs)`
- **Retention & Cleanup:** Pengguna dapat menghapus percakapan, run lama, dan membersihkan event log debug (`> 30 hari`) melalui layar Settings agar ukuran SQLite tetap ramping.

---

## 6. Format Export / Import Pengaturan (Non-Secret)

```json
{
  "schemaVersion": 1,
  "exportedAt": "2026-12-25T00:00:00Z",
  "app": "muse-nexus",
  "excluded": ["apiKeys", "credentials", "tokens", "sessions", "conversations"],
  "providers": [
    {
      "id": "prov_openai_default",
      "displayName": "OpenAI Official",
      "adapterType": "OPENAI",
      "baseUrl": "https://api.openai.com/v1",
      "allowCleartextLocal": false
    }
  ],
  "agents": [],
  "presets": [],
  "taskChainTemplates": []
}
```

### Aturan Validasi Import
1. Tolak file jika `schemaVersion` lebih tinggi dari versi yang didukung app atau JSON tidak valid.
2. Tolak/abaikan serta beri peringatan bila file mengandung field mencurigakan seperti `apiKey`, `secret`, `token`, `cookie`, atau `password`.
3. Lakukan import di dalam transaksi DB atomik (*all-or-nothing*) setelah pratinjau ringkasan ditampilkan ke pengguna (jumlah provider/agent/preset yang akan ditambahkan/diperbarui).
4. Setelah import provider, `credentialRef` tetap kosong (`needsApiKey = true`) hingga pengguna memasukkan key sendiri di `SecretVault`.

---

## 7. DataStore Preferences (Non-Secret)

Kunci ringan pada `DataStore`:
- `default_max_concurrency` (`Int`, default `2`, range `1..3`)
- `preferred_theme` (`SYSTEM` / `LIGHT` / `DARK`)
- `preferred_locale` (`ID` / `EN` / `SYSTEM`)
- `redact_debug_logs` (`Boolean`, terkunci `true` di release build)
- `default_max_handoff_chars` (`Int`, default `16000`)
- `has_completed_onboarding` (`Boolean`, default `false`)
