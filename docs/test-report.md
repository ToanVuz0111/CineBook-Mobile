## Backend Initialization and Database Connectivity

**Task:** TL05  
**Environment:** Local development  
**Java:** 25  
**Spring Boot:** 4.2.0  
**Database:** Microsoft SQL Server  
**Database Name:** CineBook  
**Database Access:** Spring JdbcTemplate

| Test ID | Test Case | Expected Result | Observed Result | Status |
|---|---|---|---|---|
| TL05-TC01 | Start Spring Boot | Application starts on port 8080 | Application started successfully | PASS |
| TL05-TC02 | Check SQL Server TCP connection | Port 1433 is accessible | TcpTestSucceeded: True | PASS |
| TL05-TC03 | Check database connectivity API | Database connection is established | status: UP, connected: true, database: CineBook | PASS |
| TL05-TC04 | Check database connection failure | HTTP 503 with status DOWN | Not tested | PENDING |

### Conclusion

The Spring Boot application successfully connects to the CineBook database using Spring JdbcTemplate and the HikariCP connection pool.

The initial backend infrastructure is ready for further module development.