package com.cinebook.cinema;

import com.cinebook.auth.CineBookPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/showtimes")
public class ShowtimeController {
    private final ShowtimeService showtimeService;

    public ShowtimeController(ShowtimeService showtimeService) {
        this.showtimeService = showtimeService;
    }

    @GetMapping
    public List<ShowtimeDtos.ShowtimeResponse> listShowtimes(
            @RequestParam(required = false) Integer movieId,
            @RequestParam(required = false) Integer roomId,
            @RequestParam(required = false) String date,
            @RequestParam(required = false) String status) {
        return showtimeService.listShowtimes(movieId, roomId, date, status);
    }

    @GetMapping("/{id}")
    public ShowtimeDtos.ShowtimeResponse getShowtime(@PathVariable int id) {
        return showtimeService.getShowtime(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ShowtimeDtos.ShowtimeResponse createShowtime(
            @AuthenticationPrincipal CineBookPrincipal actor,
            @Valid @RequestBody ShowtimeDtos.ShowtimeWriteRequest input) {
        return showtimeService.createShowtime(actor.userId(), input);
    }

    @PutMapping("/{id}")
    public ShowtimeDtos.ShowtimeResponse updateShowtime(
            @AuthenticationPrincipal CineBookPrincipal actor,
            @PathVariable int id,
            @Valid @RequestBody ShowtimeDtos.ShowtimeWriteRequest input) {
        return showtimeService.updateShowtime(actor.userId(), id, input);
    }

    @PostMapping("/{id}/cancel")
    public ShowtimeDtos.ShowtimeCancelResponse cancelShowtime(
            @AuthenticationPrincipal CineBookPrincipal actor,
            @PathVariable int id) {
        return showtimeService.cancelShowtime(actor.userId(), id);
    }
}
