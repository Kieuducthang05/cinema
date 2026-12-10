# A4-F4 · Chẩn đoán race và đối chứng đọc ghế trước khi ghi

Ngày 04/12/2026. **A4/AT-06: Cần sửa.** Mã chưa commit, chưa push; commit gốc `80546f4c9b5944530620f56d0764577bf56677ac`.
JAR ứng viên SHA-256 `f60316a2b3016a0cacf23d06ad5449f8299f1943d7b00d3a979804148e3067da`. Verify mới: **158 test PASS**, 0 failure/error/skipped; baseline A1 mới **128 test PASS**.

## Kết luận

Kết quả kiểm tra bằng chứng nhất quán, nhưng còn tiêu chí hiệu năng FAIL. Chưa đủ điều kiện đóng A4 hoặc phần A.

## Thay đổi và tính đúng

Trong transaction tạo booking, sau khóa suất và cleanup Hold hết hạn, đọc đúng tập ghế yêu cầu. Nếu đã chiếm, trả SeatsTakenException theo thứ tự request trước INSERT. Unique constraint vẫn quyết định cuộc đua xuất hiện sau phép đọc; lỗi INSERT vẫn rollback rồi đọc mới bằng thời điểm hiện tại. Không đổi schema/API/pool/durability/cache hoặc hợp đồng B/C.

Bốn test mới kiểm tra từ chối trước INSERT, lỗi suất hủy ưu tiên, rollback cả cleanup khi đơn nhiều ghế bị từ chối, và đặt lại ghế sau nhả. Các test hiện có tiếp tục kiểm tra cạnh tranh, tính nguyên tử, Hold hết hạn, payment/cancel và cache. Test mock đường unique conflict được điều chỉnh để mô phỏng precheck thấy trống rồi request khác thắng.

Số liệu SQL requestedSeats ở F4 bao gồm cả precheck và đọc mới sau lỗi INSERT; không coi mọi lời gọi là fallback. Mỗi lần đọc vẫn chỉ xét tập ID yêu cầu, tối đa tám ghế. Tổng rollback cũng gồm nhánh từ chối sớm, nên không dùng riêng bộ đếm rollback để suy ra số INSERT lỗi.

## Protocol và giới hạn

Fixture chẩn đoán dịch lịch 4.500 suất F3 thêm 7 ngày, hash `6876ffbd2a9f0f238766dc6f9d19a7e21289273a9821bde168aabf0d25db1f63`. Trước full load, phát hiện browse preflight chỉ chọn hôm nay/ngày mai, nên tạo fixture full riêng dịch 2 ngày, bắt đầu 2026-12-05; hash `40d26463e75ae7f1df7c392d11a3bc3f9cc3ad3854ee87ba5b97fe5bc6203dcc`. Giữ nguyên bộ chẩn đoán, không thay workload. Mỗi cặp trước/sau dùng chung fixture của cặp; chỉ starts_at/ends_at thay đổi. Audit so từng trường và kiểm tra không có suất quá khứ ở mọi lượt.

Diagnostic: hai lượt mỗi bản, race rồi contention, warm-up 50/60s và đo 100/60s, cùng agent F2/JFR/PG 20Hz. Trace bao gồm hold 201/409 và abandon 204. Thành phần lồng nhau được loại trùng trên cùng request. Các tỷ lệ SocketRead/HikariPark là quan sát đối chiếu, không cộng vào phần phân rã chính. Hook shutdown có thể không chạy khi Windows terminate; không suy ra hook PASS khi thiếu log.

Full: A1 và ứng viên có hai bộ bước browse/contention/race/book; warm-up 50, đo 50 rồi bắt buộc 100, tiếp tục đến 800 hoặc dừng theo grader. Không agent/JFR/native sampler/PG monitor F2. Giữ pool 10 và fsync/synchronous_commit/full_page_writes bật. Test/build/export không chạy cùng cửa sổ tải. Giữ toàn bộ FAIL/dropped/quá tải.

Hai bản chạy theo thứ tự cố định trên máy local, chưa cô lập mọi dao động theo thời điểm hoặc nguyên nhân vật lý storage. Không diễn giải chênh lệch có profiler thành tốc độ production, hoặc số COMMIT API thành số WAL fsync. Guardrail A1 lịch sử được giữ cùng đối chứng baseline mới; không thay ngưỡng sau đo.

Ứng viên full dừng sau run-1 vì đối soát book FAIL. Giữ nguyên toàn bộ raw, log lỗi và environment.json chưa có finished; không ghi giả hoàn tất. Protocol chạy tiếp được ghi trong continuation.json trước khi chạy riêng run-2 với cùng JAR/fixture/cấu hình. Run-2 dùng container DB mới và app mới, nên đây là hai bộ đo qua hai phase, không phải hai lượt liền mạch của protocol ban đầu. Không thay thế run-1 hoặc chuyển FAIL thành PASS. Audit tổng hợp cả hai nguồn và giữ riêng cờ chất lượng dữ liệu/lượt đo.

## Chẩn đoán trước/sau

| Bản | Lượt | Scenario | P95 HTTP ms | Pending peak | SQL lỗi trong hold |
| --- | --- | --- | ---: | ---: | ---: |
| F3 | run-1 | race | 195.392 | 14 | 2923 |
| F3 | run-1 | contention | 59.334 | 0 | 4825 |
| F3 | run-2 | race | 822.740 | 81 | 2580 |
| F3 | run-2 | contention | 120.616 | 4 | 4825 |
| Ứng viên | run-1 | race | 40.360 | 0 | 1286 |
| Ứng viên | run-1 | contention | 14.460 | 0 | 4 |
| Ứng viên | run-2 | race | 31.974 | 0 | 977 |
| Ứng viên | run-2 | contention | 15.080 | 0 | 3 |

| Bản | Lượt | Scenario | Endpoint/status | Chờ connection ở đuôi ≥p95 | SQL | Commit | Rollback |
| --- | --- | --- | --- | ---: | ---: | ---: | ---: |
| F3 | run-1 | race | abandon/204 | 35.4% | 13.7% | 47.1% | 0.0% |
| F3 | run-1 | race | hold/201 | 36.7% | 35.8% | 22.7% | 0.0% |
| F3 | run-1 | race | hold/409 | 71.2% | 22.3% | 0.0% | 2.2% |
| F3 | run-1 | contention | hold/201 | 0.0% | 44.3% | 51.0% | 0.0% |
| F3 | run-1 | contention | hold/409 | 31.8% | 58.9% | 0.0% | 6.0% |
| F3 | run-2 | race | abandon/204 | 87.7% | 3.7% | 8.0% | 0.0% |
| F3 | run-2 | race | hold/201 | 79.5% | 13.0% | 6.2% | 0.0% |
| F3 | run-2 | race | hold/409 | 94.1% | 4.8% | 0.0% | 0.6% |
| F3 | run-2 | contention | hold/201 | 0.0% | 71.9% | 26.8% | 0.0% |
| F3 | run-2 | contention | hold/409 | 33.5% | 56.9% | 0.0% | 5.6% |
| Ứng viên | run-1 | race | abandon/204 | 1.3% | 13.5% | 76.4% | 0.0% |
| Ứng viên | run-1 | race | hold/201 | 1.0% | 35.6% | 56.9% | 0.0% |
| Ứng viên | run-1 | race | hold/409 | 9.6% | 72.4% | 0.0% | 5.8% |
| Ứng viên | run-1 | contention | hold/201 | 0.0% | 61.2% | 28.6% | 0.0% |
| Ứng viên | run-1 | contention | hold/409 | 0.0% | 67.5% | 0.0% | 12.1% |
| Ứng viên | run-2 | race | abandon/204 | 0.6% | 27.0% | 63.4% | 0.0% |
| Ứng viên | run-2 | race | hold/201 | 0.8% | 51.4% | 37.4% | 0.0% |
| Ứng viên | run-2 | race | hold/409 | 1.8% | 78.6% | 0.0% | 8.8% |
| Ứng viên | run-2 | contention | hold/201 | 0.0% | 43.4% | 47.4% | 0.0% |
| Ứng viên | run-2 | contention | hold/409 | 0.1% | 70.9% | 0.0% | 11.5% |

Phần còn lại là xử lý ngoài bốn loại span; tổng các phần đã loại trùng không vượt thời gian request. Phân rã chi tiết từng nhóm status, SQLSTATE, native events và mẫu PG ghép PID/span nằm trong JSON.

## Nghiệm thu tải 100

| Lượt | Scenario | Endpoint | P95 ms | Ngưỡng lịch sử ms | Ngưỡng baseline mới ms | Lịch sử / mới |
| --- | --- | --- | ---: | ---: | ---: | --- |
| run-1 | browse | showtimes | 75.923 | 12.918 | 8.627 | FAIL / FAIL |
| run-1 | browse | seatmap | 82.691 | 34.223 | 23.090 | FAIL / FAIL |
| run-1 | contention | hold | 23.845 | 36.729 | 982.860 | PASS / PASS |
| run-1 | race | hold | 866.873 | 66.041 | 2396.662 | FAIL / PASS |
| run-1 | book | hold | 42052.207 | 145.323 | 9278.358 | FAIL / FAIL |
| run-1 | book | payment | 35581.381 | 90.237 | 6842.802 | FAIL / FAIL |
| run-2 | browse | showtimes | 37.223 | 12.918 | 8.627 | FAIL / FAIL |
| run-2 | browse | seatmap | 49.341 | 34.223 | 23.090 | FAIL / FAIL |
| run-2 | contention | hold | 99.517 | 36.729 | 982.860 | FAIL / PASS |
| run-2 | race | hold | 585.603 | 66.041 | 2396.662 | FAIL / PASS |
| run-2 | book | hold | 4714.515 | 145.323 | 9278.358 | FAIL / PASS |
| run-2 | book | payment | 3650.121 | 90.237 | 6842.802 | FAIL / PASS |

| Tiêu chí | Kết quả |
| --- | --- |
| commonLoadPassed | FAIL |
| historicalGuardrailPassed | FAIL |
| matchedGuardrailPassed | FAIL |
| layoutGoalPassed | PASS |
| conflictGoalPassed | PASS |
| bookWorkflowPassed | FAIL |
| databaseAtomicityPassed | PASS |
| allPerformanceCriteriaPassed | FAIL |

## Việc còn lại

Đối soát book run-1 FAIL: HTTP ghi nhận hold=8606, payment=8434; DB có 8612 booking, 8595 CONFIRMED, 17 PENDING. Ghế trùng=0, booking thiếu/thừa ghế=0, lệch giá=0. Không suy số Pending từ hiệu hold−payment khi có request timeout/kết quả HTTP không rõ.

Log ứng viên run-1 ghi Hikari timeout, max 30017 ms, hàng chờ max 189. Đây là bằng chứng chờ connection tại request lỗi; chưa xác định duy nhất nguyên nhân giữ connection. Số dòng log không được coi là số request lỗi độc lập.

Guardrail endpoint còn FAIL: book/hold, book/payment, browse/seatmap, browse/showtimes, contention/hold, race/hold. Chất lượng bước tải 100 còn FAIL: book, race. Xem số gốc từng lượt ở bảng và JSON; không gộp hai lượt hoặc chọn lượt nhanh thay cho điểm FAIL.

Giữ precheck ở trạng thái ứng viên chưa nghiệm thu. Cần tái hiện các điểm full còn FAIL và phân rã request/SQL/acquire/commit trên chính các ca đó; số đo chẩn đoán trước/sau không chứng minh toàn bộ kết quả full hoặc nguyên nhân vật lý duy nhất. Nếu đổi điều kiện CPU/storage/tải nền, chốt protocol và baseline tương ứng trước lượt đo mới, đồng thời giữ guardrail lịch sử. Chưa đổi pool/durability, chưa nới ngưỡng, chưa xác nhận đóng A4.

## Mức tải cao nhất đạt trong các mốc đã thử

| Bản | Lượt | Scenario | Target | Workflow/s thực tế | P95 ms |
| --- | --- | --- | ---: | ---: | ---: |
| a1 | run-1 | browse | 300 | 300.02 | 32.382 |
| a1 | run-1 | contention | 75 | 75.00 | 63.669 |
| a1 | run-1 | race | Chưa có mức đạt | — | — |
| a1 | run-1 | book | 75 | 75.00 | 40.162 |
| a1 | run-2 | browse | 200 | 200.02 | 29.639 |
| a1 | run-2 | contention | 100 | 100.02 | 181.661 |
| a1 | run-2 | race | 50 | 50.02 | 135.072 |
| a1 | run-2 | book | Chưa có mức đạt | — | — |
| after | run-1 | browse | 150 | 150.03 | 142.648 |
| after | run-1 | contention | 200 | 200.00 | 48.820 |
| after | run-1 | race | 75 | 75.02 | 36.154 |
| after | run-1 | book | Chưa có mức đạt | — | — |
| after | run-2 | browse | 200 | 200.02 | 44.935 |
| after | run-2 | contention | 200 | 200.00 | 82.918 |
| after | run-2 | race | 75 | 75.02 | 166.781 |
| after | run-2 | book | Chưa có mức đạt | — | — |

Các mức trên chỉ thuộc các step đã đo, không phải cam kết công suất production. Mọi step FAIL và quá tải vẫn nằm trong số liệu đầy đủ.
Ứng viên: 29 step đo, 362,242 request phase:load. Có đủ 8 điểm scenario/lượt ở tải 100. Đối soát book và từng step tranh ghế đều được audit từ raw.
Chất lượng tải 100 của baseline mới: FAIL ở ít nhất một điểm; không coi baseline mới là bằng chứng môi trường ổn định. Các điểm baseline và mọi step quá tải nằm trong JSON.

## Bằng chứng và tái kiểm tra

[Số liệu đầy đủ](2026-12-04-A4-F4-so-lieu.json), [công cụ F4](../../../../loadtest/f4/README.vi.md). Raw ở các output trong JSON; JFR/build/gates/protocol/hash ở `target/a4-f4/`, ngoài Git. Chạy `python loadtest/f4/diagnose.py before`, `... after`, rồi `python loadtest/f4/audit.py` để kiểm lại; cần giữ nguyên raw và fixture tham chiếu.

A1 và A4 vẫn cần xác nhận nghiệm thu chủ việc. A2/A3/F2 giữ trạng thái đã nghiệm thu; B/C và tích hợp theo dõi riêng. Không commit, push hoặc merge trong đợt này.
