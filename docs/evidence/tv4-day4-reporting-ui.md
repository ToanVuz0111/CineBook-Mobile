# TV4 Day 4 — Báo cáo doanh thu và đối soát giao dịch

Ngày 18/12/2026. Source đã kiểm thử tại `16c622280605ef08527df262554e2b5c21ea02d3` trên `feature/reporting-2`, tạo từ `origin/develop@21c0731`.

## Giao diện ADMIN

Tại trang quản trị, chọn **Báo cáo doanh thu**, nhập hai ngày và chọn **Xem báo cáo**. Khoảng mặc định từ đầu tháng đến hôm nay theo Asia/Ho_Chi_Minh. Trang gọi cả hai Revenue API bằng helper session hiện có, hiển thị tổng thu, tiền hoàn và doanh thu thuần bằng VND. Bảng giữ nguyên thứ tự và hạng SQL trả về. Khi đổi bộ lọc, trang ẩn kết quả cũ và bỏ qua phản hồi của lần gửi trước.

![Báo cáo ngày 1–2 tháng 12, desktop 1280 × 800](tv4-day4-report-desktop.png)

![Ngày chỉ có tiền hoàn, mobile 390 × 844](tv4-day4-report-mobile.png)

## Giao dịch mới qua API TV3

[BookingRevenueSqlServerTests](../../backend/src/test/java/com/cinebook/reporting/BookingRevenueSqlServerTests.java) chạy controller qua Spring Security/MockMvc và gọi các procedure thật bằng login thuộc cinebook_app_role. Database riêng `CineBook_TV4_Recon_20261218_171546` có 14 bảng, 5 procedure, RevenueLedger và runtime grants. Database này được giữ lại để kiểm tra các giao dịch dưới đây. Các login tạm chỉ dùng trong lúc chạy test.

| PaymentId | BookingId | Phim | Giao dịch | Số vé của booking | Payments.Amount |
|---:|---:|---|---|---:|---:|
| 1 | 1 | Interstellar | Online, PAYMENT | 1 | 75.000 |
| 2 | 2 | Interstellar | Tại quầy, StaffId 4, PAYMENT | 2 | 150.000 |
| 3 | 1 | Interstellar | Hủy bởi chủ booking, REFUND | 1 | 75.000 |

**PASS** cho mua một vé, bán hai vé tại quầy với một payment và hoàn 100%. Hai báo cáo ngày 18/12 đều trả tổng thu **225.000**, tiền hoàn **75.000**, thuần **150.000**. Bảng ngày và bảng phim đều có một dòng thuần 150.000.

**R06 PASS.** Sau ba giao dịch trên, test lưu phản hồi đầy đủ của cả hai báo cáo và toàn bộ dòng Payments. Tiếp đó, khách hàng đặt ghế thứ tư còn trống qua POST /api/bookings với paymentOutcome = FAILURE. CreateBooking trả PAYMENT_FAILED, API trả 400. Sau rollback còn đúng 2 booking, 3 vé và 3 dòng Payments. So sánh lại từng dòng thanh toán và cả hai JSON báo cáo đều khớp trước/sau.

## Fixture cố định và ranh giới ngày

Truy vấn trực tiếp năm dòng Payments thuộc phòng TV4-RECON trong CineBook_Reporting_Test:

| PaymentId | BookingId | Phim | Loại | VND | Giờ UTC ngày 01/12/2026 |
|---:|---:|---|---|---:|---|
| 1 | 4 | Interstellar | PAYMENT | 185.000 | 08:00:00 |
| 3 | 5 | Inception | PAYMENT | 185.000 | 09:00:00 |
| 4 | 6 | Dune: Part Two | PAYMENT | 50.000 | 10:00:00 |
| 5 | 6 | Dune: Part Two | REFUND | 50.000 | 16:59:59.999 |
| 2 | 4 | Interstellar | REFUND | 185.000 | 17:00:00 |

| Trường hợp | Kết quả quan sát |
|---|---|
| R01–R05, R11 | PASS. SQL verifier chạy các truy vấn giao hàng trên từng tập posting, xác minh tiền của booking nhiều vé chỉ ghi một lần. Hai khoản hoàn cách nhau 1 ms thuộc hai ngày Việt Nam khác nhau. |
| R07 | PASS. Ngày 01/12, Interstellar và Inception cùng thuần 185.000 và cùng hạng 1. Dune hạng 2. |
| R08 | PASS. Trong khoảng 01–02/12, Inception hạng 1. Interstellar và Dune có dòng thuần 0 và cùng hạng 2. |
| R09 | PASS. Ngày 02/12 tổng thu 0, hoàn 185.000, thuần −185.000. |
| R10 | PASS. Ngày 03/12 cả hai API trả items rỗng và ba chỉ số 0. UI hiển thị thông báo khoảng ngày trống. |
| R12 | PASS. Suite HTTP kiểm tra ngày thiếu, sai định dạng, không tồn tại và đảo thứ tự. Chrome kiểm tra bộ lọc đảo ngày ẩn kết quả và báo lỗi. |
| R13–R15 | PASS. Chrome và suite HTTP kiểm tra cả hai endpoint. Guest nhận 401, CUSTOMER và STAFF nhận 403, ADMIN nhận 200. |

Trên Chrome headless với JAR đóng gói và SQL Server thật, ADMIN đăng nhập, mở báo cáo từ liên kết trên trang, xem tổng hai ngày **420.000 / 235.000 / 185.000**. Hai dòng ngày lần lượt là **370.000** và **−185.000**. Đã kiểm tra bộ lọc gửi liên tiếp, bảng trên desktop/mobile, lỗi mạng khi chuyển Chrome sang offline và chuyển về login sau khi phiên hết hạn.

## Cách chạy và kết quả

| Lần chạy Maven Wrapper offline | PASS | FAIL / ERROR | SKIPPED |
|---|---:|---:|---:|
| package với CINEBOOK_REPORTING_TESTS=true trên CineBook_Reporting_Test | 101 | 0 | 9 |
| test -Dtest=BookingRevenueSqlServerTests với CINEBOOK_RECON_TESTS=true trên database đối soát mới | 1 | 0 | 0 |

Trong lần package, cả 5 SqlServerReportingTests đạt. Chín test bỏ qua gồm tám test SQL của các module khác và một test đối soát cần database riêng. SQL verifier `database/tests/04_verify_reporting.sql` đạt đủ chín scenario trên fixture cố định.

Để lặp lại test giao dịch, khởi tạo một database mới mang tên `CineBook_TV4_Recon_<suffix>` bằng 14 bước trong [database/README.md](../../database/README.md). Dùng catalog và suất chiếu demo còn ở tương lai, bảng Bookings rỗng. Trỏ DB_URL, DB_USERNAME và DB_PASSWORD vào database đó bằng tài khoản chỉ thuộc cinebook_app_role. Bật CINEBOOK_RECON_TESTS và chạy riêng suite đối soát. Test tạo giao dịch thật và giữ các dòng làm bằng chứng.
