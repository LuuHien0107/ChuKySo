# Digital Signature System

Hệ thống chữ ký số PDF theo kiến trúc microservices — đáp ứng đặc tả trong `digital-signature-project-spec.md`.

## Kiến trúc

```
React Frontend (5173)
        ↓
API Gateway (8080) — JWT filter
        ↓
API Service (8081) — REST API, publish RabbitMQ
        ↓
RabbitMQ → Core Service (8082) — Worker ký PDF
        ↓
MongoDB | Redis | MinIO | ELK
```

## Yêu cầu

- Java 17+
- Maven 3.8+
- Node.js 18+
- Docker & Docker Compose

## Khởi động Infrastructure

```bash
docker compose up -d
```

Các dịch vụ:

| Dịch vụ | Port | Ghi chú |
|---------|------|---------|
| MongoDB | 27017 | |
| RabbitMQ | 5672, 15672 | guest/guest — UI: http://localhost:15672 |
| Redis | 6379 | |
| MinIO | 9000, 9001 | minioadmin/minioadmin — Console: http://localhost:9001 |
| Elasticsearch | 9200 | |
| Kibana | 5601 | http://localhost:5601 |
| Logstash | 5000 | Nhận log JSON từ các service |

## Khởi động Backend

**Thứ tự quan trọng:** Core Service phải chạy trước API Service (để publish public key vào Redis).

```bash
# Terminal 1 — Core Service (chạy trước)
cd core-service
mvn spring-boot:run

# Terminal 2 — API Service
cd api-service
mvn spring-boot:run

# Terminal 3 — API Gateway
cd api-gateway
mvn spring-boot:run
```

## Khởi động Frontend

```bash
cd frontend
npm install
npm run dev
```

Mở http://localhost:5173

## Luồng sử dụng

1. **Đăng ký** — Hệ thống sinh cặp khóa RSA-2048 và PIN 6 chữ số. **Lưu PIN ngay** (chỉ hiển thị một lần).
2. **Đăng nhập** — Nhận JWT token.
3. **Upload PDF** — File lưu vào MinIO bucket `original-documents`.
4. **Ký số** — Chọn file, nhập PIN → nhận `traceId` → polling trạng thái.
5. **Tải PDF đã ký** — Khi trạng thái `SIGNED`.

## API Endpoints (qua Gateway :8080)

| Method | Endpoint | Mô tả |
|--------|----------|-------|
| POST | `/api/auth/register` | Đăng ký |
| POST | `/api/auth/login` | Đăng nhập |
| POST | `/api/documents/upload` | Upload PDF (JWT) |
| GET | `/api/documents` | Danh sách tài liệu (JWT) |
| POST | `/api/documents/sign` | Yêu cầu ký số (JWT) |
| GET | `/api/documents/status/{traceId}` | Trạng thái job (JWT) |
| GET | `/api/documents/{id}/download` | Tải PDF đã ký (JWT) |

## Bảo mật

- Private key: AES-256-GCM + PBKDF2 (100.000 vòng)
- PIN truyền qua RabbitMQ: RSA-OAEP (public key của Core Service)
- Zeroization private key sau khi ký
- JWT xác thực qua API Gateway

## Logging (ELK)

Các service gửi log JSON tới Logstash (`localhost:5000`). Xem trên Kibana với index pattern `dss-logs-*`.

Các action log: `SIGN_REQUEST_RECEIVED`, `MQ_PUBLISHED`, `PIN_DECRYPTED`, `KEY_RECOVERED`, `PDF_SIGNED`, `UPLOAD_COMPLETED`, `ZEROIZATION_DONE`, `JOB_STATUS_UPDATED`.

## Cấu trúc thư mục

```
├── api-gateway/
├── api-service/
├── core-service/
├── frontend/
├── docker/
├── docker-compose.yml
└── digital-signature-project-spec.md
```
