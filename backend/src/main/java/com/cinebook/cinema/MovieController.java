package com.cinebook.cinema;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
@RequestMapping("/api")
public class MovieController {
    private final MovieService movieService;

    public MovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    @GetMapping("/genres")
    public List<CinemaDtos.GenreResponse> listGenres() {
        return movieService.listGenres();
    }

    @GetMapping("/movies")
    public CinemaDtos.PagedResponse<CinemaDtos.MovieResponse> listMovies(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status) {
        return movieService.listMovies(page, size, search, status);
    }

    @GetMapping("/movies/{id}")
    public CinemaDtos.MovieResponse getMovie(@PathVariable int id) {
        return movieService.getMovie(id);
    }

    @PostMapping("/movies")
    @ResponseStatus(HttpStatus.CREATED)
    public CinemaDtos.MovieResponse createMovie(@Valid @RequestBody CinemaDtos.MovieWriteRequest input) {
        return movieService.createMovie(input);
    }

    @PutMapping("/movies/{id}")
    public CinemaDtos.MovieResponse updateMovie(
            @PathVariable int id,
            @Valid @RequestBody CinemaDtos.MovieWriteRequest input) {
        return movieService.updateMovie(id, input);
    }

    @PatchMapping("/movies/{id}/status")
    public CinemaDtos.MovieResponse updateMovieStatus(
            @PathVariable int id,
            @Valid @RequestBody CinemaDtos.MovieStatusRequest input) {
        return movieService.updateMovieStatus(id, input);
    }
}
