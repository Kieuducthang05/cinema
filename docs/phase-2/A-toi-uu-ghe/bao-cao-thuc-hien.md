# Báo cáo thực hiện A · Tối ưu đặt và xem ghế

Báo cáo ghi những thay đổi thực tế và kết quả đã xác minh. Điền ngày, người thực hiện, commit và liên kết bằng chứng khi cập nhật. Trạng thái tổng hợp nằm trong [bảng theo dõi chung](../04-theo-doi-nghiem-thu.md).

## Thông tin cập nhật

| Trường | Giá trị |
| --- | --- |
| Lần cập nhật gần nhất | 01/12/2026 |
| Người phụ trách | Chủ việc A/C, chạy đo Codex |
| Nhánh hoặc PR | codex/a1-baseline |
| Commit được kiểm thử | 17e6b66ad0bda127113173d917faa91c47b98abc |
| Môi trường và cấu hình | Windows, Java 21, PostgreSQL 17.11, k6 v2.3.0. Chi tiết trong bằng chứng A1 |

## A1 · Đo baseline

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Verify, 2 lượt baseline browse/contention/race/book, thống kê SQL và telemetry, đối chiếu DB và checksum |
| File, API hoặc dữ liệu đã thay đổi | Thêm loadtest/a1-baseline.mjs, hướng dẫn chạy lại và báo cáo minh chứng |
| Quyết định thiết kế và lý do | Cùng snapshot seed, profile có giới hạn CPU/RAM, chọn tải 100 workflow/giây để so A2/A3. SQL rows/call và calls/workflow là chỉ số chính |
| PR và commit | Nhánh codex/a1-baseline, commit ứng dụng được đo 17e6b66 |
| Ca cần đối chiếu | AT-01 |
| Kết quả kiểm thử và ngày chạy | 01/12/2026. 128 test PASS, 37 step, 616.491 request được đo, 18 kiểm tra SQL PASS. Book giữ lại có 100% checks |
| Liên kết bằng chứng | [Báo cáo A1](minh-chung/2026-12-01-A1-baseline.md) |
| Phần còn thiếu hoặc lỗi cần sửa | Chờ người phụ trách duyệt mốc so sánh. Ghi nhận dao động p95 trên máy dùng chung. Lỗi offset bộ đo đã sửa và số liệu book cũ đã được thay thế |
| Bước tiếp theo và người nhận | Người phụ trách A/C duyệt AT-01, sau đó dùng mốc SQL để thực hiện A2 |

## A2 · Tối ưu truy vấn tranh ghế

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Chưa ghi nhận |
| File, API hoặc dữ liệu đã thay đổi | Chưa ghi nhận |
| Quyết định thiết kế và lý do | Chưa ghi nhận |
| PR và commit | Chưa ghi nhận |
| Ca cần đối chiếu | AT-02, AT-03 |
| Kết quả kiểm thử và ngày chạy | Chưa chạy |
| Liên kết bằng chứng | Chưa có |
| Phần còn thiếu hoặc lỗi cần sửa | Chưa đánh giá |
| Bước tiếp theo và người nhận | Chưa phân công |

## A3 · Cache sơ đồ ghế tĩnh

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Chưa ghi nhận |
| File, API hoặc dữ liệu đã thay đổi | Chưa ghi nhận |
| Quyết định thiết kế và lý do | Chưa ghi nhận |
| PR và commit | Chưa ghi nhận |
| Ca cần đối chiếu | AT-04, AT-05 |
| Kết quả kiểm thử và ngày chạy | Chưa chạy |
| Liên kết bằng chứng | Chưa có |
| Phần còn thiếu hoặc lỗi cần sửa | Chưa đánh giá |
| Bước tiếp theo và người nhận | Chưa phân công |

## A4 · Đo lại và nghiệm thu

| Nội dung cần ghi | Kết quả thực tế |
| --- | --- |
| Phần đã thực hiện | Chưa ghi nhận |
| File, API hoặc dữ liệu đã thay đổi | Chưa ghi nhận |
| Quyết định thiết kế và lý do | Chưa ghi nhận |
| PR và commit | Chưa ghi nhận |
| Ca cần đối chiếu | AT-06 |
| Kết quả kiểm thử và ngày chạy | Chưa chạy |
| Liên kết bằng chứng | Chưa có |
| Phần còn thiếu hoặc lỗi cần sửa | Chưa đánh giá |
| Bước tiếp theo và người nhận | Chưa phân công |

## Nhật ký thực hiện

Thêm một dòng mỗi lần có thay đổi hoặc kết quả mới. Dùng link đến tệp trong `minh-chung/` nếu cần mô tả chi tiết.

| Ngày | Mã việc | Việc đã làm và kết quả | Người thực hiện | PR hoặc bằng chứng | Việc còn lại |
| --- | --- | --- | --- | --- | --- |
| 01/12/2026 | A1 | Đã chạy verify và hai lượt baseline, đối chiếu 32.995 vé với DB cuối lượt | Codex | [Báo cáo](minh-chung/2026-12-01-A1-baseline.md) | Chờ nghiệm thu AT-01 |
