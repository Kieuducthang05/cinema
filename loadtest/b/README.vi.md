# Kiểm thử phần B

## Regression và Redis thật

`mvn -B verify "-DforkCount=0" "-Dopenapi.output=docs/openapi.json"`

RedisPaymentPersistenceTest dùng PostgreSQL 17 và Redis 7 thật qua Testcontainers. Bao phủ TTL, client thứ hai ghi lại snapshot cũ sau webhook, quyền sở hữu, hủy suất, hoàn tiền và Redis ngừng hoạt động. Cache hit kiểm tra trạng thái/quyền bằng một câu SQL; Redis không quyết định tính đúng.

## Tải dùng một lần

Cần Java 21, Docker, Python 3, JAR từ mvn verify. Từ thư mục gốc:

```powershell
docker pull grafana/k6:1.4.2
python loadtest/b/run.py --vus 5 --duration 15s
```

Harness tạo PostgreSQL/Redis riêng với cổng ngẫu nhiên, chạy Java profile benchmark/provider fake. Chỉ tắt rate limit/quota để đo B; tài khoản fixture được đánh dấu xác minh trong DB dùng một lần. Không dùng DB/volume hiện có hoặc thêm API bypass vào ứng dụng. Đây không phải kiểm thử tải SePay hoặc nghiệm thu bảo mật C.

Bốn scenario chạy khi tắt và bật Redis: payment_poll, payment_idempotency, webhook_ingest, refund_drain. Checks phải đạt 100%, lỗi HTTP ngoài dự kiến 0%, p95 HTTP dưới 2 giây; p95 lần đầu quan sát hoàn tiền dưới 10 giây. Webhook sai chữ ký 401 là kết quả mong đợi.

Log, summary k6, SQL pg_stat_statements và report.json nằm trong target/b-load. Fixture có JWT chỉ ở target, không commit. Cuối lượt chạy dừng Java và xóa đúng container do harness tạo. Tải smoke không chứng minh năng lực tối đa; cần nhiều lượt cùng cấu hình để kết luận mức cải thiện cache.

book.js nay dùng luồng fake bất đồng bộ, cần truyền FAKE_PAYMENT_WEBHOOK_SECRET khi chạy k6. Các account seed phải được xác minh; quota/rate cần phù hợp cấu hình benchmark.

## Sandbox

`python loadtest/b/sandbox_probe.py` chỉ kiểm tra cấu hình; thêm `--invoice CIN-...` để đọc một đơn sandbox đã có. Không in khóa/JWT/raw response. CONFIG_READY không có nghĩa đã thu/hoàn thành công.

Cấu hình cục bộ: PAYMENT_PROVIDER=sepay, SEPAY_MERCHANT_ID, SEPAY_SECRET_KEY, SEPAY_IPN_SECRET riêng ở tab IPN, SEPAY_SANDBOX_BASE_URL=https://pay-sandbox.sepay.vn, SEPAY_API_BASE_URL=https://pgapi-sandbox.sepay.vn, PAYMENT_WEBHOOK_BASE_URL và PAYMENT_RETURN_URL dùng HTTPS công khai. Merchant IPN URL là `<PAYMENT_WEBHOOK_BASE_URL>/api/payments/webhook/sepay`, auth type SECRET_KEY và cùng SEPAY_IPN_SECRET.

[Hợp đồng và checklist sandbox](../../docs/phase-2/B-thanh-toan-hoan-tien/sandbox-va-nghiem-thu.md).
