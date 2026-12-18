# TV1 Day 4 — Tích hợp và phân quyền

Ngày 18/12/2026. Commit source đã kiểm thử `32c925a82c987998ec3628e0fb53896818e19a57` trên `feature/authentication`. Đã fetch và fast-forward từ `d329d74` đến `origin/develop@62d69c3`, gồm Day 4 của TV2 và TV3 cùng hai API doanh thu của TV4.

## Ma trận quyền

Đã đối chiếu 32 cặp HTTP method/path P0 trong [API contract](../api-contract.md) với controller và SecurityFilterChain. [SecurityFoundationTests](../../backend/src/test/java/com/cinebook/auth/SecurityFoundationTests.java) kiểm tra từng cặp với guest và từng role, có CSRF hợp lệ. Mỗi thao tác ghi còn được thử với người có đủ role nhưng thiếu CSRF. Test ma trận dừng ngay sau lớp phân quyền. Test module kiểm tra status, dữ liệu và ownership trong controller/service.

| Quyền | API P0 (bỏ tiền tố /api) |
|---|---|
| Public | POST auth/register, auth/login · GET auth/csrf, movies, movies/{id}, genres, showtimes, showtimes/{id}, showtimes/{id}/seats, health, health/database (dev) |
| Đã đăng nhập | GET auth/me · POST auth/logout |
| CUSTOMER | POST bookings, bookings/{id}/cancel (chủ booking) · GET bookings/me |
| STAFF | GET staff/customers · POST staff/bookings |
| ADMIN | POST movies, rooms, rooms/{id}/seats · PUT movies/{id} · PATCH movies/{id}/status · GET reports/revenue/daily, reports/revenue/movies |
| STAFF hoặc ADMIN | GET rooms, rooms/{id}/seats, admin/bookings · POST showtimes, showtimes/{id}/cancel · PUT showtimes/{id} |
| Chủ booking, STAFF hoặc ADMIN | GET bookings/{id} |

Guest được chuyển tới login khi mở trang riêng. Với API riêng, guest nhận 401 và người thiếu role nhận 403. Cả chín tổ hợp role/trang và tài khoản có đủ ba role đều đạt. Booking và showtime dùng CineBookPrincipal cho thao tác cần actor. Booking kiểm tra chủ sở hữu khi xem/hủy. Auth, cinema, booking và reporting trả code/message cho lỗi nghiệp vụ; cinema có thể kèm fieldErrors. Health/database có payload trạng thái kết nối riêng.

## Maven và SQL Server

| Lần chạy bằng Maven Wrapper offline | PASS | FAIL / ERROR | SKIPPED |
|---|---:|---:|---:|
| package từ bản sao source sạch, không bật fixture | 96 | 0 | 13 |
| SqlServerRegistrationTests, CinemaSqlServerTests, ShowtimeSqlServerTests — CineBook_Test, CINEBOOK_SQL_TESTS | 6 | 0 | 0 |
| BookingSqlServerTests — CineBook_Test_TV3_D4_20b41e0, CINEBOOK_BOOKING_SQL_TESTS | 2 | 0 | 0 |
| SqlServerReportingTests — CineBook_Reporting_Test, CINEBOOK_REPORTING_TESTS | 5 | 0 | 0 |

Tổng cộng 109 test khác nhau đạt. Các suite SQL dùng fixture sẵn có trên localhost. Kết quả TV1/TV2 lấy từ ba báo cáo Surefire vì PowerShell xử lý cảnh báo Mockito trên stderr như lỗi sau khi Maven đã ghi báo cáo. Bước repackage tại checkout gặp lỗi đổi tên JAR. Đóng gói lại từ bản sao source ở thư mục tạm đã thành công.

## Quyền database

Đối chiếu thứ tự 14 script trong [hướng dẫn database](../../database/README.md) với các dependency, seed, procedure, view và grant. Trên database test TV3 có đủ module, catalog quyền SQL Server ghi nhận:

| Module | Quyền của cinebook_app_role |
|---|---|
| TV1 | SELECT/INSERT Users, UserRoles; SELECT Roles |
| TV2 | SELECT/INSERT/UPDATE Movies; SELECT/INSERT/DELETE MovieGenres; SELECT/INSERT Rooms, Seats; SELECT Genres, SeatTypes, Showtimes, ShowtimeSeats; EXECUTE CreateShowtime, UpdateShowtime, CancelShowtime |
| TV3 | SELECT Bookings, Tickets, Payments; EXECUTE CreateBooking, CancelBookingAndRefund |
| TV4 | SELECT RevenueLedger và quyền đọc bảng liên quan ở trên |

Trên cả ba database test, login tạm chỉ thuộc app role trước khi cấp quyền fixture. IS_SRVROLEMEMBER(sysadmin), IS_ROLEMEMBER(db_owner) và quyền ALTER schema dbo đều bằng 0. HAS_PERMS_BY_NAME cho INSERT/UPDATE/DELETE trên từng bảng Bookings, Tickets, Payments trả cả chín giá trị 0. Chỉ login chạy fixture TV1/TV2 nhận DELETE dọn dữ liệu. Chỉ login fixture TV3 nhận UPDATE trên Seats.IsActive và Showtimes.Status. Login chạy HTTP/Chrome và reporting dùng nguyên quyền runtime. Đã xóa các login tạm sau kiểm thử.

## Phiên và frontend

- Chrome headless chạy với JAR đóng gói và SQL Server test TV3. Mở trực tiếp URL riêng dẫn đến login, submit form rồi vào đúng trang của CUSTOMER, STAFF hoặc ADMIN. Thanh điều hướng của mỗi tài khoản đơn role chỉ có liên kết khu vực tương ứng. Đã kiểm tra các vùng đặt vé/lịch sử/chi tiết, quầy vé/tìm khách/quản lý suất chiếu, quản trị danh mục và quản lý booking. Bộ chọn phim tải dữ liệu ở hai trang bán vé. Logout đưa người dùng về trang chủ.
- HTTP thật với login SQL giới hạn đã đọc phim, suất chiếu, ghế, lịch sử cá nhân, phòng, khách hàng, danh sách quản lý booking và cả hai báo cáo. GET auth/me xác nhận phiên sau login. Logout thiếu CSRF trả 403, logout đúng token trả 204, GET auth/me sau logout trả 401. Với timeout thử nghiệm một phút, sau 65 giây không hoạt động, ghi bằng token cũ trả 403 và GET auth/me trả 401. Profile prod từ chối guest ở health/database.
- Helper dùng chung kiểm tra lại auth/me khi thao tác ghi trên trang riêng nhận 403. Kiểm tra Node với fetch giả lập xác nhận phiên hết hạn phát sự kiện chuyển về login, phiên hợp lệ giữ lỗi 403, và thao tác ghi chỉ gửi một lần. Test backend bao phủ đổi session ID, vô hiệu token cũ và thu hồi phiên của tài khoản bị khóa.

## Phụ thuộc còn lại

- Database demo CineBook trên localhost có mapping cinebook_app vào cinebook_app_role, sysadmin = 0, db_owner = 0, ALTER dbo = 0. Tại thời điểm kiểm tra, sys.tables chưa có bảng nào. Cần hoàn tất khởi tạo theo README trước khi demo. Việc xác minh đầy đủ object permissions và luồng ứng dụng ở trên dùng database test.
- Nhánh đã có hai API doanh thu, còn thiếu trang báo cáo Day 4 của TV4. Chưa thể xác minh điều hướng đến giao diện này. UI booking của TV3 còn có nhãn tiếng Anh. Các kiểm tra giao dịch đồng thời và luồng mua/hủy hoàn chỉnh trên trình duyệt thuộc đợt E2E Day 5.
