package com.cinebook.reporting;

import com.cinebook.auth.AuthErrors.ErrorBody;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports/revenue")
class ReportingController {
    private final ReportingService service;

    ReportingController(ReportingService service) {
        this.service = service;
    }

    @GetMapping("/daily")
    RevenueReport<RevenueReport.Day> daily(@RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        return service.daily(from, to);
    }

    @GetMapping("/movies")
    RevenueReport<RevenueReport.Movie> movies(@RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        return service.movies(from, to);
    }

    @ExceptionHandler(ReportingService.InvalidPeriod.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ErrorBody invalidPeriod() {
        return new ErrorBody("VALIDATION_ERROR", "Supply from and to as yyyy-MM-dd, with from on or before to.");
    }

    @ExceptionHandler(DataAccessException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    ErrorBody unavailable() {
        return new ErrorBody("SERVICE_UNAVAILABLE", "Reporting service unavailable.");
    }
}
