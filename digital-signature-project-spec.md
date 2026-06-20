# Đặc Tả Dự Án: Ứng Dụng Chữ Ký Số (Digital Signature System)

---

## 1. Tổng Quan Dự Án

### 1.1. Mục Tiêu

- Làm quen với tech stack hiện đại trong môi trường microservices.
- Hiểu và triển khai ứng dụng chữ ký số trong thực tế.
- Xây dựng hệ thống xử lý bất đồng bộ, có khả năng mở rộng (scalable).

### 1.2. Yêu Cầu Chức Năng

| Hạng mục | Chi tiết |
|---|---|
| **Input** | File PDF cần ký |
| **Output** | File PDF đã gắn chữ ký số hợp lệ theo chuẩn PAdES / PKCS#7 |
| **Lưu trữ** | File đã ký được lưu trên MinIO Object Storage |
| **Logging** | Toàn bộ log tập trung trên ELK Stack |
| **Kiến trúc** | Tối thiểu 2 microservice giao tiếp qua RabbitMQ, có API Gateway |

### 1.3. Tech Stack

| Thành phần | Công nghệ |
|---|---|
| Frontend | ReactJS |
| API Gateway | Spring Cloud Gateway |
| API Service | Java Spring Boot (Web API) |
| Core Service | Java Spring Boot (Worker) |
| Message Broker | RabbitMQ |
| Database | MongoDB |
| Distributed Cache | Redis |
| Object Storage | MinIO |
| Central Logging | ELK Stack (Elasticsearch + Logstash + Kibana) |
| PDF Signing Library | iText 7 |

---

## 2. Kiến Trúc Hệ Thống

### 2.1. Sơ Đồ Tổng Thể

```
[ReactJS Frontend]
        |
        v
[API Gateway - Spring Cloud Gateway]
        |
        v
[API Service - Spring Boot]
    |         |
    |         v
    |     [MongoDB] — lưu metadata, trạng thái, certificate
    |         |
    |         v
    |      [Redis] — cache thông tin user/certificate
    |
    v
[RabbitMQ Message Broker] — hàng đợi yêu cầu ký số
        |
        v
[Core Service - Worker]
    |         |
    |         v
    |     [MongoDB] — cập nhật trạng thái xử lý
    |
    v
[MinIO Object Storage] — lưu file PDF gốc & PDF đã ký
        |
        v
[ELK Stack] — thu thập log từ tất cả các service
```

### 2.2. Các Microservice

#### 2.2.1. API Gateway
- Là điểm vào duy nhất (single entry point) của hệ thống.
- Định tuyến (routing) request đến API Service.
- Có thể tích hợp rate limiting, authentication filter.

#### 2.2.2. API Service
- Tiếp nhận request từ Frontend qua API Gateway.
- Xử lý đăng ký tài khoản, sinh cặp khóa bất đối xứng.
- Tiếp nhận yêu cầu ký số, mã hóa PIN, đẩy message vào RabbitMQ.
- Trả về `TraceID` ngay lập tức cho người dùng (non-blocking).
- Cung cấp endpoint kiểm tra trạng thái xử lý theo `TraceID`.

#### 2.2.3. Core Service (Worker)
- Chạy ngầm, lắng nghe và consume message từ RabbitMQ.
- Thực hiện toàn bộ logic ký số: giải mã PIN → khôi phục Private Key → ký PDF → upload MinIO.
- Cập nhật trạng thái xử lý vào MongoDB.
- Xóa sạch Private Key khỏi RAM sau khi hoàn tất (Zeroization).

---

## 3. Cơ Chế Xử Lý Bất Đồng Bộ (Async via RabbitMQ)

### 3.1. Vấn Đề Giải Quyết

Ký số lô (nhiều file cùng lúc) là tác vụ cực kỳ tốn tài nguyên (CPU, RAM). Nếu xử lý đồng bộ, hệ thống sẽ bị thắt cổ chai (bottleneck), dễ bị quá tải.

### 3.2. Giải Pháp

Sử dụng **RabbitMQ** làm bộ đệm (Message Broker) để **tách rời (decouple)** tầng tiếp nhận (API Service) và tầng xử lý (Core Service):

1. **API Service** tiếp nhận request → mã hóa PIN → đẩy message vào hàng đợi → **trả ngay `TraceID`** cho người dùng.
2. **Core Service** tiêu thụ message từ hàng đợi → xử lý tuần tự → đảm bảo hệ thống không bị quá tải.
3. Người dùng dùng `TraceID` để polling trạng thái kết quả.

### 3.3. Cấu Trúc Message trong RabbitMQ

```json
{
  "traceId": "uuid-v4",
  "userId": "user_mongo_id",
  "documentIds": ["doc_id_1", "doc_id_2"],
  "encryptedPin": "base64_rsa_encrypted_pin",
  "requestedAt": "ISO-8601-timestamp"
}
```

---

## 4. Cơ Chế Mã Hóa và Quản Lý Khóa (Key Management)

### 4.1. Khởi Tạo Khi Đăng Ký

Khi người dùng đăng ký tài khoản, hệ thống tự động thực hiện:

1. Sinh cặp khóa bất đối xứng: **Private Key** + **Public Key** (RSA hoặc EC).
2. Sinh mã **PIN 6 chữ số** dùng để xác thực mỗi lần ký.
3. Xử lý bảo vệ Private Key trước khi lưu (xem mục 4.3).

### 4.2. Lưu Trữ Public Key

- Lưu công khai trong MongoDB (collection `certificates`).
- Định dạng: chuỗi **Base64** theo chuẩn **X.509 SubjectPublicKeyInfo**.

### 4.3. Bảo Vệ Private Key (Data-at-rest Encryption)

Private Key tuyệt đối **không được lưu dạng plaintext**. Quy trình bảo vệ:

```
PIN (người dùng nhập)
        +
Salt (chuỗi ngẫu nhiên được sinh ra)
        |
        v
   PBKDF2 (100.000 vòng lặp)
        |
        v
   Secret Key (AES-256)
        |
        v
   AES-256 Encrypt(Private Key gốc)
        |
        v
   encryptedPrivateKey → lưu vào MongoDB
   Salt → lưu vào MongoDB (cùng document với user)
```

> **Nguyên tắc bảo mật:**
> - Chuỗi Private Key thô (plaintext) bị xóa khỏi RAM ngay sau khi mã hóa xong.
> - Hệ thống không bao giờ lưu plaintext Private Key lên disk hoặc database.

### 4.4. Schema MongoDB — Collection `certificates`

```json
{
  "_id": "ObjectId",
  "userId": "ObjectId (ref: users)",
  "publicKey": "base64_x509_public_key",
  "encryptedPrivateKey": "base64_aes256_encrypted",
  "salt": "base64_random_salt",
  "algorithm": "RSA-2048 | EC-256",
  "createdAt": "ISODate",
  "status": "ACTIVE | REVOKED"
}
```

### 4.5. Bảo Vệ PIN Khi Truyền Qua RabbitMQ

PIN không được truyền plaintext qua hàng đợi. Quy trình:

1. **API Service** dùng **Public Key của Core Service** để mã hóa PIN (RSA-OAEP).
2. Message chứa `encryptedPin` được đẩy vào RabbitMQ.
3. **Core Service** dùng **Private Key của chính nó** để giải mã, thu lại PIN plaintext trong bộ nhớ cục bộ an toàn.

---

## 5. Luồng Thực Thi Chi Tiết

### 5.1. Luồng Đăng Ký Người Dùng

```
[Frontend] → POST /api/auth/register
        → [API Gateway] → [API Service]
                → Sinh RSA KeyPair
                → Sinh Salt ngẫu nhiên
                → PBKDF2(PIN, Salt) → AES-256 Key
                → AES-256 Encrypt(PrivateKey) → encryptedPrivateKey
                → Xóa plaintext PrivateKey khỏi RAM
                → Lưu { publicKey, encryptedPrivateKey, salt } → MongoDB
                → Trả về { userId, message: "Đăng ký thành công, giữ PIN an toàn" }
```

### 5.2. Luồng Ký Số Bất Đồng Bộ

#### Bước 1 — Tiếp Nhận Request (API Service)

```
[Frontend]
  → Chọn danh sách file PDF + nhập PIN
  → POST /api/documents/sign { documentIds[], pin }

[API Gateway] → [API Service]
  → Validate request
  → Lấy Public Key của Core Service (từ config / Redis cache)
  → RSA-OAEP Encrypt(PIN) → encryptedPin
  → Tạo message: { traceId, userId, documentIds[], encryptedPin, requestedAt }
  → Publish message → RabbitMQ Queue: "signing.requests"
  → Lưu trạng thái PENDING vào MongoDB (collection: signing_jobs)
  → Trả về ngay: { traceId, status: "PENDING" }
```

#### Bước 2 — Giải Mã Thông Điệp (Core Service)

```
[Core Service] consume message từ Queue "signing.requests"
  → RSA-OAEP Decrypt(encryptedPin) bằng Private Key của Core Service
  → Thu được PIN plaintext trong bộ nhớ cục bộ
```

#### Bước 3 — Khôi Phục Private Key Người Dùng

```
[Core Service]
  → Truy vấn MongoDB: lấy { encryptedPrivateKey, salt } theo userId
  → PBKDF2(PIN_plaintext, salt, 100.000 vòng) → AES-256 Key
  → AES-256 Decrypt(encryptedPrivateKey) → Private Key gốc (byte array)
  
  ⚠️  Nếu PIN sai: AES Decrypt ném BadPaddingException
       → Cập nhật trạng thái FAILED vào MongoDB
       → Dừng xử lý
```

#### Bước 4 — Ký Số PDF (Core Service)

```
[Core Service] — với mỗi documentId trong danh sách:
  → Tải file PDF gốc từ MinIO
  → Dùng iText 7:
      1. Trích xuất cấu trúc file PDF
      2. SHA-256 Hash(nội dung PDF) → Digital Digest
      3. RSA Sign(Digital Digest, Private Key người dùng) → Digital Signature
      4. Đóng gói: Digital Signature + Certificate → cấu trúc PAdES / PKCS#7
      5. Nhúng vào file PDF → Signed PDF
  → Upload Signed PDF → MinIO (bucket: "signed-documents")
  → Lưu metadata { minioPath, signedAt } → MongoDB
```

#### Bước 5 — Zeroization và Cập Nhật Trạng Thái

```
[Core Service]
  → Ghi đè toàn bộ mảng byte Private Key bằng giá trị 0 (Arrays.fill(keyBytes, (byte) 0))
      — Thực hiện TRƯỚC khi Garbage Collector can thiệp
      — Triệt tiêu nguy cơ tấn công Memory Dumping
  → Cập nhật signing_job: status = COMPLETED, completedAt = now()
  → Ghi log hoàn thành → ELK
```

#### Bước 6 — Polling Kết Quả (Frontend)

```
[Frontend] → GET /api/documents/status/{traceId}
[API Service]
  → Kiểm tra Redis cache trước (TTL: 60s)
  → Nếu cache miss: truy vấn MongoDB → signing_jobs
  → Trả về { traceId, status, signedFileUrl (nếu COMPLETED) }
```

---

## 6. Chuẩn Chữ Ký Số

| Thành phần | Chi tiết |
|---|---|
| **Thư viện** | iText 7 (Java) |
| **Chuẩn đóng gói** | PAdES (PDF Advanced Electronic Signatures) / PKCS#7 |
| **Thuật toán hash** | SHA-256 |
| **Thuật toán ký** | RSA (2048-bit) hoặc EC (256-bit) |
| **Thuật toán mã hóa PIN-to-Key** | PBKDF2WithHmacSHA256, 100.000 iterations |
| **Mã hóa Private Key lưu trữ** | AES-256-GCM |
| **Mã hóa PIN truyền qua MQ** | RSA-OAEP |

---

## 7. Cấu Trúc MongoDB

### Collection: `users`
```json
{
  "_id": "ObjectId",
  "username": "string",
  "email": "string",
  "passwordHash": "bcrypt_hash",
  "createdAt": "ISODate"
}
```

### Collection: `certificates`
```json
{
  "_id": "ObjectId",
  "userId": "ObjectId",
  "publicKey": "base64_x509",
  "encryptedPrivateKey": "base64_aes256_gcm",
  "salt": "base64_random",
  "algorithm": "RSA-2048",
  "createdAt": "ISODate",
  "status": "ACTIVE"
}
```

### Collection: `documents`
```json
{
  "_id": "ObjectId",
  "userId": "ObjectId",
  "originalFileName": "string",
  "minioPath": "original-documents/uuid.pdf",
  "uploadedAt": "ISODate",
  "status": "UPLOADED | SIGNING | SIGNED | FAILED"
}
```

### Collection: `signing_jobs`
```json
{
  "_id": "ObjectId",
  "traceId": "uuid-v4",
  "userId": "ObjectId",
  "documentIds": ["ObjectId"],
  "status": "PENDING | PROCESSING | COMPLETED | FAILED",
  "errorMessage": "string | null",
  "signedFilePaths": ["minio_path_1", "minio_path_2"],
  "requestedAt": "ISODate",
  "completedAt": "ISODate | null"
}
```

---

## 8. Lưu Trữ MinIO

| Bucket | Mục đích |
|---|---|
| `original-documents` | File PDF gốc chưa ký |
| `signed-documents` | File PDF đã ký số |

**Naming convention:**
- Original: `original-documents/{userId}/{uuid}.pdf`
- Signed: `signed-documents/{userId}/{uuid}_signed.pdf`

---

## 9. Redis Distributed Caching

| Cache Key | Value | TTL |
|---|---|---|
| `cert:{userId}` | publicKey, algorithm | 30 phút |
| `job:{traceId}` | status, signedFileUrl | 5 phút |
| `core:publicKey` | Public Key của Core Service | 24 giờ |

---

## 10. ELK Central Logging

Tất cả service đẩy log theo định dạng JSON chuẩn hóa về **Logstash**, sau đó index vào **Elasticsearch**, hiển thị trên **Kibana**.

### Log Fields Chuẩn Hóa

```json
{
  "timestamp": "ISO-8601",
  "service": "api-service | core-service | api-gateway",
  "level": "INFO | WARN | ERROR",
  "traceId": "uuid",
  "userId": "string",
  "action": "SIGN_REQUEST_RECEIVED | PIN_DECRYPTED | KEY_RECOVERED | PDF_SIGNED | UPLOAD_COMPLETED | ZEROIZATION_DONE",
  "message": "human readable message",
  "durationMs": 123
}
```

### Các Sự Kiện Cần Log Bắt Buộc

- Tiếp nhận yêu cầu ký (API Service)
- Publish message vào RabbitMQ
- Consume message từ RabbitMQ (Core Service)
- Giải mã PIN thành công / thất bại
- Khôi phục Private Key thành công / thất bại (BadPaddingException)
- Hoàn tất ký từng file PDF
- Upload file lên MinIO
- Hoàn tất Zeroization Private Key
- Cập nhật trạng thái job

---

## 11. API Endpoints

### Auth

| Method | Endpoint | Mô tả |
|---|---|---|
| POST | `/api/auth/register` | Đăng ký tài khoản, sinh cặp khóa + PIN |
| POST | `/api/auth/login` | Đăng nhập, trả JWT |

### Documents

| Method | Endpoint | Mô tả |
|---|---|---|
| POST | `/api/documents/upload` | Upload file PDF gốc lên MinIO |
| GET | `/api/documents` | Lấy danh sách file của người dùng |
| POST | `/api/documents/sign` | Gửi yêu cầu ký số (bất đồng bộ), trả TraceID |
| GET | `/api/documents/status/{traceId}` | Kiểm tra trạng thái ký theo TraceID |
| GET | `/api/documents/{id}/download` | Tải file PDF đã ký |

---

## 12. Bảo Mật — Tóm Tắt

| Nguy cơ | Biện pháp |
|---|---|
| Rò rỉ Private Key từ database | Mã hóa AES-256-GCM trước khi lưu, không bao giờ lưu plaintext |
| Lộ PIN khi truyền qua Message Queue | Mã hóa PIN bằng RSA-OAEP với Public Key của Core Service |
| Tấn công brute-force PIN | PBKDF2 với 100.000 vòng lặp → chi phí tính toán cao |
| Memory Dumping (đọc trộm RAM) | Zeroization: ghi đè byte array Private Key = 0 ngay sau khi dùng xong |
| Replay attack trên API | JWT với thời hạn ngắn, TraceID duy nhất mỗi request |

---

## 13. Cấu Trúc Thư Mục Dự Án (Gợi Ý)

```
digital-signature-system/
├── frontend/                    # ReactJS
│   └── src/
├── api-gateway/                 # Spring Cloud Gateway
│   └── src/
├── api-service/                 # Spring Boot — REST API
│   └── src/
│       ├── controller/
│       ├── service/
│       ├── repository/
│       ├── model/
│       └── config/
├── core-service/                # Spring Boot — Worker
│   └── src/
│       ├── consumer/            # RabbitMQ Message Consumer
│       ├── service/
│       │   ├── KeyManagementService.java
│       │   ├── PdfSigningService.java
│       │   └── MinIOStorageService.java
│       ├── repository/
│       └── config/
├── docker-compose.yml           # RabbitMQ, MongoDB, Redis, MinIO, ELK
└── README.md
```

---

## 14. Thứ Tự Triển Khai (Gợi Ý)

1. **Infrastructure**: Docker Compose khởi động MongoDB, RabbitMQ, Redis, MinIO, ELK.
2. **Core Service**: Implement Key Management (sinh khóa, mã hóa, khôi phục), PDF Signing (iText 7), MinIO Upload, RabbitMQ Consumer.
3. **API Service**: Implement Auth (đăng ký, đăng nhập), Document Upload, Sign Request (publish MQ), Status Polling, Redis caching.
4. **API Gateway**: Cấu hình routing đến API Service, JWT filter.
5. **ELK Logging**: Tích hợp Logstash appender vào cả hai service.
6. **Frontend**: ReactJS — trang Upload, Ký số, Polling trạng thái, Download.
7. **Testing**: Kiểm thử end-to-end luồng ký đơn → ký lô.
