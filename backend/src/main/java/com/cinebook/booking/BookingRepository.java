package com.cinebook.booking;

import static com.cinebook.booking.BookingDtos.*;
import java.sql.*;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;

@Repository
class BookingRepository {
    private final JdbcTemplate jdbc;
    BookingRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    Inventory inventory(int id) {
        return jdbc.query("""
            SELECT sh.Status, ss.SeatId, s.SeatCode, st.TypeCode,
                   CASE st.TypeCode WHEN 'VIP' THEN sh.VipPrice ELSE sh.StandardPrice END Price,
                   CASE WHEN sh.StartUtc > SYSUTCDATETIME() AND s.IsActive=1 AND NOT EXISTS (
                       SELECT 1 FROM dbo.Tickets t WHERE t.ShowtimeId=sh.ShowtimeId
                       AND t.SeatId=s.SeatId AND t.Status='CONFIRMED') THEN 1 ELSE 0 END Available
            FROM dbo.Showtimes sh LEFT JOIN dbo.ShowtimeSeats ss ON ss.ShowtimeId=sh.ShowtimeId
            LEFT JOIN dbo.Seats s ON s.SeatId=ss.SeatId LEFT JOIN dbo.SeatTypes st ON st.SeatTypeId=s.SeatTypeId
            WHERE sh.ShowtimeId=? ORDER BY s.SeatCode
            """, rs -> {
            if (!rs.next()) throw new BookingErrors.Failure(404,"SHOWTIME_NOT_FOUND");
            if (!"SCHEDULED".equals(rs.getString("Status"))) throw new BookingErrors.Failure(409,"SHOWTIME_CANCELLED");
            List<Seat> seats = new ArrayList<>();
            do {
                if (rs.getObject("SeatId") != null) seats.add(new Seat(rs.getInt("SeatId"),rs.getString("SeatCode"),
                        rs.getString("TypeCode"),rs.getLong("Price"),rs.getBoolean("Available")));
            } while (rs.next());
            return new Inventory(id,seats);
        }, id);
    }

    Confirmation create(int customer, int show, String seats, String outcome) {
        return create(customer, customer, false, show, seats, outcome);
    }

    Confirmation create(int actor, int customer, boolean counter, int show, String seats, String outcome) {
        return jdbc.execute((ConnectionCallback<Confirmation>) connection -> {
            try (CallableStatement call = connection.prepareCall("{call dbo.CreateBooking(?,?,?,?,?,?)}")) {
                call.setInt(1,actor);
                call.setInt(2,customer);
                call.setBoolean(3,counter);
                call.setInt(4,show);
                call.setNString(5,seats);
                call.setString(6,outcome);
                int booking, showtime;
                String status;
                long total;
                try (ResultSet header = result(call,call.execute())) {
                    if (!header.next()) throw new SQLException("Missing booking header.");
                    booking = header.getInt("BookingId");
                    showtime = header.getInt("ShowtimeId");
                    status = header.getString("Status");
                    total = header.getLong("TotalAmount");
                }
                List<Ticket> tickets = new ArrayList<>();
                try (ResultSet rows = result(call,call.getMoreResults())) {
                    while (rows.next()) tickets.add(ticket(rows));
                }
                return new Confirmation(booking,showtime,status,total,tickets);
            }
        });
    }

    private static ResultSet result(CallableStatement call, boolean hasRows) throws SQLException {
        while (!hasRows) {
            if (call.getUpdateCount() == -1) throw new SQLException("Missing booking procedure result.");
            hasRows = call.getMoreResults();
        }
        return call.getResultSet();
    }

    private static Ticket ticket(ResultSet r) throws SQLException {
        return new Ticket(r.getInt("TicketId"),r.getString("SeatCode"),r.getLong("Price"));
    }

    private static final String FROM = """
             FROM dbo.Bookings b JOIN dbo.Showtimes sh ON sh.ShowtimeId=b.ShowtimeId
             JOIN dbo.Movies m ON m.MovieId=sh.MovieId
             JOIN dbo.Payments p ON p.BookingId=b.BookingId AND p.PaymentType='PAYMENT' AND p.PaymentStatus='SUCCESS'
            """;
    private static final String HEADER = "SELECT b.BookingId,b.CustomerId,b.ShowtimeId,m.Title,sh.StartUtc,b.BookedUtc,b.Status,p.Amount ";
    private static Summary summary(ResultSet r) throws SQLException {
        return new Summary(r.getInt("BookingId"),r.getInt("ShowtimeId"),r.getString("Title"),
                r.getObject("StartUtc",java.time.LocalDateTime.class).toInstant(ZoneOffset.UTC),
                r.getObject("BookedUtc",java.time.LocalDateTime.class).toInstant(ZoneOffset.UTC),
                r.getString("Status"),r.getLong("Amount"));
    }

    History history(int customer, int page, int size, String search) {
        String filter = " WHERE b.CustomerId=? AND (?='' OR CHARINDEX(?,m.Title)>0) ";
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*) "+FROM+filter,Long.class,customer,search,search);
        var items = jdbc.query(HEADER+FROM+filter+" ORDER BY b.BookedUtc DESC,b.BookingId DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (r,n)->summary(r),customer,search,search,(long)page*size,size);
        return new History(items,page,size,total,(total+size-1)/size);
    }

    record Owned(int owner, Summary summary) {}
    Refund cancel(int actor, int booking) {
        return jdbc.queryForObject("EXEC dbo.CancelBookingAndRefund ?,?",
                (r,n) -> new Refund(r.getInt("BookingId"),r.getString("Status"),r.getLong("RefundAmount")), actor,booking);
    }

    Page<Customer> customers(int page, int size, String search) {
        String matches = """
             FROM dbo.Users u WHERE u.IsActive=1 AND EXISTS (
                SELECT 1 FROM dbo.UserRoles ur JOIN dbo.Roles r ON r.RoleId=ur.RoleId
                WHERE ur.UserId=u.UserId AND r.RoleCode='CUSTOMER')
             AND (?='' OR CHARINDEX(?,u.Username)>0 OR CHARINDEX(?,u.FullName)>0)
            """;
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*)"+matches,Long.class,search,search,search);
        var items = jdbc.query("SELECT u.UserId,u.Username,u.FullName"+matches+
                " ORDER BY u.Username,u.UserId OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (r,n) -> new Customer(r.getInt(1),r.getString(2),r.getString(3)),search,search,search,(long)page*size,size);
        return new Page<>(items,page,size,total,(total+size-1)/size);
    }

    Page<ManagedBooking> management(int page, int size, String search) {
        String matches = FROM + """
             JOIN dbo.Users u ON u.UserId=b.CustomerId
             WHERE (?='' OR CHARINDEX(?,u.Username)>0 OR CHARINDEX(?,u.FullName)>0
                    OR CHARINDEX(?,m.Title)>0 OR CONVERT(varchar(12),b.BookingId)=?)
            """;
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*)"+matches,Long.class,search,search,search,search,search);
        var items = jdbc.query(HEADER+",u.Username,u.FullName,b.StaffId"+matches+
                " ORDER BY b.BookedUtc DESC,b.BookingId DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (r,n) -> new ManagedBooking(summary(r),new Customer(r.getInt("CustomerId"),r.getString("Username"),
                        r.getString("FullName")),r.getObject("StaffId",Integer.class)),
                search,search,search,search,search,(long)page*size,size);
        return new Page<>(items,page,size,total,(total+size-1)/size);
    }
    Owned header(int id) {
        return jdbc.query(HEADER+FROM+" WHERE b.BookingId=?",r -> {
            if (!r.next()) throw new BookingErrors.Failure(404,"BOOKING_NOT_FOUND");
            return new Owned(r.getInt("CustomerId"),summary(r));
        },id);
    }
    List<Ticket> tickets(int id) {
        return jdbc.query("""
            SELECT t.TicketId,s.SeatCode,t.Price FROM dbo.Tickets t JOIN dbo.Seats s ON s.SeatId=t.SeatId
            WHERE t.BookingId=? ORDER BY t.TicketId
            """,(r,n)->ticket(r),id);
    }
    List<Posting> postings(int id) {
        return jdbc.query("""
            SELECT PaymentType,PaymentStatus,Amount,TransactionUtc FROM dbo.Payments WHERE BookingId=? ORDER BY PaymentId
            """,(r,n)->new Posting(r.getString(1),r.getString(2),r.getLong(3),
                r.getObject(4,java.time.LocalDateTime.class).toInstant(ZoneOffset.UTC)),id);
    }
}
