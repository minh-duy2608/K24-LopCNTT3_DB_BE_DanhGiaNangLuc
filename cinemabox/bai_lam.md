# Bài làm CinemaBox – Database + Backend

Họ tên:
Mã sinh viên:
Lớp:

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/bookings/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

- Dùng khoá theo suất chiếu ở tầng ứng dụng (`ConcurrentHashMap<Long, ReentrantLock>` theo `showtimeId`) kết hợp khoá bi quan ở tầng CSDL (`@Lock(LockModeType.PESSIMISTIC_WRITE)` qua `ShowtimeRepository.findByIdForUpdate`) bên trong transaction (`TransactionTemplate`), và bổ sung ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql`.
- Lý do: `FakePaymentGateway.charge` tốn ~80 ms mỗi lần gọi. Nếu chỉ dùng khoá hàng CSDL từ nhiều luồng, nhiều connection giữ khoá chờ nhau dễ chạm `LOCK_TIMEOUT=10000` hoặc cạn pool kết nối; dùng `ReentrantLock` theo từng `showtimeId` giúp tuần tự hoá các request cùng suất chiếu ngay trên bộ nhớ (suất chiếu khác nhau vẫn chạy song song), đồng thời vẫn giữ `PESSIMISTIC_WRITE` và `CHECK (available_seats >= 0)` để bảo vệ toàn vẹn dữ liệu ở tầng DB (kể cả khi đặt và huỷ vé diễn ra cùng lúc).
- Kiểm chứng: test đồng thời `datVeDongThoiKhongBanVuotSoGhe` (20 luồng cùng đặt vào suất có 10 ghế, mỗi luồng 2 vé) và `datVeDongThoiLanThanhToanTuChoiVanDungDuLieu` (12 luồng gồm cả request vượt hạn mức 1.000.000đ và request hợp lệ).

### Cách bạn hoàn tác khi thanh toán lỗi

- Toàn bộ quá trình kiểm tra tồn tại khách/suất chiếu, kiểm tra và trừ `available_seats`, gọi `PaymentGateway.charge(customerId, totalAmount)` và lưu `Booking` đều chạy trong một transaction duy nhất của `TransactionTemplate`.
- Khi cổng thanh toán từ chối, `FakePaymentGateway` ném `PaymentFailedException` (là `RuntimeException`). Spring `TransactionTemplate` tự động rollback toàn bộ thay đổi trong transaction (khôi phục lại `available_seats` và không lưu bất kỳ bản ghi `Booking` nào), sau đó `GlobalExceptionHandler` bắt `PaymentFailedException` và trả HTTP `402` với `error = "PAYMENT_FAILED"`.
- Kiểm chứng: test `thanhToanTuChoiThiTra402VaHoanTacDuLieu` trong `BookingApiTest`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

- **`CustomerAndSqlTest`**:
  - `internSqlVaGetBookingDetail`: chạy trực tiếp 3 file SQL Intern (`i1`, `i2`, `i3`) trên H2 và kiểm tra `GET /api/bookings/{id}` (200 với đủ 7 trường, đúng định dạng `startTime`, xem được vé `CANCELLED`; 404 `NOT_FOUND`).
  - `f1BangPromotionsKiemTraRangBuoc`: chạy `f1_promotions.sql` và thử chèn dữ liệu hợp lệ + sai (trùng `code`, `discount_percent` = 0 hoặc 51, `valid_to < valid_from`, `movie_id` không tồn tại) để kiểm chứng DB tự chặn.
  - `f2DoanhThuTheoPhongVaF3PhimBanChay`: chạy `f2_doanh_thu_theo_phong.sql` và `f3_phim_ban_chay.sql` trên H2 và kiểm tra cột, số liệu, thứ tự sắp xếp.
  - `apiKhachHangTaoXemPhanTrangVaBaoLoi`: kiểm tra `POST /api/customers` (201, 409 trùng email, 400 `VALIDATION_FAILED` với `details`), `GET /api/customers/{id}` (200, 404), `GET /api/customers?page=...&size=...` (200 phân trang, trang vượt quá trả mảng rỗng, 400 `BAD_REQUEST` khi `page`/`size` sai hoặc không phải số) và lỗi JSON hỏng trả 400.
- **`BookingApiTest`**:
  - `datVeThanhCongKhachStandardVaTruGhe`: đặt vé khách `STANDARD`, kiểm tra 201, `totalAmount`, `status`, `paymentRef`, và `available_seats` bị trừ đúng.
  - `datVeKhachGoldDuocGiam15PhanTramLamTronXuong`: khách `GOLD` giảm 15% làm tròn xuống tới đồng (`100001 -> 85000`).
  - `thanhToanTuChoiThiTra402VaHoanTacDuLieu`: giao dịch > 1.000.000đ trả 402 `PAYMENT_FAILED`, `available_seats` giữ nguyên và không có vé nào được tạo.
  - `datVeQuaSoGheConLaiTra409NotEnoughSeats`: không đủ ghế trả 409 `NOT_ENOUGH_SEATS`, dữ liệu không đổi.
  - `datVeSaiDuLieuTra400ValidationFailedVa404KhiKhongTonTai`: validate body trả 400 `VALIDATION_FAILED`, id không tồn tại trả 404 `NOT_FOUND`.
  - `huyVeConfirmedHoanGheVaHuyLaiTra409InvalidState`: `POST /api/bookings/{id}/cancel` trả 200 `CANCELLED` và hoàn ghế; huỷ lần 2 trả 409 `INVALID_STATE`; id không tồn tại trả 404 `NOT_FOUND`.
  - `rangBuocDbKhongChoPhepAvailableSeatsAm`: kiểm chứng ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql` chặn cập nhật số ghế âm.
  - `datVeDongThoiKhongBanVuotSoGhe`: 20 luồng đặt đồng thời suất 10 ghế (mỗi lần 2 vé) -> đúng 5 vé 201, 15 lỗi 409, `available_seats = 0`.
  - `datVeDongThoiLanThanhToanTuChoiVanDungDuLieu`: 12 luồng hỗn hợp (4 luồng vượt hạn mức thanh toán + 8 luồng hợp lệ) -> không âm ghế, `available_seats + tổng vé CONFIRMED = 10`, mọi vé `CONFIRMED` đều có `paymentRef`.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Cách chống race condition khi nhiều request đặt vé đồng thời và thanh toán mất ~80ms | Gợi ý dùng khoá bi quan `PESSIMISTIC_WRITE` trên `Showtime` kết hợp `ReentrantLock` theo `showtimeId` | Giữ cả hai: `ReentrantLock` theo `showtimeId` giúp các luồng cùng suất xếp hàng trên RAM không chạm `LOCK_TIMEOUT` hay giữ DB connection lúc chờ, còn `PESSIMISTIC_WRITE` + `CHECK (available_seats >= 0)` bảo vệ ở tầng DB. Đã kiểm chứng bằng test 20 luồng `datVeDongThoiKhongBanVuotSoGhe`. |
| 2 | Cách hoàn tác dữ liệu khi `FakePaymentGateway` ném `PaymentFailedException` | Dùng `TransactionTemplate` bao quanh bước trừ ghế, gọi `PaymentGateway.charge`, và lưu `Booking` | Giữ nguyên vì khi `PaymentFailedException` (`RuntimeException`) ném ra, `TransactionTemplate` tự rollback toàn bộ transaction. Đã kiểm chứng bằng `thanhToanTuChoiThiTra402VaHoanTacDuLieu`. |
| 3 | Thiết kế validation và mã lỗi thống nhất cho API khách hàng và đặt vé | Dùng Jakarta Validation trên request record và bổ sung handler trong `GlobalExceptionHandler` cho `VALIDATION_FAILED`, `BAD_REQUEST`, `CONFLICT`, `PAYMENT_FAILED` | Giữ và điều chỉnh regex `phone` (`^0\d{9}$`), `memberLevel` (`^(STANDARD|GOLD)$`) cùng kiểm tra `page`/`size` để mọi lỗi đầu vào đều trả về cấu trúc `ApiError` đúng mã trạng thái, không rơi vào 500. |
